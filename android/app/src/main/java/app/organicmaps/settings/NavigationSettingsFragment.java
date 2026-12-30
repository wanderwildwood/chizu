package app.organicmaps.settings;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import androidx.annotation.Keep;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.EditTextPreference;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.TwoStatePreference;
import app.organicmaps.R;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.routing.RoutingOptions;
import app.organicmaps.sdk.settings.SpeedCameraMode;
import app.organicmaps.sdk.util.Config;
import app.organicmaps.util.Utils;
import com.wanderwildwood.chizu.OnlineRoutes;
import com.wanderwildwood.chizu.StreamedMap;

@Keep
public class NavigationSettingsFragment extends BaseXmlSettingsFragment
{
  @Override
  protected int getXmlResources()
  {
    return R.xml.prefs_navigation;
  }

  @Override
  public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState)
  {
    super.onViewCreated(view, savedInstanceState);

    initOnlineRoutesPrefsCallbacks();
    initOnlineAddressPrefsCallbacks();
    initGoogleLinksPrefsCallbacks();
    initOnlineTransitPrefsCallbacks();
    initStreamedMapPrefsCallbacks();
    initPerspectivePrefsCallbacks();
    initAutoZoomPrefsCallbacks();
    initAndroidAutoSupportPrefsCallback();
    initAutoRerouteCallback();
    initSpeedCamerasPrefs();
  }

  @Override
  public void onResume()
  {
    super.onResume();
    updateVoiceInstructionsPrefsSummary();
    updateRoutingSettingsPrefsSummary();
    updateTappedLinksPref();
  }

  @Override
  public boolean onPreferenceTreeClick(Preference preference)
  {
    final String key = preference.getKey();
    if (key == null)
      return super.onPreferenceTreeClick(preference);

    if (key.equals(getString(R.string.pref_tts_screen)))
    {
      getSettingsActivity().stackFragment(VoiceInstructionsSettingsFragment.class,
                                          getString(R.string.pref_tts_enable_title), null);
    }
    else if (key.equals(getString(R.string.pref_android_auto_support)))
    {
      if (!Utils.isAndroidAutoSupported(requireContext()))
        Utils.openUrl(requireContext(), "https://www.comaps.app/support/how-to-use-android-auto/");
    }
    return super.onPreferenceTreeClick(preference);
  }

  private void updateVoiceInstructionsPrefsSummary()
  {
    final Preference pref = getPreference(getString(R.string.pref_tts_screen));
    pref.setSummary(Config.TTS.isEnabled() ? R.string.on : R.string.off);
  }

  // Atlas: the speed camera warning stays here, off the voice page; it is not a voice setting.
  private void initSpeedCamerasPrefs()
  {
    final ListPreference pref = getPreference(getString(R.string.pref_tts_speed_cameras));
    pref.setSummary(pref.getEntry());
    pref.setOnPreferenceChangeListener((preference, newValue) -> {
      final String speedCamModeValue = (String) newValue;
      final SpeedCameraMode newCamMode = SpeedCameraMode.valueOf(speedCamModeValue);
      final CharSequence summary = pref.getEntries()[newCamMode.ordinal()];
      pref.setSummary(summary);
      if (pref.getValue().equals(newValue))
        return true;

      Framework.setSpeedCamerasMode(newCamMode);
      return true;
    });
  }

  private void initAutoRerouteCallback()
  {
    TwoStatePreference autoReroutePref =
        getPreference(getString(app.organicmaps.sdk.R.string.pref_enable_auto_reroute));
    Framework.nativeSetAutoReroute(autoReroutePref.isChecked());

    autoReroutePref.setOnPreferenceChangeListener((preference, value) -> {
      Framework.nativeSetAutoReroute((boolean) value);
      return true;
    });
  }

  private void updateRoutingSettingsPrefsSummary()
  {
    final Preference pref = getPreference(getString(R.string.prefs_routing));
    pref.setSummary(RoutingOptions.hasAnyOptions(RoutingController.get().getLastRouterType()) ? R.string.on
                                                                                              : R.string.off);
  }

  // Atlas: the switch for the streamed map, and the address of a tile server of one's own.
  private void initStreamedMapPrefsCallbacks()
  {
    final TwoStatePreference onPref = getPreference(getString(R.string.pref_streamed_map));
    onPref.setChecked(StreamedMap.isOn(requireContext()));
    // The Wi-Fi-only and server rows show only while the switch is on.
    final Preference wifiRow = getPreference(getString(R.string.pref_streamed_map_wifi));
    final Preference serverRow = getPreference(getString(R.string.pref_streamed_map_server));
    wifiRow.setVisible(onPref.isChecked());
    serverRow.setVisible(onPref.isChecked());
    onPref.setOnPreferenceChangeListener((preference, newValue) -> {
      StreamedMap.setOn(requireContext(), (Boolean) newValue);
      wifiRow.setVisible((Boolean) newValue);
      serverRow.setVisible((Boolean) newValue);
      return true;
    });

    final TwoStatePreference wifiPref = getPreference(getString(R.string.pref_streamed_map_wifi));
    wifiPref.setChecked(StreamedMap.isWifiOnly(requireContext()));
    wifiPref.setOnPreferenceChangeListener((preference, newValue) -> {
      StreamedMap.setWifiOnly(requireContext(), (Boolean) newValue);
      return true;
    });

    final EditTextPreference serverPref = getPreference(getString(R.string.pref_streamed_map_server));
    final String server = StreamedMap.server(requireContext());
    serverPref.setText(server);
    serverPref.setSummary(server.isEmpty() ? getString(R.string.streamed_map_server_default) : server);
    serverPref.setOnPreferenceChangeListener((preference, newValue) -> {
      final String clean = OnlineRoutes.cleanServer((String) newValue);
      StreamedMap.setServer(requireContext(), clean);
      serverPref.setText(clean);
      serverPref.setSummary(clean.isEmpty() ? getString(R.string.streamed_map_server_default) : clean);
      return false; // The cleaned address was set above.
    });
  }

  // Atlas: the switch for looking an address up online, and the address of a server of one's own.
  private void initOnlineAddressPrefsCallbacks()
  {
    final TwoStatePreference onPref = getPreference(getString(R.string.pref_online_address));
    onPref.setChecked(com.wanderwildwood.chizu.OnlineAddress.isOn(requireContext()));
    final EditTextPreference serverPref = getPreference(getString(R.string.pref_online_address_server));
    final TwoStatePreference nearPref = getPreference(getString(R.string.pref_online_address_near));
    nearPref.setChecked(com.wanderwildwood.chizu.OnlineAddress.isNear(requireContext()));
    nearPref.setOnPreferenceChangeListener((preference, newValue) -> {
      com.wanderwildwood.chizu.OnlineAddress.setNear(requireContext(), (Boolean) newValue);
      return true;
    });
    final TwoStatePreference exactPref = getPreference(getString(R.string.pref_online_address_exact));
    exactPref.setChecked(com.wanderwildwood.chizu.OnlineAddress.isExact(requireContext()));
    exactPref.setOnPreferenceChangeListener((preference, newValue) -> {
      com.wanderwildwood.chizu.OnlineAddress.setExact(requireContext(), (Boolean) newValue);
      return true;
    });
    final TwoStatePreference typingPref = getPreference(getString(R.string.pref_online_address_typing));
    typingPref.setChecked(com.wanderwildwood.chizu.OnlineAddress.isTyping(requireContext()));
    typingPref.setOnPreferenceChangeListener((preference, newValue) -> {
      com.wanderwildwood.chizu.OnlineAddress.setTyping(requireContext(), (Boolean) newValue);
      return true;
    });
    final EditTextPreference herePref = getPreference(getString(R.string.pref_online_address_here));
    final String hereKey = com.wanderwildwood.chizu.OnlineAddress.hereKey(requireContext());
    herePref.setText(hereKey);
    // As for a password, so that the keyboard neither corrects the key nor learns it.
    herePref.setOnBindEditTextListener(field -> {
      field.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                         | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                         | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
      field.selectAll(); // A key pasted in takes the place of the old one.
    });
    herePref.setSummary(hereKey.isEmpty() ? R.string.online_address_here_off : R.string.online_address_here_on);
    herePref.setOnPreferenceChangeListener((preference, newValue) -> {
      com.wanderwildwood.chizu.OnlineAddress.setHereKey(requireContext(), (String) newValue);
      final String clean = com.wanderwildwood.chizu.OnlineAddress.hereKey(requireContext());
      herePref.setText(clean);
      herePref.setSummary(clean.isEmpty() ? R.string.online_address_here_off : R.string.online_address_here_on);
      typingPref.setChecked(com.wanderwildwood.chizu.OnlineAddress.isTyping(requireContext()));
      return false; // The cleaned key was set above.
    });
    // The rows below it show only while the switch is on.
    herePref.setVisible(onPref.isChecked());
    nearPref.setVisible(onPref.isChecked());
    exactPref.setVisible(onPref.isChecked());
    typingPref.setVisible(onPref.isChecked());
    serverPref.setVisible(onPref.isChecked());
    onPref.setOnPreferenceChangeListener((preference, newValue) -> {
      com.wanderwildwood.chizu.OnlineAddress.setOn(requireContext(), (Boolean) newValue);
      nearPref.setVisible((Boolean) newValue);
      exactPref.setVisible((Boolean) newValue);
      herePref.setVisible((Boolean) newValue);
      typingPref.setVisible((Boolean) newValue);
      serverPref.setVisible((Boolean) newValue);
      return true;
    });

    final String server = com.wanderwildwood.chizu.OnlineAddress.server(requireContext());
    serverPref.setText(server);
    serverPref.setSummary(server.isEmpty() ? getString(R.string.online_address_server_default) : server);
    serverPref.setOnPreferenceChangeListener((preference, newValue) -> {
      final String clean = OnlineRoutes.cleanServer((String) newValue);
      com.wanderwildwood.chizu.OnlineAddress.setServer(requireContext(), clean);
      serverPref.setText(clean);
      serverPref.setSummary(clean.isEmpty() ? getString(R.string.online_address_server_default) : clean);
      return false; // The cleaned address was set above.
    });
  }

  // Atlas: whether a Google Maps link pressed in another app opens here. Read again on coming back from Android's page.
  private void updateTappedLinksPref()
  {
    final Preference pref = getPreference(getString(R.string.pref_tapped_links));
    pref.setVisible(com.wanderwildwood.chizu.TappedLinks.hasPage());
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S)
      return;
    pref.setSummary(com.wanderwildwood.chizu.TappedLinks.isOn(requireContext()) ? R.string.tapped_links_on
                                                                                 : R.string.tapped_links_off);
    pref.setOnPreferenceClickListener(p -> {
      com.wanderwildwood.chizu.TappedLinks.openPage(requireContext());
      return true;
    });
  }

  // Atlas: the switch for looking up short Google Maps links.
  private void initGoogleLinksPrefsCallbacks()
  {
    final TwoStatePreference onPref = getPreference(getString(R.string.pref_google_links));
    onPref.setChecked(com.wanderwildwood.chizu.SharedPlace.isOn(requireContext()));
    onPref.setOnPreferenceChangeListener((preference, newValue) -> {
      com.wanderwildwood.chizu.SharedPlace.setOn(requireContext(), (Boolean) newValue);
      return true;
    });
  }

  // Atlas: the switch for bus and train connections from a timetable server, and the address of a server of one's own.
  private void initOnlineTransitPrefsCallbacks()
  {
    final TwoStatePreference onPref = getPreference(getString(R.string.pref_online_transit));
    onPref.setChecked(com.wanderwildwood.chizu.OnlineTransit.isOn(requireContext()));
    final EditTextPreference serverPref = getPreference(getString(R.string.pref_online_transit_server));
    // The server row shows only while the switch is on.
    serverPref.setVisible(onPref.isChecked());
    onPref.setOnPreferenceChangeListener((preference, newValue) -> {
      com.wanderwildwood.chizu.OnlineTransit.setOn(requireContext(), (Boolean) newValue);
      serverPref.setVisible((Boolean) newValue);
      return true;
    });

    final String server = com.wanderwildwood.chizu.OnlineTransit.server(requireContext());
    serverPref.setText(server);
    serverPref.setSummary(server.isEmpty() ? getString(R.string.online_transit_server_default) : server);
    serverPref.setOnPreferenceChangeListener((preference, newValue) -> {
      final String clean = OnlineRoutes.cleanServer((String) newValue);
      com.wanderwildwood.chizu.OnlineTransit.setServer(requireContext(), clean);
      serverPref.setText(clean);
      serverPref.setSummary(clean.isEmpty() ? getString(R.string.online_transit_server_default) : clean);
      return false; // The cleaned address was set above.
    });
  }

  // Atlas: the switch for routes from a route server, and the address of a server of one's own.
  private void initOnlineRoutesPrefsCallbacks()
  {
    final TwoStatePreference onPref = getPreference(getString(R.string.pref_online_routes));
    onPref.setChecked(OnlineRoutes.isOn(requireContext()));
    final EditTextPreference serverPref = getPreference(getString(R.string.pref_online_route_server));
    // The server row shows only while the switch is on.
    serverPref.setVisible(onPref.isChecked());
    onPref.setOnPreferenceChangeListener((preference, newValue) -> {
      OnlineRoutes.setOn(requireContext(), (Boolean) newValue);
      serverPref.setVisible((Boolean) newValue);
      return true;
    });

    final String server = OnlineRoutes.server(requireContext());
    serverPref.setText(server);
    serverPref.setSummary(server.isEmpty() ? getString(R.string.online_routes_server_default) : server);
    serverPref.setOnPreferenceChangeListener((preference, newValue) -> {
      final String clean = OnlineRoutes.cleanServer((String) newValue);
      OnlineRoutes.setServer(requireContext(), clean);
      serverPref.setText(clean);
      serverPref.setSummary(clean.isEmpty() ? getString(R.string.online_routes_server_default) : clean);
      return false; // The cleaned address was set above.
    });
  }

  private void initPerspectivePrefsCallbacks()
  {
    final TwoStatePreference pref = getPreference(getString(R.string.pref_3d));
    final Framework.Params3dMode _3d = new Framework.Params3dMode();
    Framework.nativeGet3dMode(_3d);
    pref.setChecked(_3d.enabled);
    pref.setOnPreferenceChangeListener((preference, newValue) -> {
      Framework.Params3dMode current = new Framework.Params3dMode();
      Framework.nativeGet3dMode(current);
      Framework.nativeSet3dMode((Boolean) newValue, current.buildings);
      return true;
    });
  }

  private void initAutoZoomPrefsCallbacks()
  {
    final TwoStatePreference pref = getPreference(getString(R.string.pref_auto_zoom));
    boolean autozoomEnabled = Framework.nativeGetAutoZoomEnabled();
    pref.setChecked(autozoomEnabled);
    pref.setOnPreferenceChangeListener((preference, newValue) -> {
      Framework.nativeSetAutoZoomEnabled((boolean) newValue);
      return true;
    });
  }

  private void initAndroidAutoSupportPrefsCallback()
  {
    Preference aASupportPref = getPreference(getString(R.string.pref_android_auto_support));
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
    {
      boolean androidAutoState = Utils.isAndroidAutoSupported(requireContext());
      aASupportPref.setSummary(androidAutoState ? R.string.pref_aa_support_summary_yes : R.string.pref_aa_support_summary_no);
    }
    else
    {
      aASupportPref.setVisible(false);
    }
  }
}
