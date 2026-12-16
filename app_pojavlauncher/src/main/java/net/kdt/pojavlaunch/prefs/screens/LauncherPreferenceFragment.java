package net.kdt.pojavlaunch.prefs.screens;


import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceScreen;

import net.kdt.pojavlaunch.LauncherActivity;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.newclient.DeepSeekLoginActivity;
import net.kdt.pojavlaunch.newclient.NewClientApi;
import net.kdt.pojavlaunch.newclient.NewClientStore;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;

/**
 * Preference for the main screen, any sub-screen should inherit this class for consistent behavior,
 * overriding only onCreatePreferences
 */
public class LauncherPreferenceFragment extends PreferenceFragmentCompat implements SharedPreferences.OnSharedPreferenceChangeListener {

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        view.setBackgroundColor(getResources().getColor(R.color.background_app));
        super.onViewCreated(view, savedInstanceState);
    }

    @Override
    public void onCreatePreferences(Bundle b, String str) {
        addPreferencesFromResource(R.xml.pref_main);
        setupNotificationRequestPreference();
        setupDeepSeekPreferences();
        setupDeveloperPreferences();
    }

    /** Скрытый раздел появляется только после 5-секундного удержания шестерёнки. */
    private void setupDeveloperPreferences() {
        if (!NewClientStore.isDeveloperMode(requireContext())) return;
        PreferenceScreen screen = getPreferenceScreen();
        if (screen == null) return;

        PreferenceCategory category = new PreferenceCategory(requireContext());
        category.setTitle(R.string.nc_dev_category);
        screen.addPreference(category);

        Preference entry = new Preference(requireContext());
        entry.setKey("nc_dev_params_entry");
        entry.setTitle(R.string.nc_dev_params_title);
        entry.setSummary(R.string.nc_dev_params_summary);
        entry.setOnPreferenceClickListener(preference -> {
            Tools.swapFragment(requireActivity(), DeveloperSettingsFragment.class,
                    DeveloperSettingsFragment.TAG, null);
            return true;
        });
        category.addPreference(entry);
    }

    /** «Переключить» и «Удалить подключение» для аккаунта DeepSeek. */
    private void setupDeepSeekPreferences() {
        Preference switchPref = findPreference("nc_deepseek_switch");
        if (switchPref != null) {
            switchPref.setOnPreferenceClickListener(preference -> {
                try {
                    startActivity(new Intent(requireContext(), DeepSeekLoginActivity.class));
                } catch (Throwable t) {
                    Toast.makeText(getContext(), R.string.nc_deepseek_overlay_needed,
                            Toast.LENGTH_LONG).show();
                }
                return true;
            });
        }

        Preference unlinkPref = findPreference("nc_deepseek_unlink");
        if (unlinkPref != null) {
            unlinkPref.setOnPreferenceClickListener(preference -> {
                confirmDeepSeekUnlink();
                return true;
            });
        }
    }

    private void confirmDeepSeekUnlink() {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.nc_deepseek_unlink_confirm_title)
                .setMessage(R.string.nc_deepseek_unlink_confirm_msg)
                .setPositiveButton(R.string.nc_deepseek_delete_all, (d, w) -> {
                    final Context ctx = requireContext().getApplicationContext();
                    final String webToken = NewClientStore.token(ctx);
                    NewClientStore.clearDeepSeek(ctx);
                    Toast.makeText(getContext(), R.string.nc_deepseek_unlinked_toast,
                            Toast.LENGTH_SHORT).show();
                    if (webToken != null && !webToken.isEmpty()) {
                        new Thread(() -> {
                            try {
                                NewClientApi.deepseekClear(webToken);
                            } catch (Throwable ignored) {
                            }
                        }, "nc-deepseek-clear").start();
                    }
                })
                .setNegativeButton(R.string.nc_cancel, null)
                .show();
    }

    private void setupNotificationRequestPreference() {
        Preference mRequestNotificationPermissionPreference = requirePreference("notification_permission_request");
        Activity activity = getActivity();
        if(activity instanceof LauncherActivity) {
            LauncherActivity launcherActivity = (LauncherActivity)activity;
            mRequestNotificationPermissionPreference.setVisible(!launcherActivity.checkForNotificationPermission());
            mRequestNotificationPermissionPreference.setOnPreferenceClickListener(preference -> {
                launcherActivity.askForNotificationPermission(()->mRequestNotificationPermissionPreference.setVisible(false));
                return true;
            });
        }else{
            mRequestNotificationPermissionPreference.setVisible(false);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        SharedPreferences sharedPreferences = getPreferenceManager().getSharedPreferences();
        if(sharedPreferences != null) sharedPreferences.registerOnSharedPreferenceChangeListener(this);
    }

    @Override
    public void onPause() {
        SharedPreferences sharedPreferences = getPreferenceManager().getSharedPreferences();
        if(sharedPreferences != null) sharedPreferences.unregisterOnSharedPreferenceChangeListener(this);
        super.onPause();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences p, String s) {
        LauncherPreferences.loadPreferences(getContext());
    }

    protected Preference requirePreference(CharSequence key) {
        Preference preference = findPreference(key);
        if(preference != null) return preference;
        throw new IllegalStateException("Preference "+key+" is null");
    }
    @SuppressWarnings("unchecked")
    protected <T extends Preference> T requirePreference(CharSequence key, Class<T> preferenceClass) {
        Preference preference = requirePreference(key);
        if(preferenceClass.isInstance(preference)) return (T)preference;
        throw new IllegalStateException("Preference "+key+" is not an instance of "+preferenceClass.getSimpleName());
    }
}
