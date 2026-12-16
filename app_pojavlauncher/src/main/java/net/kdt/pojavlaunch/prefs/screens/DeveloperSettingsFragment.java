package net.kdt.pojavlaunch.prefs.screens;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.kdt.pojavlaunch.NewClientSetup;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.fragments.ProfileEditorFragment;
import net.kdt.pojavlaunch.newclient.DeveloperConsoleActivity;
import net.kdt.pojavlaunch.newclient.NewClientStore;

/**
 * Скрытые параметры разработчика. Появляются в настройках только после
 * удержания шестерёнки в течение 5 секунд. Пока сборка Create не установлена,
 * здесь намеренно нет ничего, кроме второй консоли.
 */
public class DeveloperSettingsFragment extends LauncherPreferenceFragment {
    public static final String TAG = "DeveloperSettingsFragment";

    private ListPreference mProfilePreference;

    @Override
    public void onCreatePreferences(Bundle b, String str) {
        addPreferencesFromResource(R.xml.pref_developer);

        Preference console = findPreference("nc_dev_console");
        if (console != null) {
            console.setOnPreferenceClickListener(preference -> {
                startActivity(new Intent(requireContext(), DeveloperConsoleActivity.class));
                return true;
            });
        }

        if (NewClientStore.isCreatePackInstalled(requireContext())) {
            setupCreateProfilePreferences();
        }
    }

    private void setupCreateProfilePreferences() {
        PreferenceScreen screen = getPreferenceScreen();
        if (screen == null) return;
        Context ctx = requireContext();

        PreferenceCategory category = new PreferenceCategory(ctx);
        category.setTitle(R.string.nc_dev_profile_category);
        screen.addPreference(category);

        mProfilePreference = new ListPreference(ctx);
        mProfilePreference.setKey("nc_dev_profile_switch");
        mProfilePreference.setTitle(R.string.nc_dev_profile_title);
        CharSequence[] entries = new CharSequence[]{
                getString(R.string.nc_dev_profile_newclient),
                getString(R.string.nc_dev_profile_create)
        };
        CharSequence[] values = new CharSequence[]{
                NewClientSetup.PROFILE_KEY,
                createProfileKey(ctx)
        };
        mProfilePreference.setEntries(entries);
        mProfilePreference.setEntryValues(values);
        String current = NewClientSetup.currentProfileKey();
        if (current.isEmpty()) current = NewClientSetup.PROFILE_KEY;
        mProfilePreference.setValue(current);
        mProfilePreference.setSummary(labelForProfile(current));
        mProfilePreference.setOnPreferenceChangeListener((preference, newValue) -> {
            String key = String.valueOf(newValue);
            NewClientSetup.selectProfile(ctx, key);
            mProfilePreference.setValue(key);
            mProfilePreference.setSummary(labelForProfile(key));
            Toast.makeText(ctx, R.string.nc_dev_profile_selected, Toast.LENGTH_SHORT).show();
            return true;
        });
        category.addPreference(mProfilePreference);

        Preference editor = new Preference(ctx);
        editor.setKey("nc_dev_profile_editor");
        editor.setTitle(R.string.nc_dev_profile_editor_title);
        editor.setSummary(R.string.nc_dev_profile_editor_summary);
        editor.setOnPreferenceClickListener(preference -> {
            Tools.swapFragment(requireActivity(), ProfileEditorFragment.class,
                    ProfileEditorFragment.TAG, null);
            return true;
        });
        category.addPreference(editor);

        PreferenceCategory danger = new PreferenceCategory(ctx);
        danger.setTitle(R.string.nc_dev_danger_category);
        screen.addPreference(danger);

        Preference disable = new Preference(ctx);
        disable.setKey("nc_dev_disable");
        disable.setTitle(R.string.nc_dev_disable_title);
        disable.setSummary(R.string.nc_dev_disable_summary);
        disable.setOnPreferenceClickListener(preference -> {
            confirmDisableDeveloperMode();
            return true;
        });
        danger.addPreference(disable);
    }

    private String createProfileKey(Context ctx) {
        String key = NewClientStore.createProfileKey(ctx);
        return key.isEmpty() ? NewClientSetup.CREATE_PROFILE_KEY : key;
    }

    private String labelForProfile(String key) {
        if (NewClientSetup.PROFILE_KEY.equals(key)) {
            return getString(R.string.nc_dev_profile_newclient);
        }
        return getString(R.string.nc_dev_profile_create);
    }

    private void confirmDisableDeveloperMode() {
        Context ctx = requireContext();
        new AlertDialog.Builder(ctx)
                .setTitle(R.string.nc_dev_disable_confirm_title)
                .setMessage(R.string.nc_dev_disable_confirm_msg)
                .setPositiveButton(R.string.nc_dev_disable_confirm_ok, (dialog, which) -> {
                    NewClientStore.setDeveloperMode(ctx, false);
                    /* Если был выбран Create, возвращаем NewClient, иначе
                       следующий старт оставит скрытый профиль текущим. */
                    NewClientSetup.selectProfile(ctx, NewClientSetup.PROFILE_KEY);
                    Toast.makeText(ctx, R.string.nc_dev_disabled, Toast.LENGTH_LONG).show();
                    Tools.backToMainMenu(requireActivity());
                })
                .setNegativeButton(R.string.nc_cancel, null)
                .show();
    }
}
