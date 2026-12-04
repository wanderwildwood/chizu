package app.organicmaps.settings;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.SeekBarPreference;
import androidx.preference.TwoStatePreference;
import app.organicmaps.R;
import app.organicmaps.sdk.sound.LanguageData;
import app.organicmaps.sdk.sound.TtsPlayer;
import app.organicmaps.sdk.util.Config;
import app.organicmaps.util.Utils;
import com.wanderwildwood.chizu.ui.DarkAlertDialogBuilder;
import com.wanderwildwood.chizu.voice.Voice;
import com.wanderwildwood.chizu.voice.VoiceDownload;
import com.wanderwildwood.chizu.voice.VoiceSample;
import com.wanderwildwood.chizu.voice.Voices;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Settings, Navigation, Voice instructions.
 *
 * Atlas: the directions are spoken by a voice of Atlas's own (com.wanderwildwood.chizu.voice), not by
 * a speech engine of the phone's. A voice is fetched when the switch is first turned on and the
 * question is answered (it can be listened to first, or another picked); the "Voice" row says which
 * voice speaks and opens the list of all of them. The rows for the phone's speech settings are gone.
 */
public class VoiceInstructionsSettingsFragment extends BaseXmlSettingsFragment
    implements VoiceDownload.Listener, VoiceSample.Listener
{
  @NonNull
  @SuppressWarnings("NotNullFieldNotInitialized")
  private TwoStatePreference mTtsPrefEnabled;
  @NonNull
  @SuppressWarnings("NotNullFieldNotInitialized")
  private Preference mVoice;
  @NonNull
  @SuppressWarnings("NotNullFieldNotInitialized")
  private ListPreference mTtsPrefLanguages;
  @NonNull
  @SuppressWarnings("NotNullFieldNotInitialized")
  private SeekBarPreference mTtsVolume;
  @NonNull
  @SuppressWarnings("NotNullFieldNotInitialized")
  private TwoStatePreference mTtsPrefStreetNames;
  @NonNull
  @SuppressWarnings("NotNullFieldNotInitialized")
  private Preference mTtsVoiceTest;

  private List<String> mTtsTestStringArray;
  private int mTestStringIndex;

  @NonNull
  private final Map<String, LanguageData> mLanguages = new HashMap<>();
  private LanguageData mCurrentLanguage;
  @Nullable
  private androidx.appcompat.app.AlertDialog mAsk;

  private final Preference.OnPreferenceChangeListener mEnabledListener = (preference, newValue) ->
  {
    final boolean set = (Boolean) newValue;
    if (!set)
    {
      TtsPlayer.setEnabled(false);
      showRows(false);
      return true;
    }

    if (Voices.onPhone(requireContext()).isEmpty())
    {
      askToFetch();
      return false;
    }

    final LanguageData lang = usableLanguage();
    if (lang == null)
      return false;
    setLanguage(lang);
    return true;
  };

  private final Preference.OnPreferenceChangeListener mLangListener = (preference, newValue) ->
  {
    if (newValue == null)
      return false;
    final LanguageData lang = mLanguages.get((String) newValue);
    if (lang == null || !lang.downloaded)
      return false;
    setLanguage(lang);
    return false;
  };

  private final Preference.OnPreferenceChangeListener mStreetNameListener = (preference, newValue) ->
  {
    Config.TTS.setAnnounceStreets((Boolean) newValue);
    return true;
  };

  @Override
  protected int getXmlResources()
  {
    return R.xml.prefs_voice_instructions;
  }

  @Override
  public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState)
  {
    super.onViewCreated(view, savedInstanceState);

    mTtsPrefEnabled = getPreference(getString(R.string.pref_tts_enabled));
    mVoice = getPreference(getString(R.string.pref_tts_voice));
    mTtsPrefLanguages = getPreference(getString(R.string.pref_tts_language));
    mTtsPrefStreetNames = getPreference(getString(R.string.pref_tts_street_names));
    mTtsVoiceTest = getPreference(getString(R.string.pref_tts_test_voice));

    mVoice.setOnPreferenceClickListener(pref -> {
      openVoices();
      return true;
    });

    mTtsVoiceTest.setOnPreferenceClickListener(pref -> {
      if (mTtsTestStringArray == null)
        return false;

      Utils.showSnackbar(view, getString(R.string.pref_tts_playing_test_voice));
      TtsPlayer.INSTANCE.speak(mTtsTestStringArray.get(mTestStringIndex));
      mTestStringIndex++;
      if (mTestStringIndex >= mTtsTestStringArray.size())
        mTestStringIndex = 0;
      return true;
    });

    TtsPlayer.sOnReloadCallback = () -> {
      if (isAdded())
        updateTts();
    };

    initVolume();
    updateTts();
  }

  @Override
  public void onResume()
  {
    super.onResume();
    VoiceDownload.listen(this);
    updateTts();
  }

  @Override
  public void onPause()
  {
    VoiceDownload.unlisten(this);
    VoiceSample.stop();
    if (mAsk != null)
      mAsk.dismiss();
    super.onPause();
  }

  @Override
  public void onDestroyView()
  {
    TtsPlayer.sOnReloadCallback = null;
    super.onDestroyView();
  }

  // The voice.

  @NonNull
  private Voice offeredVoice()
  {
    final Locale here = Locale.getDefault();
    final Voice chosen = Voices.chosen(requireContext(), here.getLanguage());
    if (chosen != null)
      return chosen;
    final List<Voice> onPhone = Voices.onPhone(requireContext());
    return onPhone.isEmpty() ? Voices.offered(requireContext(), here) : onPhone.get(0);
  }

  private void openVoices()
  {
    getSettingsActivity().stackFragment(VoicePickerFragment.class, getString(R.string.voice_row_title), null);
  }

  /** The switch, with no voice on the phone: the voice for the phone's language, to listen to and fetch, or another. */
  private void askToFetch()
  {
    final Voice voice = offeredVoice();
    final DarkAlertDialogBuilder builder = new DarkAlertDialogBuilder(requireActivity(), R.style.MwmTheme_M3_AlertDialog);
    builder.setTitle(R.string.voice_ask_title)
        .setMessage(getString(R.string.voice_ask_body, Voices.name(voice), Voices.megabytes(voice)))
        .setPositiveButton(R.string.download, (dialog, which) -> {
          VoiceDownload.start(requireContext(), voice);
          updateTts();
        })
        .setNegativeButton(R.string.voice_others, (dialog, which) -> openVoices());
    if (!voice.sample.isEmpty())
      builder.setNeutralButton(R.string.voice_listen, null);
    final androidx.appcompat.app.AlertDialog dialog = builder.create();
    dialog.setOnDismissListener(d -> {
      VoiceSample.stop();
      mAsk = null;
    });
    dialog.show();
    mAsk = dialog;
    final android.widget.Button listen = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL);
    if (listen != null)
      listen.setOnClickListener(v -> {
        if (VoiceSample.playing() != null)
        {
          VoiceSample.stop();
          onSampleState(voice, false, false);
        }
        else
          VoiceSample.play(voice, this);
      });
  }

  @Override
  public void onSampleState(@NonNull Voice voice, boolean playing, boolean failed)
  {
    if (mAsk == null)
      return;
    final android.widget.Button listen = mAsk.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL);
    if (listen != null)
      listen.setText(playing ? R.string.voice_stop : R.string.voice_listen);
    if (failed && isAdded())
      android.widget.Toast.makeText(requireContext(), R.string.voice_listen_failed, android.widget.Toast.LENGTH_SHORT).show();
  }

  @Override
  public void onProgress(@NonNull Voice voice, int percent)
  {
    if (isAdded())
      updateVoiceRow();
  }

  @Override
  public void onDone(@NonNull Voice voice, boolean ok)
  {
    // On success the player is restarting with the new voice; sOnReloadCallback refreshes the page.
    if (isAdded())
      updateTts();
  }

  private void updateVoiceRow()
  {
    final Context context = requireContext();
    final Voice running = VoiceDownload.running();
    if (running != null)
    {
      final int percent = VoiceDownload.percent();
      mVoice.setSummary(percent < 0 ? getString(R.string.voice_unpacking)
                                    : getString(R.string.voice_fetching, Voices.name(running), percent));
    }
    else if (VoiceDownload.failed() != null)
      mVoice.setSummary(R.string.voice_failed);
    else
    {
      final Locale speaking = TtsPlayer.INSTANCE.getVoiceLocale();
      final Voice voice = speaking != null
                              ? Voices.find(context, Voices.iso3(speaking), Voices.iso3Country(speaking))
                              : null;
      if (voice != null)
        mVoice.setSummary(Voices.name(voice));
      else if (!Voices.onPhone(context).isEmpty())
        mVoice.setSummary(Voices.name(Voices.onPhone(context).get(0)));
      else
      {
        final Voice offered = offeredVoice();
        mVoice.setSummary(getString(R.string.voice_not_fetched, Voices.name(offered), Voices.megabytes(offered)));
      }
    }
    mTtsPrefEnabled.setEnabled(running == null);
  }

  // The rows.

  @Nullable
  private LanguageData usableLanguage()
  {
    if (mCurrentLanguage != null && mCurrentLanguage.downloaded)
      return mCurrentLanguage;
    for (LanguageData lang : mLanguages.values())
      if (lang.downloaded)
        return lang;
    return null;
  }

  private void showRows(boolean show)
  {
    // One voice speaks one language: the language row is for a phone with more than one to choose from.
    // Counted by language: English (US) and English (UK) spoken by one voice are no choice.
    final java.util.Set<String> spoken = new java.util.HashSet<>();
    for (LanguageData lang : mLanguages.values())
      if (lang.downloaded)
        spoken.add(lang.locale.getLanguage());
    mTtsPrefLanguages.setVisible(show && spoken.size() > 1);
    mTtsPrefStreetNames.setVisible(show);
    mTtsVolume.setVisible(show);
    mTtsVoiceTest.setVisible(show);
  }

  private void enableListeners(boolean enable)
  {
    mTtsPrefEnabled.setOnPreferenceChangeListener(enable ? mEnabledListener : null);
    mTtsPrefLanguages.setOnPreferenceChangeListener(enable ? mLangListener : null);
    mTtsPrefStreetNames.setOnPreferenceChangeListener(enable ? mStreetNameListener : null);
  }

  private void setLanguage(@NonNull LanguageData lang)
  {
    TtsPlayer.setEnabled(true);
    TtsPlayer.INSTANCE.setLanguage(lang);
    updateTts();
  }

  private void updateTts()
  {
    enableListeners(false);

    final List<LanguageData> languages = TtsPlayer.INSTANCE.refreshLanguages();
    mLanguages.clear();
    mCurrentLanguage = null;
    mTtsTestStringArray = null;

    updateVoiceRow();
    mTtsPrefStreetNames.setChecked(Config.TTS.getAnnounceStreets());

    if (languages.isEmpty())
    {
      // No voice on the phone yet (or the engine is still starting): the switch stays, to fetch one.
      mTtsPrefEnabled.setChecked(false);
      showRows(false);
      enableListeners(true);
      return;
    }

    final CharSequence[] entries = new CharSequence[languages.size()];
    final CharSequence[] values = new CharSequence[languages.size()];
    for (int i = 0; i < languages.size(); i++)
    {
      final LanguageData lang = languages.get(i);
      entries[i] = lang.name;
      values[i] = lang.internalCode;
      mLanguages.put(lang.internalCode, lang);
    }
    mTtsPrefLanguages.setEntries(entries);
    mTtsPrefLanguages.setEntryValues(values);

    mCurrentLanguage = TtsPlayer.getSelectedLanguage(languages);
    final boolean available = (mCurrentLanguage != null && mCurrentLanguage.downloaded);
    final boolean on = available && TtsPlayer.isEnabled();
    mTtsPrefEnabled.setChecked(on);
    mTtsPrefLanguages.setSummary(available ? mCurrentLanguage.name : null);
    mTtsPrefLanguages.setValue(available ? mCurrentLanguage.internalCode : null);
    showRows(on);

    if (available)
    {
      // Update array of TTS test strings. Strings are taken from resources using selected TTS language.
      final Configuration config = new Configuration(getResources().getConfiguration());
      config.setLocale(mCurrentLanguage.locale);
      mTtsTestStringArray = Arrays.asList(
          requireContext().createConfigurationContext(config).getResources().getStringArray(R.array.app_tips));
      Collections.shuffle(mTtsTestStringArray);
      mTestStringIndex = 0;
    }

    enableListeners(true);
  }

  @SuppressWarnings("ConstantConditions")
  private void initVolume()
  {
    mTtsVolume = getPreference(getString(R.string.pref_tts_volume));
    mTtsVolume.setMin((int) (Config.TTS.Defaults.VOLUME_MIN * 100));
    mTtsVolume.setMax((int) (Config.TTS.Defaults.VOLUME_MAX * 100));
    mTtsVolume.setUpdatesContinuously(true);
    mTtsVolume.setOnPreferenceClickListener(preference -> {
      setTtsVolume(Config.TTS.Defaults.VOLUME);
      return true;
    });
    mTtsVolume.setOnPreferenceChangeListener((preference, newValue) -> {
      setTtsVolume(((float) ((int) newValue)) / 100);
      return true;
    });
    setTtsVolume(TtsPlayer.INSTANCE.getVolume());
  }

  private void setTtsVolume(final float volume)
  {
    final int volumeInt = (int) (volume * 100);
    mTtsVolume.setValue(volumeInt);
    mTtsVolume.setSummary(Integer.toString(volumeInt));
    TtsPlayer.INSTANCE.setVolume(volume);
  }
}
