package app.organicmaps.search;

import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.StyleSpan;
import java.util.ArrayList;
import java.util.List;
import java.util.Collections;
import com.wanderwildwood.chizu.ContactPlaces;
import com.wanderwildwood.chizu.OnlineAddress;
import com.wanderwildwood.chizu.SearchWords;
import android.content.Context;
import android.content.res.Resources;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.AttrRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;
import app.organicmaps.R;
import app.organicmaps.sdk.search.SearchResult;
import app.organicmaps.util.Graphics;
import app.organicmaps.util.ThemeUtils;
import app.organicmaps.util.UiUtils;
import com.google.android.material.textview.MaterialTextView;

class SearchAdapter extends RecyclerView.Adapter<SearchAdapter.SearchDataViewHolder>
{
  private static final int TYPE_CONTACT = 100;
  private static final int TYPE_ONLINE = 101; // Atlas: the row that looks a typed address up online.
  private static final int TYPE_WAIT = 102; // Atlas: says that the search is still going on.
  private static final int TYPE_NOTHING = 103; // Atlas: says that nothing was found.
  private static final int TYPE_FOUND = 104; // Atlas: an address found online while it is typed.
  // Atlas: how many results stand above the streets and towns the engine offers to complete the words with.
  private static final int RESULTS_FIRST = 4;
  @Nullable
  private String mOnlineQuery;
  // Atlas: what was found online for the typed address, and the words it was found for.
  @NonNull
  private List<OnlineAddress.Found> mFoundOnline = Collections.emptyList();
  @NonNull
  private String mFoundFor = "";
  @Nullable
  private SearchWords.Plan mPlan;
  @NonNull
  private String mTyped = "";
  private boolean mSearching;
  @NonNull
  private final String mBusStop;
  // Atlas: what stands on each row: a ContactPlaces.Place, the number of a result in mResults (an Integer), an
  // OnlineAddress.Found, or one of
  // the row types above for the rows that need nothing else (a Long).
  @NonNull
  private List<Object> mRows = java.util.Collections.emptyList();
  @NonNull
  private List<ContactPlaces.Place> mContacts = Collections.emptyList();

  private static final int SHORT_HORIZON_CLOSE_MIN = 60;
  private static final int SHORT_HORIZON_OPEN_MIN = 15;

  private final SearchFragment mSearchFragment;
  @Nullable
  private SearchResult[] mResults;

  static abstract class SearchDataViewHolder extends RecyclerView.ViewHolder
  {
    SearchDataViewHolder(@NonNull View itemView)
    {
      super(itemView);
    }

    abstract void bind(@NonNull SearchResult result, int position);
  }

  private static abstract class BaseResultViewHolder extends SearchDataViewHolder
  {
    SearchResult mResult;
    // Position within search results
    int mOrder;

    BaseResultViewHolder(@NonNull View view)
    {
      super(view);
      if (view instanceof MaterialTextView)
      {
        int tintAttr = getTintAttr();
        if (tintAttr != 0)
          Graphics.tint((MaterialTextView) view, tintAttr);
      }
      view.setOnClickListener(v -> processClick(mResult, mOrder));
    }

    @Override
    void bind(@NonNull SearchResult result, int order)
    {
      mResult = result;
      mOrder = order;
      final MaterialTextView titleView = getTitleView();

      if (titleView != null)
        titleView.setText(mResult.getFormattedTitle(titleView.getContext()));
    }

    @AttrRes
    int getTintAttr()
    {
      return androidx.appcompat.R.attr.colorAccent;
    }

    abstract MaterialTextView getTitleView();

    abstract void processClick(SearchResult result, int order);
  }

  private class SuggestViewHolder extends BaseResultViewHolder
  {
    SuggestViewHolder(@NonNull View view)
    {
      super(view);
    }

    @Override
    MaterialTextView getTitleView()
    {
      return (MaterialTextView) itemView;
    }

    @Override
    void processClick(SearchResult result, int order)
    {
      mSearchFragment.setQuery(result.suggestion, result.type == SearchResult.TYPE_PURE_SUGGEST);
    }
  }

  /** Atlas: someone from the contacts whose name is being typed; a tap searches for their address. */
  private class ContactViewHolder extends SearchDataViewHolder
  {
    ContactViewHolder(@NonNull View view)
    {
      super(view);
      final MaterialTextView text = (MaterialTextView) view;
      text.setSingleLine(false);
      // Two or three lines: the row grows with them instead of keeping the one-line height.
      final int gap = view.getResources().getDimensionPixelSize(R.dimen.margin_half);
      text.getLayoutParams().height = ViewGroup.LayoutParams.WRAP_CONTENT;
      text.setMinimumHeight(view.getResources().getDimensionPixelSize(R.dimen.search_item_height));
      text.setPaddingRelative(text.getPaddingStart(), gap, text.getPaddingEnd(), gap);
      text.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_contacts, 0, 0, 0);
      Graphics.tint(text, androidx.appcompat.R.attr.colorAccent);
    }

    @Override
    void bind(@NonNull SearchResult result, int position)
    {}

    void bind(@NonNull ContactPlaces.Place place)
    {
      final SpannableString lines = new SpannableString(place.name + "\n" + place.address);
      lines.setSpan(new StyleSpan(Typeface.BOLD), 0, place.name.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      ((MaterialTextView) itemView).setText(lines);
      itemView.setOnClickListener(v -> mSearchFragment.setQueryFromContact(place.address));
    }
  }

  /** Atlas: under a typed address, the offer to look it up on an address server; nothing is sent before the press. */
  private class OnlineViewHolder extends SearchDataViewHolder
  {
    OnlineViewHolder(@NonNull View view)
    {
      super(view);
      final MaterialTextView text = (MaterialTextView) view;
      text.setSingleLine(false);
      final int gap = view.getResources().getDimensionPixelSize(R.dimen.margin_half);
      text.getLayoutParams().height = ViewGroup.LayoutParams.WRAP_CONTENT;
      text.setMinimumHeight(view.getResources().getDimensionPixelSize(R.dimen.search_item_height));
      text.setPaddingRelative(text.getPaddingStart(), gap, text.getPaddingEnd(), gap);
      text.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_cloud_download, 0, 0, 0);
      Graphics.tint(text, androidx.appcompat.R.attr.colorAccent);
    }

    @Override
    void bind(@NonNull SearchResult result, int position)
    {}

    void bind(@NonNull String query)
    {
      ((MaterialTextView) itemView).setText(itemView.getResources().getString(R.string.online_address_row, query));
      itemView.setOnClickListener(
          v -> com.wanderwildwood.chizu.OnlineAddress.lookUp(mSearchFragment.requireActivity(), query));
    }
  }

  /** Atlas: an address found online while it is typed; a tap shows it on the map. */
  private class FoundViewHolder extends SearchDataViewHolder
  {
    FoundViewHolder(@NonNull View view)
    {
      super(view);
      final MaterialTextView text = (MaterialTextView) view;
      text.setSingleLine(false);
      final int gap = view.getResources().getDimensionPixelSize(R.dimen.margin_half);
      text.getLayoutParams().height = ViewGroup.LayoutParams.WRAP_CONTENT;
      text.setMinimumHeight(view.getResources().getDimensionPixelSize(R.dimen.search_item_height));
      text.setPaddingRelative(text.getPaddingStart(), gap, text.getPaddingEnd(), gap);
      Graphics.tint(text, androidx.appcompat.R.attr.colorAccent);
    }

    @Override
    void bind(@NonNull SearchResult result, int position)
    {}

    void bind(@NonNull OnlineAddress.Found found, @NonNull String typed)
    {
      ((MaterialTextView) itemView).setText(
          found.here ? itemView.getResources().getString(R.string.online_address_here_row,
                                                         OnlineAddress.label(itemView.getContext(), found))
                     : OnlineAddress.label(itemView.getContext(), found));
      itemView.setOnClickListener(v -> OnlineAddress.choose(mSearchFragment.requireActivity(), typed, found));
    }
  }

  /** Atlas: until the first result is there. */
  private static class WaitViewHolder extends SearchDataViewHolder
  {
    WaitViewHolder(@NonNull View view)
    {
      super(view);
      Graphics.tint((MaterialTextView) view, androidx.appcompat.R.attr.colorAccent);
      ((MaterialTextView) view).setText(R.string.search_going_on);
    }

    @Override
    void bind(@NonNull SearchResult result, int position)
    {}
  }

  /** Atlas: nothing was found. A row at the top, because the keyboard and the map button cover the middle. */
  private static class NothingViewHolder extends SearchDataViewHolder
  {
    NothingViewHolder(@NonNull View view)
    {
      super(view);
      final MaterialTextView text = (MaterialTextView) view;
      text.setSingleLine(false);
      final Resources resources = view.getResources();
      final int gap = resources.getDimensionPixelSize(R.dimen.margin_half);
      text.getLayoutParams().height = ViewGroup.LayoutParams.WRAP_CONTENT;
      text.setMinimumHeight(resources.getDimensionPixelSize(R.dimen.search_item_height));
      text.setPaddingRelative(text.getPaddingStart(), gap, text.getPaddingEnd(), gap);
      Graphics.tint(text, androidx.appcompat.R.attr.colorAccent);
      final String title = resources.getString(R.string.search_not_found);
      final SpannableString lines = new SpannableString(title + "\n" + resources.getString(R.string.search_not_found_query));
      lines.setSpan(new StyleSpan(Typeface.BOLD), 0, title.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      text.setText(lines);
    }

    @Override
    void bind(@NonNull SearchResult result, int position)
    {}
  }

  private class ResultViewHolder extends BaseResultViewHolder
  {
    @NonNull
    final View mFrame;
    @NonNull
    final MaterialTextView mName;
    @NonNull
    final MaterialTextView mOpen;
    @NonNull
    final MaterialTextView mDescription;
    @NonNull
    final MaterialTextView mRegion;
    @NonNull
    final MaterialTextView mDistance;

    @Override
    int getTintAttr()
    {
      return 0;
    }

    ResultViewHolder(@NonNull View view)
    {
      super(view);
      mFrame = view;
      mName = view.findViewById(R.id.title);
      mOpen = view.findViewById(R.id.open);
      mDescription = view.findViewById(R.id.description);
      mRegion = view.findViewById(R.id.region);
      mDistance = view.findViewById(R.id.distance);
    }

    @Override
    MaterialTextView getTitleView()
    {
      return mName;
    }

    @Override
    void bind(@NonNull SearchResult result, int order)
    {
      super.bind(result, order);
      setBackground();

      formatOpeningHours(mResult);
      UiUtils.setTextAndHideIfEmpty(mDescription, mResult.description.description);
      mRegion.setText(mResult.getFormattedAddress(mRegion.getContext()));
      UiUtils.setTextAndHideIfEmpty(mDistance, mResult.description.distance.toString(mFrame.getContext()));
    }

    private void formatOpeningHours(SearchResult result)
    {
      final Resources resources = mSearchFragment.getResources();

      if (result.description.openNow != SearchResult.OPEN_NOW_YES
          && result.description.openNow != SearchResult.OPEN_NOW_NO)
      {
        // Hide if unknown opening hours state
        UiUtils.hide(mOpen);
        return;
      }

      final boolean isOpen = result.description.openNow == SearchResult.OPEN_NOW_YES;
      final int minsToNextState = isOpen ? result.description.minutesUntilClosed : result.description.minutesUntilOpen;

      final boolean shortHorizonClosing = isOpen && minsToNextState >= 0 && minsToNextState <= SHORT_HORIZON_CLOSE_MIN;
      final boolean shortHorizonOpening = !isOpen && minsToNextState >= 0 && minsToNextState <= SHORT_HORIZON_OPEN_MIN;

      if (shortHorizonClosing || shortHorizonOpening)
      {
        final String minsToChangeStr = resources.getQuantityString(
            R.plurals.minutes_short, Math.max(minsToNextState, 1), Math.max(minsToNextState, 1));
        final String nextChangeFormatted =
            resources.getString(isOpen ? R.string.closes_in : R.string.opens_in, minsToChangeStr);

        UiUtils.setTextAndShow(mOpen, nextChangeFormatted);
        mOpen.setTextColor(ContextCompat.getColor(mSearchFragment.getContext(), R.color.base_yellow));
      }
      else
      {
        UiUtils.setTextAndShow(
            mOpen, isOpen ? resources.getString(R.string.editor_time_open) : resources.getString(R.string.closed));
        mOpen.setTextColor(
            ContextCompat.getColor(mSearchFragment.getContext(), isOpen ? R.color.base_green : R.color.base_red));
      }
    }

    private void setBackground()
    {
      final Context context = mSearchFragment.requireActivity();
      final int itemBg = ThemeUtils.getResource(context, R.attr.clickableBackground);
      mFrame.setBackgroundResource(itemBg);
    }

    @Override
    void processClick(SearchResult result, int order)
    {
      // Atlas: a result opens its place screen in search (Directory); a route-point pick still drops in.
      mSearchFragment.openResult(result, order);
    }
  }

  /**
   * Atlas: the open state as the result row words it ("Open", "Closed", "Closes in 20 min",
   * "Opens in 10 min"), for the Directory place screen. Null when the hours are not known.
   */
  @Nullable
  static String openState(@NonNull Resources resources, @NonNull SearchResult result)
  {
    if (result.description == null
        || (result.description.openNow != SearchResult.OPEN_NOW_YES
            && result.description.openNow != SearchResult.OPEN_NOW_NO))
      return null;

    final boolean isOpen = result.description.openNow == SearchResult.OPEN_NOW_YES;
    final int minsToNextState = isOpen ? result.description.minutesUntilClosed : result.description.minutesUntilOpen;
    final boolean shortHorizonClosing = isOpen && minsToNextState >= 0 && minsToNextState <= SHORT_HORIZON_CLOSE_MIN;
    final boolean shortHorizonOpening = !isOpen && minsToNextState >= 0 && minsToNextState <= SHORT_HORIZON_OPEN_MIN;
    if (shortHorizonClosing || shortHorizonOpening)
    {
      final String minsToChangeStr = resources.getQuantityString(
          R.plurals.minutes_short, Math.max(minsToNextState, 1), Math.max(minsToNextState, 1));
      return resources.getString(isOpen ? R.string.closes_in : R.string.opens_in, minsToChangeStr);
    }
    return isOpen ? resources.getString(R.string.editor_time_open) : resources.getString(R.string.closed);
  }

  SearchAdapter(SearchFragment fragment)
  {
    mSearchFragment = fragment;
    mBusStop = fragment.getString(app.organicmaps.sdk.R.string.type_highway_bus_stop);
  }

  @NonNull
  @Override
  public SearchDataViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType)
  {
    final LayoutInflater inflater = LayoutInflater.from(parent.getContext());

    return switch (viewType)
    {
      case SearchResult.TYPE_SUGGEST, SearchResult.TYPE_PURE_SUGGEST ->
        new SuggestViewHolder(inflater.inflate(R.layout.item_search_suggest, parent, false));
      case TYPE_CONTACT ->
        new ContactViewHolder(inflater.inflate(R.layout.item_search_suggest, parent, false));
      case TYPE_ONLINE ->
        new OnlineViewHolder(inflater.inflate(R.layout.item_search_suggest, parent, false));
      case TYPE_FOUND ->
        new FoundViewHolder(inflater.inflate(R.layout.item_search_suggest, parent, false));
      case TYPE_WAIT ->
        new WaitViewHolder(inflater.inflate(R.layout.item_search_suggest, parent, false));
      case TYPE_NOTHING ->
        new NothingViewHolder(inflater.inflate(R.layout.item_search_suggest, parent, false));
      case SearchResult.TYPE_RESULT ->
        new ResultViewHolder(inflater.inflate(R.layout.item_search_result, parent, false));
      default -> throw new IllegalArgumentException("Unhandled view type given");
    };
  }

  @Override
  public void onBindViewHolder(@NonNull SearchDataViewHolder holder, int position)
  {
    // A result keeps its own number, which the map goes by.
    final Object row = mRows.get(position);
    if (row instanceof ContactPlaces.Place place)
      ((ContactViewHolder) holder).bind(place);
    else if (row instanceof OnlineAddress.Found found)
      ((FoundViewHolder) holder).bind(found, mFoundFor);
    else if (row instanceof Integer order)
      holder.bind(mResults[order], order);
    else if (holder instanceof OnlineViewHolder online)
      online.bind(mOnlineQuery);
  }

  @Override
  public int getItemViewType(int position)
  {
    final Object row = mRows.get(position);
    if (row instanceof ContactPlaces.Place)
      return TYPE_CONTACT;
    if (row instanceof OnlineAddress.Found)
      return TYPE_FOUND;
    if (row instanceof Integer order)
      return mResults[order].type;
    return ((Long) row).intValue();
  }

  @Override
  public long getItemId(int position)
  {
    return position;
  }

  @Override
  public int getItemCount()
  {
    return mRows.size();
  }

  public void clear()
  {
    mTyped = "";
    mPlan = null;
    mSearching = false;
    refreshData(null);
  }

  /** Atlas: a new search begins: what was typed, and what the engine is asked for it. */
  void begin(@NonNull String typed, @NonNull SearchWords.Plan plan)
  {
    mTyped = typed;
    mPlan = plan;
    mSearching = true;
    arrange();
  }

  /** Atlas: the search has found all it will. */
  void end()
  {
    mSearching = false;
    arrange();
  }

  /** Atlas: whether anything was found, by the engine or among the contacts. */
  boolean isEmpty()
  {
    return mContacts.isEmpty() && mFoundOnline.isEmpty() && (mResults == null || mResults.length == 0);
  }

  /** Atlas: whether one of the results is what was asked for: the name, and the street or town when one was typed. */
  boolean isAnswered()
  {
    if (mResults == null || mPlan == null)
      return false;
    for (SearchResult result : mResults)
      if (result.type == SearchResult.TYPE_RESULT && SearchWords.answersNearly(result.name, mPlan.name) && isThere(result))
        return true;
    return false;
  }

  /** Whether the name and the kind of place have every word typed: a hospital, not a clinic, for "hospital". */
  private boolean isExact(@NonNull SearchResult result)
  {
    if (mPlan == null || mPlan.name.isEmpty())
      return true;
    final String kind = result.description == null ? "" : result.description.localizedFeatureType;
    return SearchWords.isExact(result.name, kind, mPlan.name);
  }

  private boolean isThere(@NonNull SearchResult result)
  {
    if (mPlan == null || mPlan.near.isEmpty())
      return true;
    final String region = result.description == null ? "" : result.description.region;
    return SearchWords.isNear(result.name + " " + region, mPlan.near);
  }

  /**
   * Atlas: puts the rows in order: people from the contacts, the online lookup, what it found while typing, the best results, the streets and
   * towns that complete the words, and the other results. Bus stops named after a place come
   * after the places, what has every word typed comes before the rest, and with a street or town typed, what is there
   * comes first.
   */
  private void arrange()
  {
    final List<Object> rows = new ArrayList<>(mContacts);
    final boolean isAddress = OnlineAddress.looksLikeAddress(mOnlineQuery);
    if (mOnlineQuery != null && isAddress)
      rows.add((long) TYPE_ONLINE);
    rows.addAll(mFoundOnline); // Under the row above, so that it does not move away from a finger when they come.

    final List<Integer> offers = new ArrayList<>();
    final List<Integer> there = new ArrayList<>();
    final List<Integer> less = new ArrayList<>();
    final List<Integer> elsewhere = new ArrayList<>();
    final List<Integer> stops = new ArrayList<>();
    final List<String> typed = SearchWords.words(mTyped);
    final boolean wantsStops = typed.contains("bus") || typed.contains("stop");
    for (int i = 0; mResults != null && i < mResults.length; i++)
    {
      final SearchResult result = mResults[i];
      if (result.type != SearchResult.TYPE_RESULT)
      {
        if (SearchWords.isWorthOffering(result.name, mTyped))
          offers.add(i);
      }
      else if (!wantsStops && result.description != null && mBusStop.equals(result.description.localizedFeatureType))
        stops.add(i);
      else
        (!isThere(result) ? elsewhere : isExact(result) ? there : less).add(i);
    }
    there.addAll(less);
    there.addAll(elsewhere);
    there.addAll(stops);

    final int first = Math.min(RESULTS_FIRST, there.size());
    rows.addAll(there.subList(0, first));
    if (first > 0 || !mSearching)
      rows.addAll(offers);
    else
      rows.add((long) TYPE_WAIT);
    // A name is offered an online lookup after what the maps on the phone have best.
    if (mOnlineQuery != null && !isAddress)
      rows.add((long) TYPE_ONLINE);
    rows.addAll(there.subList(first, there.size()));
    if (!mSearching && !mTyped.trim().isEmpty() && isEmpty())
      rows.add((long) TYPE_NOTHING);
    mRows = rows;
    notifyDataSetChanged();
  }

  /** Atlas: the typed address to offer an online lookup for, or null for no such row (see OnlineAddress). */
  void setOnlineQuery(@Nullable String query)
  {
    if (android.text.TextUtils.equals(mOnlineQuery, query))
      return;
    mOnlineQuery = query;
    arrange();
  }

  /** Atlas: what was found online for the typed words, to show under the online row (see OnlineAddress.suggest). */
  void setFoundOnline(@NonNull String typed, @NonNull List<OnlineAddress.Found> found)
  {
    if (mFoundOnline.isEmpty() && found.isEmpty())
      return;
    mFoundOnline = found;
    mFoundFor = typed;
    arrange();
  }

  /** Atlas: the people to offer above the results (see ContactPlaces). */
  void setContacts(@NonNull List<ContactPlaces.Place> contacts)
  {
    if (mContacts.isEmpty() && contacts.isEmpty())
      return;
    mContacts = contacts;
    arrange();
  }

  void refreshData(@Nullable SearchResult[] results)
  {
    mResults = results;
    arrange();
  }
}
