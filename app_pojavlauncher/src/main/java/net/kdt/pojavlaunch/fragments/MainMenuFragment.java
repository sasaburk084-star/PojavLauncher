package net.kdt.pojavlaunch.fragments;

import static net.kdt.pojavlaunch.Tools.openPath;
import static net.kdt.pojavlaunch.Tools.shareLog;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import net.kdt.pojavlaunch.CustomControlsActivity;
import net.kdt.pojavlaunch.LauncherActivity;
import net.kdt.pojavlaunch.NewClientSetup;
import net.kdt.pojavlaunch.newclient.LinkAccountActivity;
import net.kdt.pojavlaunch.newclient.NewClientAccountsActivity;
import net.kdt.pojavlaunch.newclient.NewClientStore;
import net.kdt.pojavlaunch.PojavProfile;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.extra.ExtraConstants;
import net.kdt.pojavlaunch.extra.ExtraCore;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.prefs.screens.LauncherPreferenceFragment;
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;
import net.kdt.pojavlaunch.value.MinecraftAccount;
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import java.io.File;

/**
 * NewClient Launcher - main menu.
 *
 * Card-grid shell (branding + account chip + 6 feature cards + play button).
 * The Pojav news/wiki/Discord buttons and the version spinner are gone; the
 * fixed NewClient (Fabric 1.21.4) profile is edited through the header pencil.
 */
public class MainMenuFragment extends Fragment {
    public static final String TAG = "MainMenuFragment";

    /* One profile only: never let the user pick another version. */
    private MinecraftAccount mAccount;

    public MainMenuFragment() {
        super(R.layout.fragment_launcher);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        // Top-right pencil -> fixed NewClient profile editor.
        ImageButton mEditProfileButton = view.findViewById(R.id.edit_profile_button);
        // Account area.
        View mAccountChip = view.findViewById(R.id.account_chip);
        View mAccountButton = view.findViewById(R.id.account_button);
        TextView mAccountName = view.findViewById(R.id.account_name);
        TextView mAccountStatus = view.findViewById(R.id.account_status);
        // Feature cards.
        View mControlsButton = view.findViewById(R.id.controls_button);
        View mSettingsButton = view.findViewById(R.id.settings_card_button);
        View mUpdatesButton = view.findViewById(R.id.updates_button);
        View mTelegramButton = view.findViewById(R.id.telegram_button);
        View mFilesButton = view.findViewById(R.id.files_button);
        // Secondary + play.
        View mShareLogsButton = view.findViewById(R.id.share_logs_button);
        View mInstallJarButton = view.findViewById(R.id.install_jar_button);
        View mPlayButton = view.findViewById(R.id.play_button);

        this.mAccountNameView = mAccountName;
        this.mAccountStatusView = mAccountStatus;

        // ---- Account: both the chip and the card open the login flow ----
        View.OnClickListener accountListener =
                v -> ExtraCore.setValue(ExtraConstants.SELECT_AUTH_METHOD, true);
        /* Верхний чип — аккаунт Minecraft (Microsoft/оффлайн). */
        mAccountChip.setOnClickListener(accountListener);
        /* Карточка «Аккаунт» — аккаунт NewClient (Telegram). */
        mAccountButton.setOnClickListener(v -> {
            Class<?> target = NewClientStore.isLinked(requireContext())
                    ? NewClientAccountsActivity.class : LinkAccountActivity.class;
            startActivity(new Intent(requireContext(), target));
        });

        // ---- Controls ----
        mControlsButton.setOnClickListener(v -> startActivity(
                new Intent(requireContext(), CustomControlsActivity.class)));
        mControlsButton.setOnLongClickListener(v -> {
            Tools.swapFragment(requireActivity(), GamepadMapperFragment.class,
                    GamepadMapperFragment.TAG, null);
            return true;
        });

        // ---- Settings ----
        mSettingsButton.setOnClickListener(v -> Tools.swapFragment(requireActivity(),
                LauncherPreferenceFragment.class, LauncherActivity.SETTING_FRAGMENT_TAG, null));

        // ---- Updates / Telegram ----
        mUpdatesButton.setOnClickListener(v ->
                Tools.openURL(requireActivity(), NewClientSetup.LAUNCHER_URL));
        mTelegramButton.setOnClickListener(v ->
                Tools.openURL(requireActivity(), NewClientSetup.TELEGRAM_URL));

        // ---- Files ----
        mFilesButton.setOnClickListener(v -> {
            Tools.switchDemo(Tools.isDemoProfile(v.getContext())); // avoid switching accounts being able to access
            if (Tools.isDemoProfile(v.getContext())) {
                Toast.makeText(v.getContext(), R.string.toast_not_available_demo, Toast.LENGTH_LONG).show();
                return;
            }
            openPath(v.getContext(), getCurrentProfileDirectory(), false);
        });

        // ---- Secondary actions ----
        mShareLogsButton.setOnClickListener(v -> shareLog(requireContext()));
        mInstallJarButton.setOnClickListener(v -> runInstallerWithConfirmation(false));
        mInstallJarButton.setOnLongClickListener(v -> {
            runInstallerWithConfirmation(true);
            return true;
        });

        // ---- Profile editor / play ----
        mEditProfileButton.setOnClickListener(v -> Tools.swapFragment(requireActivity(),
                ProfileEditorFragment.class, ProfileEditorFragment.TAG, null));
        mPlayButton.setOnClickListener(v ->
                ExtraCore.setValue(ExtraConstants.LAUNCH_GAME, true));

        refreshAccount();
        refreshNcAccount();
    }

    private TextView mAccountNameView;
    private TextView mAccountStatusView;

    /** Reflect the currently selected Minecraft account in the user chip. */
    private void refreshAccount() {
        if (mAccountNameView == null || mAccountStatusView == null || !isAdded()) return;
        mAccount = PojavProfile.getCurrentProfileContent(requireContext(), null);
        if (mAccount != null && mAccount.username != null) {
            mAccountNameView.setText(mAccount.username);
            mAccountStatusView.setText(R.string.nc_account_tap);
        } else {
            mAccountNameView.setText(R.string.nc_account_none);
            mAccountStatusView.setText(R.string.main_add_account);
        }
    }

    private File getCurrentProfileDirectory() {
        String currentProfile = LauncherPreferences.DEFAULT_PREF.getString(
                LauncherPreferences.PREF_KEY_CURRENT_PROFILE, null);
        if (!Tools.isValidString(currentProfile)) return new File(Tools.DIR_GAME_NEW);
        LauncherProfiles.load();
        MinecraftProfile profileObject = LauncherProfiles.mainProfileJson.profiles.get(currentProfile);
        if (profileObject == null) return new File(Tools.DIR_GAME_NEW);
        return Tools.getGameDirPath(profileObject);
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshAccount();
        refreshNcAccount();
    }

    /** Карточка NewClient-аккаунта: подключён/нет. */
    private void refreshNcAccount() {
        if (getView() == null || !isAdded()) return;
        TextView title = getView().findViewById(R.id.nc_account_card_title);
        TextView sub = getView().findViewById(R.id.nc_account_card_sub);
        if (title == null) return;
        if (NewClientStore.isLinked(requireContext())) {
            String u = NewClientStore.userTitle(requireContext());
            title.setText(R.string.nc_account_button_linked);
            if (sub != null) sub.setText(u == null || u.isEmpty()
                    ? getString(R.string.nc_menu_account_sub) : u);
        } else {
            title.setText(R.string.nc_account_button);
            if (sub != null) sub.setText(R.string.nc_menu_account_sub);
        }
    }

    private void runInstallerWithConfirmation(boolean isCustomArgs) {
        // avoid using custom installers to install a version
        if (Tools.isLocalProfile(requireContext()) || Tools.isDemoProfile(requireContext())) {
            Toast.makeText(requireContext(), R.string.toast_not_available_demo, Toast.LENGTH_LONG).show();
            return;
        }

        if (ProgressKeeper.getTaskCount() == 0)
            Tools.installMod(requireActivity(), isCustomArgs);
        else
            Toast.makeText(requireContext(), R.string.tasks_ongoing, Toast.LENGTH_LONG).show();
    }
}
