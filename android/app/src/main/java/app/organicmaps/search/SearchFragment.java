package app.organicmaps.search;

import android.Manifest;
import android.content.SharedPreferences;
import com.wanderwildwood.chizu.ContactPlaces;
import com.wanderwildwood.chizu.ui.PagedList;
import com.wanderwildwood.chizu.ui.DottedRules;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.location.Location;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import app.organicmaps.settings.SettingsActivity;
import com.wanderwildwood.chizu.GoPlaces;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.CallSuper;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;
import app.organicmaps.MwmActivity;
import app.organicmaps.MwmApplication;
import app.organicmaps.R;
import app.organicmaps.base.BaseMwmFragment;
import app.organicmaps.downloader.CountrySuggestFragment;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.bookmarks.data.FeatureId;
import app.organicmaps.sdk.bookmarks.data.MapObject;
import app.organicmaps.sdk.downloader.MapManager;
import app.organicmaps.sdk.location.LocationListener;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.search.SearchEngine;
import app.organicmaps.sdk.search.SearchListener;
import app.organicmaps.sdk.search.SearchRecents;
import app.organicmaps.sdk.search.SearchResult;
import app.organicmaps.sdk.util.Config;
import app.organicmaps.sdk.util.Language;
import app.organicmaps.sdk.util.SharedPropertiesUtils;
import app.organicmaps.sdk.util.log.Logger;
import app.organicmaps.util.UiUtils;
import app.organicmaps.util.Utils;
import app.organicmaps.util.WindowInsetUtils;
import app.organicmaps.widget.PlaceholderView;
import app.organicmaps.widget.SearchToolbarController;
import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.tabs.TabLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class SearchFragment extends BaseMwmFragment implements SearchListener, CategoriesAdapter.CategoriesUiListener
{
  // Atlas: Contacts are asked off the main thread, one question at a time; an answer for a
  // query that has since changed is dropped.
  private static final java.util.concurrent.ExecutorService CONTACTS =
      java.util.concurrent.Executors.newSingleThreadExecutor();
  private volatile String mContactsQuery;

  private void findContacts(String query)
  {
    mContactsQuery = query;
    final android.content.Context context = requireContext().getApplicationContext();
    CONTACTS.execute(() -> {
      if (!TextUtils.equals(query, mContactsQuery))
        return;
      final List<ContactPlaces.Place> found = ContactPlaces.find(context, query);
      app.organicmaps.sdk.util.concurrency.UiThread.run(() -> {
        if (isAdded() && TextUtils.equals(query, mContactsQuery))
          mSearchAdapter.setContacts(found);
      });
    });
  }

  // Atlas: what the engine is asked for the typed words (see SearchWords), and which try that is.
  @Nullable
  private com.wanderwildwood.chizu.SearchWords.Plan mPlan;
  private int mTry;
  @Nullable
  private com.wanderwildwood.chizu.SearchWords.Plan mFirstPlan;
  private boolean mTimed;

  /** The words for the engine; a tile of the directory asks for its kind of place as it is. */
  @NonNull
  private String engineQuery()
  {
    return mPlan == null || isCategory() ? getQuery() : mPlan.query;
  }

  private long mLastQueryTimestamp;
  @NonNull
  private final List<HiddenCommand> mHiddenCommands = new ArrayList<>();

  private static class LastPosition
  {
    double lat;
    double lon;
    boolean valid;

    public void set(double lat, double lon)
    {
      this.lat = lat;
      this.lon = lon;
      valid = true;
    }
  }

  private class ToolbarController extends SearchToolbarController
  {
    public ToolbarController(View root)
    {
      super(root, SearchFragment.this.requireActivity());
    }

    @Override
    protected void onTextChanged(String query)
    {
      if (!isAdded())
        return;

      askForContactsOnce(query);
      findContacts(query);
      mSearchAdapter.setOnlineQuery(
          com.wanderwildwood.chizu.OnlineAddress.offers(requireContext(), query) ? query.trim() : null);

      if (TextUtils.isEmpty(query))
      {
        mSearchAdapter.clear();
        stopSearch();
        return;
      }

      if (tryRecognizeHiddenCommand(query))
      {
        mSearchAdapter.clear();
        stopSearch();
        closeSearch();
        return;
      }

      runSearch();
    }

    @Override
    protected boolean onStartSearchClick()
    {
      deactivate();
      return true;
    }

    @Override
    protected int getVoiceInputPrompt()
    {
      return R.string.search_map;
    }

    @Override
    protected void startVoiceRecognition(Intent intent)
    {
      startVoiceRecognitionForResult.launch(intent);
    }

    @Override
    protected boolean supportsVoiceSearch()
    {
      return true;
    }

    @Override
    public void onUpClick()
    {
      if (!onBackPressed())
        super.onUpClick();
    }

    @Override
    public void clear()
    {
      super.clear();
    }
  }

  private View mResultsFrame;
  private View mTabFrame;
  private PlaceholderView mResultsPlaceholder;
  private ExtendedFloatingActionButton mShowOnMapFab;

  @NonNull
  private SearchToolbarController mToolbarController;

  @SuppressWarnings("NullableProblems")
  @NonNull
  private SearchAdapter mSearchAdapter;

  private final List<RecyclerView> mAttachedRecyclers = new ArrayList<>();
  private final RecyclerView.OnScrollListener mRecyclerListener = new RecyclerView.OnScrollListener() {
    @Override
    public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState)
    {
      if (newState == RecyclerView.SCROLL_STATE_DRAGGING)
        mToolbarController.deactivate();
    }
  };

  private final LastPosition mLastPosition = new LastPosition();
  private boolean mSearchRunning;
  private String mInitialQuery;
  @Nullable
  private String mInitialLocale;
  private boolean mInitialSearchOnMap = false;
  // Atlas: opened as the start screen (Start on = Directory): cog instead of back, Map tile at the foot.
  private boolean mDirectoryHome = false;
  @Nullable
  private View mMapTile;
  @Nullable
  private ImageView mHomeButton;
  @Nullable
  private android.graphics.drawable.Drawable mUpDrawable;
  @Nullable
  private CharSequence mUpDescription;
  // Atlas: the place screen a result opens (Directory).
  @SuppressWarnings("NullableProblems")
  @NonNull
  private DirectoryPlace mPlace;

  private final ActivityResultLauncher<Intent> startVoiceRecognitionForResult =
      registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),
                                activityResult -> mToolbarController.onVoiceRecognitionResult(activityResult));

  // Atlas: contacts are asked for once, the first time the search opens; people with an address
  // are then offered while their name is typed (ContactPlaces). No button to a contact picker.
  // Atlas: the contacts question waits until two letters are typed, the point at which a name could be found.
  private void askForContactsOnce(@Nullable String query)
  {
    if (query == null || query.trim().length() < 2 || ContactPlaces.allowed(requireContext()))
      return;
    final SharedPreferences atlas = requireContext().getSharedPreferences("atlas", Context.MODE_PRIVATE);
    if (atlas.getBoolean("contacts_asked", false))
      return;
    atlas.edit().putBoolean("contacts_asked", true).apply();
    mContactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS);
  }

  private final ActivityResultLauncher<String> mContactsPermissionLauncher =
      registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {});

  private final LocationListener mLocationListener = new LocationListener() {
    @Override
    public void onLocationUpdated(@NonNull Location location)
    {
      mLastPosition.set(location.getLatitude(), location.getLongitude());
    }
  };

  private static boolean doShowDownloadSuggest()
  {
    return (MapManager.nativeGetDownloadedCount() == 0 && !MapManager.nativeIsDownloading());
  }

  private void showDownloadSuggest()
  {
    final FragmentManager fm = getChildFragmentManager();
    final String fragmentName = CountrySuggestFragment.class.getName();
    Fragment fragment = fm.findFragmentByTag(fragmentName);

    if (fragment == null || fragment.isDetached() || fragment.isRemoving())
    {
      fragment = fm.getFragmentFactory().instantiate(requireActivity().getClassLoader(), fragmentName);
      fm.beginTransaction().add(R.id.download_suggest_frame, fragment, fragmentName).commit();
    }
  }

  private void hideDownloadSuggest()
  {
    if (!isAdded())
      return;

    final FragmentManager manager = getChildFragmentManager();
    final Fragment fragment = manager.findFragmentByTag(CountrySuggestFragment.class.getName());
    if (fragment != null && !fragment.isDetached() && !fragment.isRemoving())
      manager.beginTransaction().remove(fragment).commitAllowingStateLoss();
  }

  private void updateFrames()
  {
    final boolean hasQuery = mToolbarController.hasQuery();
    MaterialToolbar toolbar = mToolbarController.getToolbar();
    AppBarLayout.LayoutParams lp = (AppBarLayout.LayoutParams) toolbar.getLayoutParams();
    lp.setScrollFlags(hasQuery ? AppBarLayout.LayoutParams.SCROLL_FLAG_ENTER_ALWAYS
                                     | AppBarLayout.LayoutParams.SCROLL_FLAG_SCROLL
                               : 0);
    toolbar.setLayoutParams(lp);

    UiUtils.showIf(hasQuery, mResultsFrame);
    UiUtils.showIf(hasQuery, mShowOnMapFab);
    if (mMapTile != null)
      UiUtils.showIf(mDirectoryHome && !hasQuery, mMapTile);
    if (mDirectoryHome)
      showHomeButtonAsCog(!hasQuery);

    if (hasQuery)
      mTabFrame.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    else
      mTabFrame.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
    if (hasQuery)
      hideDownloadSuggest();
    else if (doShowDownloadSuggest())
      showDownloadSuggest();
    else
      hideDownloadSuggest();
  }

  private void updateResultsPlaceholder()
  {
    final boolean show = !mSearchRunning && mSearchAdapter.isEmpty() && mToolbarController.hasQuery();

    UiUtils.showIf(show, mResultsPlaceholder);
  }

  @Override
  public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState)
  {
    return inflater.inflate(R.layout.fragment_search, container, false);
  }

  @CallSuper
  @Override
  public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState)
  {
    super.onViewCreated(view, savedInstanceState);
    mSearchAdapter = new SearchAdapter(this);
    final Context app = requireContext().getApplicationContext();
    CONTACTS.execute(() -> com.wanderwildwood.chizu.SearchWords.load(app));
    readArguments();

    ViewGroup root = (ViewGroup) view;
    mTabFrame = root.findViewById(R.id.tab_frame);
    ViewPager2 pager = mTabFrame.findViewById(R.id.pages);

    mToolbarController = new ToolbarController(view);
    TabLayout tabLayout = root.findViewById(R.id.tabs);

    if (Config.isSearchHistoryEnabled())
      tabLayout.setVisibility(View.VISIBLE);
    else
      tabLayout.setVisibility(View.GONE);

    final TabAdapter tabAdapter = new TabAdapter(this, pager, tabLayout, mDirectoryHome);
    mPlace = new DirectoryPlace(this, root);
    mToolbarController.setHint(R.string.directory_search_hint);
    if (mDirectoryHome)
      setUpDirectoryHome(root);

    mResultsFrame = root.findViewById(R.id.results_frame);
    RecyclerView mResults = mResultsFrame.findViewById(R.id.recycler);
    setRecyclerScrollListener(mResults);
    mResultsPlaceholder = mResultsFrame.findViewById(R.id.placeholder);
    mResultsPlaceholder.setContent(R.string.search_not_found, R.string.search_not_found_query,
                                   R.drawable.ic_search_fail);
    mSearchAdapter.registerAdapterDataObserver(new RecyclerView.AdapterDataObserver()

                                               {
                                                 @Override
                                                 public void onChanged()
                                                 {
                                                   updateResultsPlaceholder();
                                                 }
                                               });
    mShowOnMapFab = root.findViewById(R.id.show_on_map_fab);
    mShowOnMapFab.setOnClickListener(v -> showAllResultsOnMap());
    ViewCompat.setOnApplyWindowInsetsListener(mResultsPlaceholder, new WindowInsetUtils.ScrollableContentInsetsListener(mResultsPlaceholder));

    mResults.setLayoutManager(new LinearLayoutManager(view.getContext()));
    mResults.setAdapter(mSearchAdapter);
    PagedList.turnsAPageOnSwipe(mResults);
    mResults.addItemDecoration(new DottedRules(view.getContext()));

    updateFrames();
    updateResultsPlaceholder();
    ViewCompat.setOnApplyWindowInsetsListener(
        mResults, new WindowInsetUtils.ScrollableContentInsetsListener(mResults, mShowOnMapFab));

    mToolbarController.activate();

    SearchEngine.INSTANCE.addListener(this);

    tabAdapter.setTabSelectedListener(tab -> mToolbarController.deactivate());

    if (mInitialSearchOnMap)
      showAllResultsOnMap();
  }

  @Override
  public void onStart()
  {
    super.onStart();
    mToolbarController.attach(requireActivity());
  }

  public void onResume()
  {
    super.onResume();
    MwmApplication.from(requireContext()).getLocationHelper().addListener(mLocationListener);
    if (mInitialQuery != null)
    {
      setQuery(mInitialQuery, false);
      mInitialQuery = null;
    }
  }

  @Override
  public void onPause()
  {
    MwmApplication.from(requireContext()).getLocationHelper().removeListener(mLocationListener);
    super.onPause();
  }

  @Override
  public void onStop()
  {
    super.onStop();
    mToolbarController.detach();
  }

  @Override
  public void onDestroy()
  {
    for (RecyclerView v : mAttachedRecyclers)
      v.removeOnScrollListener(mRecyclerListener);

    mAttachedRecyclers.clear();
    SearchEngine.INSTANCE.removeListener(this);
    super.onDestroy();
  }

  private String getQuery()
  {
    return mToolbarController.getQuery();
  }
  private boolean isCategory()
  {
    return mToolbarController.isCategory();
  }
  void setQuery(String text, boolean isCategory)
  {
    mToolbarController.setQuery(text, isCategory);
  }

  // Atlas: a contact's address put in the search box is not kept in the search history.
  private String mContactQuery;

  void setQueryFromContact(String address)
  {
    mContactQuery = address;
    setQuery(address, false);
  }

  private boolean keepsInHistory(String query)
  {
    return Config.isSearchHistoryEnabled() && !TextUtils.equals(query, mContactQuery);
  }

  private void readArguments()
  {
    final Bundle arguments = getArguments();
    if (arguments == null)
      return;

    mInitialQuery = arguments.getString(SearchActivity.EXTRA_QUERY);
    mInitialLocale = arguments.getString(SearchActivity.EXTRA_LOCALE);
    mInitialSearchOnMap = arguments.getBoolean(SearchActivity.EXTRA_SEARCH_ON_MAP);
    mDirectoryHome = arguments.getBoolean(SearchActivity.EXTRA_DIRECTORY_HOME);
  }

  private boolean tryRecognizeHiddenCommand(@NonNull String query)
  {
    for (HiddenCommand command : getHiddenCommands())
    {
      if (command.execute(query))
        return true;
    }

    return false;
  }

  @NonNull
  private List<HiddenCommand> getHiddenCommands()
  {
    if (mHiddenCommands.isEmpty())
    {
      mHiddenCommands.addAll(Arrays.asList(
          new BadStorageCommand("?emulateBadStorage", requireContext()), new JavaCrashCommand("?emulateJavaCrash"),
          new NativeCrashCommand("?emulateNativeCrash"), new PushTokenCommand("?pushToken")));
    }

    return mHiddenCommands;
  }

  /**
   * Atlas: the cog where the back arrow was (Settings), and the Map tile at the foot, for the
   * directory as Atlas's start screen.
   */
  private void setUpDirectoryHome(@NonNull ViewGroup root)
  {
    mHomeButton = root.findViewById(R.id.back);
    if (mHomeButton != null)
    {
      mUpDrawable = mHomeButton.getDrawable();
      mUpDescription = mHomeButton.getContentDescription();
      showHomeButtonAsCog(true);
    }

    mMapTile = root.findViewById(R.id.directory_map_tile);
    ((ImageView) mMapTile.findViewById(R.id.icon)).setImageResource(R.drawable.ic_category_map);
    ((TextView) mMapTile.findViewById(R.id.title)).setText(R.string.directory_map_tile);
    mMapTile.setOnClickListener(v -> showMap());
  }

  /**
   * Atlas: the cog only on the tiles. With results showing it is the usual back arrow, which
   * clears the search and returns to the tiles (the toolbar's own up action).
   */
  private void showHomeButtonAsCog(boolean cog)
  {
    if (mHomeButton == null)
      return;
    if (cog)
    {
      mHomeButton.setImageResource(R.drawable.ic_settings);
      mHomeButton.setContentDescription(getString(R.string.settings));
      mHomeButton.setOnClickListener(v -> startActivity(new Intent(requireContext(), SettingsActivity.class)));
    }
    else
    {
      mHomeButton.setImageDrawable(mUpDrawable);
      mHomeButton.setContentDescription(mUpDescription);
      mHomeButton.setOnClickListener(v -> mToolbarController.onUpClick());
    }
  }

  /** Atlas: the Map tile. The map is underneath (StartOn); otherwise it is started. */
  private void showMap()
  {
    mToolbarController.deactivate();
    final Activity activity = requireActivity();
    if (activity instanceof SearchActivity && !activity.isTaskRoot())
      activity.finish();
    else
      Utils.navigateToParent(activity);
  }

  /** Atlas: a result was tapped. The place screen (Directory), or today's drop-in for a route-point pick. */
  void openResult(@NonNull SearchResult result, int resultIndex)
  {
    if (RoutingController.get().isWaitingPoiPick())
    {
      showSingleResultOnMap(result, resultIndex);
      return;
    }
    mToolbarController.deactivate();
    mPlace.show(result, resultIndex, getQuery());
  }

  /** Atlas: Directions on the place screen: the map, with a route from here to the place. */
  void directionsTo(@NonNull SearchResult result, @NonNull String name)
  {
    final String query = getQuery();
    if (keepsInHistory(query))
      SearchRecents.add(query, requireContext());
    SearchEngine.INSTANCE.cancel();
    mToolbarController.deactivate();
    GoPlaces.go(requireContext(), new GoPlaces.Place(name, result.lat, result.lon));
  }

  void showSingleResultOnMap(@NonNull SearchResult result, int resultIndex)
  {
    final String query = getQuery();
    if (keepsInHistory(query))
      SearchRecents.add(query, requireContext());
    SearchEngine.INSTANCE.cancel();
    SearchEngine.INSTANCE.setQuery(query);

    if (RoutingController.get().isWaitingPoiPick())
    {
      final String subtitle = (result.description != null) ? result.description.localizedFeatureType : "";
      final String title = TextUtils.isEmpty(result.name) ? subtitle : result.name;

      final MapObject point =
          MapObject.createMapObject(FeatureId.EMPTY, MapObject.SEARCH, title, subtitle, result.lat, result.lon);
      RoutingController.get().onPoiSelected(point);
    }
    else
    {
      SearchEngine.INSTANCE.showResult(resultIndex);
    }

    mToolbarController.deactivate();

    if (requireActivity() instanceof SearchActivity)
      Utils.navigateToParent(requireActivity());
  }

  void showAllResultsOnMap()
  {
    SearchEngine.INSTANCE.updateViewportWithLastResults();

    // The previous search should be cancelled before the new one is started, since previous search
    // results are no longer needed.
    SearchEngine.INSTANCE.cancel();

    final String query = getQuery();
    if (keepsInHistory(query))
      SearchRecents.add(query, requireContext());
    mLastQueryTimestamp = System.nanoTime();

    SearchEngine.INSTANCE.searchInteractive(
        engineQuery(), isCategory(),
        !TextUtils.isEmpty(mInitialLocale) ? mInitialLocale : Language.getKeyboardLocale(requireContext()),
        mLastQueryTimestamp, false /* isMapAndTable */);

    SearchEngine.INSTANCE.setQuery(query);
    Utils.navigateToParent(requireActivity());
  }

  /** Atlas: when nothing found fits, asks once more in other words, if there are any, and goes back when that fails. */
  private boolean tryAnotherWay()
  {
    if (mTry > 2 || isCategory() || mPlan == null || !mToolbarController.hasQuery() || mSearchAdapter.isAnswered())
      return false;
    final com.wanderwildwood.chizu.SearchWords.Plan next;
    if (mTry == 2)
      next = mFirstPlan;
    else if (mPlan.other != null)
      next = new com.wanderwildwood.chizu.SearchWords.Plan(
          mPlan.other, com.wanderwildwood.chizu.SearchWords.words(mPlan.other), new ArrayList<>(), null);
    else
      return false;
    android.util.Log.i("SearchTime", "again");
    runSearch(next, mTry + 1);
    return true;
  }

  private void onSearchEnd()
  {
    if (mSearchRunning && isAdded())
      updateSearchView();
  }

  private void updateSearchView()
  {
    mSearchRunning = false;
    mToolbarController.showProgress(false);
    mSearchAdapter.end();
    updateFrames();
    updateResultsPlaceholder();
  }

  private void stopSearch()
  {
    SearchEngine.INSTANCE.cancel();
    updateSearchView();
  }

  private boolean isTabletSearch()
  {
    // TODO @yunitsky Implement more elegant solution.
    return requireActivity() instanceof MwmActivity;
  }

  private void runSearch()
  {
    // The previous search should be cancelled before the new one is started, since previous search
    // results are no longer needed.
    final com.wanderwildwood.chizu.SearchWords.Plan plan =
        com.wanderwildwood.chizu.SearchWords.plan(getQuery(), java.util.Locale.getDefault().getLanguage());
    mFirstPlan = plan;
    runSearch(plan, 1);
  }

  private void runSearch(@NonNull com.wanderwildwood.chizu.SearchWords.Plan plan, int nth)
  {
    mPlan = plan;
    mTry = nth;
    mTimed = false;
    SearchEngine.INSTANCE.cancel();

    mLastQueryTimestamp = System.nanoTime();
    if (isTabletSearch())
    {
      SearchEngine.INSTANCE.searchInteractive(requireContext(), engineQuery(), isCategory(), mLastQueryTimestamp,
                                              true /* isMapAndTable */);
    }
    else
    {
      if (!SearchEngine.INSTANCE.search(requireContext(), engineQuery(), isCategory(), mLastQueryTimestamp,
                                        mLastPosition.valid, mLastPosition.lat, mLastPosition.lon))
      {
        return;
      }
    }

    mSearchRunning = true;
    mToolbarController.showProgress(true);
    mSearchAdapter.begin(getQuery(), plan);

    updateFrames();
  }

  @Override
  public void onResultsUpdate(@NonNull SearchResult[] results, long timestamp)
  {
    if (!isAdded() || !mToolbarController.hasQuery())
      return;

    if (results.length > 0 && !mTimed)
    {
      mTimed = true;
      android.util.Log.i("SearchTime", "first after " + (System.nanoTime() - mLastQueryTimestamp) / 1_000_000 + " ms");
    }
    refreshSearchResults(results);
  }

  @Override
  public void onResultsEnd(long timestamp)
  {
    if (mSearchRunning && isAdded() && timestamp == mLastQueryTimestamp)
    {
      android.util.Log.i("SearchTime", "all after " + (System.nanoTime() - mLastQueryTimestamp) / 1_000_000 + " ms");
      if (tryAnotherWay())
        return;
    }
    onSearchEnd();
  }

  @Override
  public void onSearchCategorySelected(@Nullable String category)
  {
    mToolbarController.setQuery(category, true);
  }

  private void refreshSearchResults(@NonNull SearchResult[] results)
  {
    mSearchRunning = true;
    updateFrames();
    mSearchAdapter.refreshData(results);
    mToolbarController.showProgress(true);
  }

  @Override
  public boolean onBackPressed()
  {
    if (mPlace.isShown())
    {
      mPlace.hide();
      return true;
    }

    if (mToolbarController.hasQuery())
    {
      mToolbarController.clear();
      return true;
    }

    boolean isSearchActivity = requireActivity() instanceof SearchActivity;
    mToolbarController.deactivate();
    if (RoutingController.get().isWaitingPoiPick())
    {
      RoutingController.get().onPoiSelected(null);
      if (isSearchActivity)
        closeSearch();
      return !isSearchActivity;
    }

    if (mDirectoryHome && isSearchActivity)
    {
      // Atlas: the start screen. Back leaves Atlas (as back on the map does) and opening it again
      // comes back here; it never goes to the map, so map and directory can't bounce.
      requireActivity().moveTaskToBack(true);
      return true;
    }

    if (isSearchActivity)
      closeSearch();
    return isSearchActivity;
  }

  private void closeSearch()
  {
    final Activity activity = requireActivity();
    activity.finish();
  }

  public void setRecyclerScrollListener(RecyclerView recycler)
  {
    recycler.addOnScrollListener(mRecyclerListener);
    PagedList.onPageTurn(recycler, () -> mToolbarController.deactivate());
    mAttachedRecyclers.add(recycler);
  }

  @NonNull
  public SearchToolbarController requireController()
  {
    return mToolbarController;
  }

  private static class BadStorageCommand extends HiddenCommand.BaseHiddenCommand
  {
    @NonNull
    Context mContext;

    BadStorageCommand(@NonNull String command, @NonNull Context context)
    {
      super(command);
      mContext = context;
    }

    @Override
    void executeInternal()
    {
      SharedPropertiesUtils.setShouldShowEmulateBadStorageSetting(true);
    }
  }

  private static class JavaCrashCommand extends HiddenCommand.BaseHiddenCommand
  {
    JavaCrashCommand(@NonNull String command)
    {
      super(command);
    }

    @Override
    void executeInternal()
    {
      throw new RuntimeException("Diagnostic java crash!");
    }
  }

  private static class NativeCrashCommand extends HiddenCommand.BaseHiddenCommand
  {
    NativeCrashCommand(@NonNull String command)
    {
      super(command);
    }

    @Override
    void executeInternal()
    {
      Framework.nativeMakeCrash();
    }
  }

  private static class PushTokenCommand extends HiddenCommand.BaseHiddenCommand
  {
    PushTokenCommand(@NonNull String command)
    {
      super(command);
    }

    @Override
    void executeInternal()
    {}
  }
}
