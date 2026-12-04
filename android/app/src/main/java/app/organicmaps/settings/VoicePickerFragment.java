package app.organicmaps.settings;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;
import androidx.preference.PreferenceGroup;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.preference.PreferenceScreen;
import app.organicmaps.R;
import app.organicmaps.sdk.sound.TtsPlayer;
import com.google.android.material.color.MaterialColors;
import com.wanderwildwood.chizu.ui.DarkAlertDialogBuilder;
import com.wanderwildwood.chizu.ui.PagedList;
import com.wanderwildwood.chizu.voice.Voice;
import com.wanderwildwood.chizu.voice.VoiceDownload;
import com.wanderwildwood.chizu.voice.VoiceSample;
import com.wanderwildwood.chizu.voice.Voices;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Settings, Navigation, Voice instructions, Voice: every voice Atlas can download, by language.
 *
 * Each language is a drawer: a press opens it and shuts the one that was open, a second press shuts
 * it. The page opens on the drawer of the voice in use (or the phone's language). The phone's own
 * language comes first, then the languages with a voice on the phone, then the rest by name. A
 * press on a voice opens it: listen to a few seconds of it first (streamed, nothing
 * kept), then download it, use it, or remove it from the phone. A fetched voice is used at once.
 */
public class VoicePickerFragment extends BaseXmlSettingsFragment
    implements VoiceDownload.Listener, VoiceSample.Listener
{
  private final Map<String, Preference> mRows = new LinkedHashMap<>();
  // Each language's drawer: its heading row and its voices.
  private final Map<String, Preference> mHeads = new LinkedHashMap<>();
  private final Map<String, List<Voice>> mByLanguage = new LinkedHashMap<>();
  @Nullable
  private String mOpenLanguage;
  @Nullable
  private AlertDialog mOpen;
  @Nullable
  private Voice mOpenVoice;

  @Override
  protected int getXmlResources()
  {
    return R.xml.prefs_voice_picker;
  }

  @Override
  public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState)
  {
    super.onViewCreated(view, savedInstanceState);
    PagedList.turnsAPageOnSwipe(getListView());
    fill();
  }

  @Override
  public void onResume()
  {
    super.onResume();
    VoiceDownload.listen(this);
    refreshRows();
  }

  @Override
  public void onPause()
  {
    VoiceDownload.unlisten(this);
    VoiceSample.stop();
    if (mOpen != null)
      mOpen.dismiss();
    super.onPause();
  }

  // The list.

  private void fill()
  {
    final Context context = requireContext();
    final PreferenceScreen screen = getPreferenceScreen();
    screen.removeAll();
    mRows.clear();
    mHeads.clear();
    mByLanguage.clear();

    final Locale phone = Locale.getDefault();
    final Map<String, List<Voice>> byLanguage = mByLanguage;
    for (Voice voice : Voices.all(context))
    {
      final String key = voice.locale.toLanguageTag();
      List<Voice> list = byLanguage.get(key);
      if (list == null)
        byLanguage.put(key, list = new ArrayList<>());
      list.add(voice);
    }
    final List<String> order = new ArrayList<>(byLanguage.keySet());
    order.sort((a, b) -> {
      final int ra = rank(context, a, byLanguage.get(a), phone);
      final int rb = rank(context, b, byLanguage.get(b), phone);
      if (ra != rb)
        return ra - rb;
      return title(a).compareToIgnoreCase(title(b));
    });

    if (mOpenLanguage == null)
      mOpenLanguage = firstOpen(context, order);
    for (String key : order)
    {
      final Preference head = new Preference(context);
      head.setKey("language." + key);
      head.setTitle(title(key));
      head.setPersistent(false);
      head.setSingleLineTitle(false);
      head.setOnPreferenceClickListener(p -> {
        toggle(key);
        return true;
      });
      screen.addPreference(head);
      mHeads.put(key, head);
      for (Voice voice : byLanguage.get(key))
      {
        final Preference row = new Preference(context);
        row.setKey(voice.id);
        row.setTitle(voice.speaker);
        row.setPersistent(false);
        row.setIconSpaceReserved(true); // Set in under its language's heading.
        row.setSingleLineTitle(false);
        row.setOnPreferenceClickListener(p -> {
          open(voice);
          return true;
        });
        screen.addPreference(row);
        mRows.put(voice.id, row);
      }
    }
    showDrawers();
    refreshRows();
  }

  /** The drawer open when the page opens: the voice in use's language, else the first (the phone's). */
  @Nullable
  private String firstOpen(@NonNull Context context, @NonNull List<String> order)
  {
    final Voice inUse = Voices.chosen(context, Locale.getDefault().getLanguage());
    if (inUse != null)
      return inUse.locale.toLanguageTag();
    final List<Voice> onPhone = Voices.onPhone(context);
    if (!onPhone.isEmpty())
      return onPhone.get(0).locale.toLanguageTag();
    return order.isEmpty() ? null : order.get(0);
  }

  private void toggle(@NonNull String language)
  {
    mOpenLanguage = language.equals(mOpenLanguage) ? null : language;
    showDrawers();
    // The opened drawer starts the page, so its voices are all on the screen below it.
    final Preference head = mHeads.get(language);
    if (head == null || mOpenLanguage == null)
      return;
    // After the list has taken in the shown rows: the heading to the top of the page, not merely onto it.
    final RecyclerView list = getListView();
    list.post(() -> {
      if (!(list.getAdapter() instanceof PreferenceGroup.PreferencePositionCallback)
          || !(list.getLayoutManager() instanceof LinearLayoutManager))
        return;
      final int at = ((PreferenceGroup.PreferencePositionCallback) list.getAdapter()).getPreferenceAdapterPosition(head);
      if (at >= 0)
        ((LinearLayoutManager) list.getLayoutManager()).scrollToPositionWithOffset(at, 0);
    });
  }

  private void showDrawers()
  {
    final Context context = requireContext();
    final int ink = MaterialColors.getColor(context, android.R.attr.textColorPrimary, Color.BLACK);
    for (Map.Entry<String, Preference> e : mHeads.entrySet())
    {
      final boolean open = e.getKey().equals(mOpenLanguage);
      final Drawable icon = context.getDrawable(open ? R.drawable.ic_expand_less : R.drawable.ic_expand_more);
      if (icon != null)
      {
        icon.mutate().setTint(ink);
        e.getValue().setIcon(icon);
      }
      for (Voice voice : mByLanguage.get(e.getKey()))
      {
        final Preference row = mRows.get(voice.id);
        if (row != null)
          row.setVisible(open);
      }
    }
  }

  /** A shut drawer's heading tells what is inside: "4 voices · Kristin in use". */
  @NonNull
  private String drawerSummary(@NonNull String language)
  {
    final Context context = requireContext();
    final List<Voice> voices = mByLanguage.get(language);
    final StringBuilder out = new StringBuilder(
        getResources().getQuantityString(R.plurals.voice_count, voices.size(), voices.size()));
    final Voice running = VoiceDownload.running();
    for (Voice voice : voices)
    {
      if (running != null && running.id.equals(voice.id))
        out.append(" · ").append(voice.speaker).append(": ").append(state(voice));
      else if (Voices.isOnPhone(context, voice))
        out.append(" · ").append(voice.speaker).append(": ").append(state(voice).toLowerCase(Locale.getDefault()));
    }
    return out.toString();
  }

  private static int rank(@NonNull Context context, @NonNull String tag, @NonNull List<Voice> voices,
                          @NonNull Locale phone)
  {
    final Locale locale = Locale.forLanguageTag(tag);
    if (locale.getLanguage().equals(phone.getLanguage()) && locale.getCountry().equals(phone.getCountry()))
      return 0;
    if (locale.getLanguage().equals(phone.getLanguage()))
      return 1;
    for (Voice voice : voices)
      if (Voices.isOnPhone(context, voice))
        return 2;
    return 3;
  }

  @NonNull
  private static String title(@NonNull String tag)
  {
    final Locale locale = Locale.forLanguageTag(tag);
    // The language in its own words, as the phone's language list shows it, and in the phone's.
    final String own = locale.getDisplayName(locale);
    final String here = locale.getDisplayName();
    final String first = own.isEmpty() ? here : Character.toUpperCase(own.charAt(0)) + own.substring(1);
    return first.equals(here) ? first : first + " · " + here;
  }

  private void refreshRows()
  {
    if (!isAdded())
      return;
    for (Voice voice : Voices.all(requireContext()))
    {
      final Preference row = mRows.get(voice.id);
      if (row != null)
        row.setSummary(state(voice));
    }
    for (Map.Entry<String, Preference> e : mHeads.entrySet())
      e.getValue().setSummary(drawerSummary(e.getKey()));
  }

  @NonNull
  private String state(@NonNull Voice voice)
  {
    final Context context = requireContext();
    final Voice running = VoiceDownload.running();
    if (running != null && running.id.equals(voice.id))
    {
      final int percent = VoiceDownload.percent();
      return percent < 0 ? getString(R.string.voice_unpacking) : getString(R.string.voice_fetching_short, percent);
    }
    if (Voices.isOnPhone(context, voice))
    {
      final Voice inUse = Voices.chosen(context, voice.locale.getLanguage());
      return getString(inUse != null && inUse.id.equals(voice.id) ? R.string.voice_in_use : R.string.voice_on_phone);
    }
    final Voice failed = VoiceDownload.failed();
    if (failed != null && failed.id.equals(voice.id))
      return getString(R.string.voice_failed_short);
    return getString(R.string.voice_size, Voices.megabytes(voice), voice.quality);
  }

  // One voice.

  private void open(@NonNull Voice voice)
  {
    final Context context = requireContext();
    final boolean onPhone = Voices.isOnPhone(context, voice);
    final Voice chosen = Voices.chosen(context, voice.locale.getLanguage());
    final boolean inUse = onPhone && chosen != null && chosen.id.equals(voice.id);
    final boolean busy = VoiceDownload.running() != null;

    final StringBuilder about = new StringBuilder();
    if (onPhone)
      about.append(getString(inUse ? R.string.voice_in_use : R.string.voice_on_phone));
    else
      about.append(getString(R.string.voice_download_size, Voices.megabytes(voice)));
    about.append("\n").append(getString(R.string.voice_quality, voice.quality));
    about.append("\n").append(getString(R.string.voice_license, voice.license));
    if (!onPhone && !voice.sample.isEmpty())
      about.append("\n\n").append(getString(R.string.voice_listen_note));

    final DarkAlertDialogBuilder builder = new DarkAlertDialogBuilder(requireActivity(), R.style.MwmTheme_M3_AlertDialog);
    builder.setTitle(Voices.name(voice)).setMessage(about.toString());
    if (!voice.sample.isEmpty())
      builder.setNeutralButton(R.string.voice_listen, null); // Set below, so that it does not close the dialog.
    if (!onPhone)
      builder.setPositiveButton(R.string.download, (d, w) -> download(voice));
    else if (!inUse)
      builder.setPositiveButton(R.string.voice_use, (d, w) -> use(voice));
    if (onPhone)
      builder.setNegativeButton(R.string.voice_remove, (d, w) -> askToRemove(voice));
    else
      builder.setNegativeButton(R.string.cancel, null);

    final AlertDialog dialog = builder.create();
    dialog.setOnDismissListener(d -> {
      VoiceSample.stop();
      mOpen = null;
      mOpenVoice = null;
    });
    dialog.show();
    mOpen = dialog;
    mOpenVoice = voice;

    final Button listen = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
    if (listen != null)
      listen.setOnClickListener(v -> {
        final Voice playing = VoiceSample.playing();
        if (playing != null && playing.id.equals(voice.id))
        {
          VoiceSample.stop();
          onSampleState(voice, false, false);
        }
        else
          VoiceSample.play(voice, this);
      });
    final Button get = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
    if (get != null && !onPhone && busy)
      get.setEnabled(false); // One download at a time.
  }

  @Override
  public void onSampleState(@NonNull Voice voice, boolean playing, boolean failed)
  {
    if (mOpen == null || mOpenVoice == null || !mOpenVoice.id.equals(voice.id))
      return;
    final Button listen = mOpen.getButton(AlertDialog.BUTTON_NEUTRAL);
    if (listen != null)
      listen.setText(playing ? R.string.voice_stop : R.string.voice_listen);
    if (failed && isAdded())
      Toast.makeText(requireContext(), R.string.voice_listen_failed, Toast.LENGTH_SHORT).show();
  }

  private void download(@NonNull Voice voice)
  {
    VoiceDownload.start(requireContext(), voice);
    refreshRows();
  }

  private void use(@NonNull Voice voice)
  {
    Voices.choose(requireContext(), voice);
    TtsPlayer.INSTANCE.reload(voice.locale);
    refreshRows();
  }

  private void askToRemove(@NonNull Voice voice)
  {
    new DarkAlertDialogBuilder(requireActivity(), R.style.MwmTheme_M3_AlertDialog)
        .setTitle(R.string.voice_remove_title)
        .setMessage(getString(R.string.voice_remove_one, Voices.name(voice)))
        .setPositiveButton(R.string.voice_remove, (d, w) -> {
          final Context context = requireContext();
          Voices.remove(context, voice);
          // Another voice of the language takes over, if there is one; with none left, the language goes quiet.
          final Voice next = Voices.find(context, Voices.iso3(voice.locale), Voices.iso3Country(voice.locale));
          if (next != null)
            Voices.choose(context, next);
          if (Voices.onPhone(context).isEmpty())
            TtsPlayer.setEnabled(false);
          TtsPlayer.INSTANCE.reload();
          refreshRows();
        })
        .setNegativeButton(R.string.cancel, null)
        .show();
  }

  @Override
  public void onProgress(@NonNull Voice voice, int percent)
  {
    final Preference row = mRows.get(voice.id);
    if (row != null && isAdded())
    {
      row.setSummary(state(voice));
      final Preference head = mHeads.get(voice.locale.toLanguageTag());
      if (head != null)
        head.setSummary(drawerSummary(voice.locale.toLanguageTag()));
    }
  }

  @Override
  public void onDone(@NonNull Voice voice, boolean ok)
  {
    refreshRows();
    if (!ok && isAdded() && VoiceDownload.failed() != null)
      Toast.makeText(requireContext(), R.string.voice_failed, Toast.LENGTH_LONG).show();
  }
}
