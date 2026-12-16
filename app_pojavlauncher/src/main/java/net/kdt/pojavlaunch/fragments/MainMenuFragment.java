package net.kdt.pojavlaunch.fragments;

import static net.kdt.pojavlaunch.Tools.shareLog;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.extra.ExtraConstants;
import net.kdt.pojavlaunch.extra.ExtraCore;
import net.kdt.pojavlaunch.newclient.DeepSeekLoginActivity;
import net.kdt.pojavlaunch.newclient.LinkAccountActivity;
import net.kdt.pojavlaunch.newclient.NewClientAccountsActivity;
import net.kdt.pojavlaunch.newclient.NewClientApi;
import net.kdt.pojavlaunch.newclient.NewClientConfig;
import net.kdt.pojavlaunch.newclient.NewClientStore;
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;

import java.util.List;

/**
 * NewClient Launcher - main menu.
 *
 * <p>Own design: a NewClient account manager rendered directly on the main
 * screen (switch / add / delete, data from {@link NewClientStore}), a compact
 * "more" row and a bottom bar with Logout next to the big Play button.</p>
 *
 * <p>The Pojav card grid, news/Discord/wiki buttons and version spinner are
 * gone. The Minecraft account is selected in the activity top bar.</p>
 */
public class MainMenuFragment extends Fragment {
    public static final String TAG = "MainMenuFragment";

    private TextView mUserView;
    private TextView mStatusView;
    private ImageButton mRefreshButton;
    private LinearLayout mAccountsList;
    private TextView mEmptyView;
    private TextView mAddLabel;
    private Button mLogoutButton;

    private TextView mDeepSeekLabel;
    private ImageView mDeepSeekMark;
    private boolean mDeepSeekAwaitOverlay = false;

    private final ActivityResultLauncher<Intent> mDeepSeekLoginLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),
                    result -> renderDeepSeek());

    public MainMenuFragment() {
        super(R.layout.fragment_launcher);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        mUserView = view.findViewById(R.id.nc_home_user);
        mStatusView = view.findViewById(R.id.nc_home_status);
        mRefreshButton = view.findViewById(R.id.nc_home_refresh);
        mAccountsList = view.findViewById(R.id.nc_home_accounts_list);
        mEmptyView = view.findViewById(R.id.nc_home_empty);
        mAddLabel = view.findViewById(R.id.nc_home_add_label);
        mLogoutButton = view.findViewById(R.id.nc_logout_button);

        // ---- Add / link account ----
        View addAccount = view.findViewById(R.id.nc_home_add_account);
        if (addAccount != null) addAccount.setOnClickListener(v -> onAddAccount());
        if (mRefreshButton != null) mRefreshButton.setOnClickListener(v -> syncAccounts(true));

        // ---- Logout of the NewClient (Telegram) account ----
        if (mLogoutButton != null) mLogoutButton.setOnClickListener(v -> confirmLogout());

        // ---- Play ----
        View playButton = view.findViewById(R.id.play_button);
        if (playButton != null) playButton.setOnClickListener(v ->
                ExtraCore.setValue(ExtraConstants.LAUNCH_GAME, true));

        // ---- Secondary actions (kept, low key) ----
        View shareLogs = view.findViewById(R.id.share_logs_button);
        if (shareLogs != null) shareLogs.setOnClickListener(v -> shareLog(requireContext()));
        /* Запуск произвольного .jar удалён: в сборке доступен только клиент NewClient. */

        View profileButton = view.findViewById(R.id.nc_profile_button);
        if (profileButton != null) profileButton.setOnClickListener(v -> Tools.swapFragment(
                requireActivity(), ProfileEditorFragment.class, ProfileEditorFragment.TAG, null));

        // ---- DeepSeek account (WebView login, data for the client mod) ----
        mDeepSeekLabel = view.findViewById(R.id.nc_deepseek_label);
        mDeepSeekMark = view.findViewById(R.id.nc_deepseek_mark);
        View deepSeekRow = view.findViewById(R.id.nc_deepseek_row);
        if (deepSeekRow != null) {
            deepSeekRow.setOnClickListener(v -> onDeepSeekClick());
            deepSeekRow.setOnLongClickListener(v -> {
                confirmDeepSeekDelete();
                return true;
            });
        }

        renderAccountManager();
        renderDeepSeek();
    }

    @Override
    public void onResume() {
        super.onResume();
        renderAccountManager();
        renderDeepSeek();
        if (mDeepSeekAwaitOverlay) {
            mDeepSeekAwaitOverlay = false;
            if (Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(requireContext())) {
                launchDeepSeekLogin();
            }
        }
        if (NewClientStore.isLinked(requireContext())) syncAccounts(false);
    }

    /* ======================= DeepSeek account ======================= */

    /** Кнопка «Подключить DeepSeek»: при отсутствии разрешения на наложения
     *  сначала отправляем в настройки, иначе открываем WebView-логин. */
    private void onDeepSeekClick() {
        final Context ctx = requireContext();
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(ctx)) {
            mDeepSeekAwaitOverlay = true;
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + ctx.getPackageName())));
            } catch (Throwable t) {
                mDeepSeekAwaitOverlay = false;
                Toast.makeText(ctx, R.string.nc_deepseek_overlay_needed, Toast.LENGTH_LONG).show();
            }
            return;
        }
        launchDeepSeekLogin();
    }

    private void launchDeepSeekLogin() {
        try {
            mDeepSeekLoginLauncher.launch(new Intent(requireContext(), DeepSeekLoginActivity.class));
        } catch (Throwable t) {
            Toast.makeText(requireContext(),
                    getString(R.string.nc_deepseek_error, String.valueOf(t.getMessage())),
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Долгое нажатие — предложить удалить подключение DeepSeek. */
    private void confirmDeepSeekDelete() {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.nc_deepseek_unlink_confirm_title)
                .setMessage(R.string.nc_deepseek_unlink_confirm_msg)
                .setPositiveButton(R.string.nc_deepseek_delete_all, (d, w) -> deleteDeepSeek())
                .setNegativeButton(R.string.nc_cancel, null)
                .show();
    }

    private void deleteDeepSeek() {
        final Context ctx = requireContext();
        final String webToken = NewClientStore.token(ctx.getApplicationContext());
        NewClientStore.clearDeepSeek(ctx);
        renderDeepSeek();
        Toast.makeText(ctx, R.string.nc_deepseek_unlinked_toast, Toast.LENGTH_SHORT).show();
        if (webToken != null && !webToken.isEmpty()) {
            new Thread(() -> {
                try {
                    NewClientApi.deepseekClear(webToken);
                } catch (Throwable ignored) {
                }
            }, "nc-deepseek-clear").start();
        }
    }

    /** Обновить строку DeepSeek (подпись + галочка). */
    private void renderDeepSeek() {
        if (getView() == null || !isAdded()) return;
        boolean linked = NewClientStore.isDeepSeekLinked(requireContext());
        if (mDeepSeekLabel != null) {
            mDeepSeekLabel.setText(linked
                    ? R.string.nc_deepseek_connected : R.string.nc_deepseek_connect);
        }
        if (mDeepSeekMark != null) {
            mDeepSeekMark.setVisibility(linked ? View.VISIBLE : View.INVISIBLE);
        }
    }

    /* ======================= account manager ======================= */

    /** Полная перерисовка панели менеджера аккаунтов. */
    private void renderAccountManager() {
        if (getView() == null || !isAdded()) return;
        final Context ctx = requireContext();
        boolean linked = NewClientStore.isLinked(ctx);

        if (mUserView != null) {
            mUserView.setText(linked
                    ? getString(R.string.nc_brand) + ": " + NewClientStore.userTitle(ctx)
                    : getString(R.string.nc_home_not_linked));
        }
        if (mStatusView != null) {
            mStatusView.setText(linked ? R.string.nc_home_status_linked : R.string.nc_home_add_hint);
        }
        if (mRefreshButton != null) {
            mRefreshButton.setVisibility(linked ? View.VISIBLE : View.GONE);
        }
        if (mAddLabel != null) {
            mAddLabel.setText(linked ? R.string.nc_home_add_account : R.string.nc_connect_account);
        }

        if (mAccountsList == null) return;
        mAccountsList.removeAllViews();

        if (!linked) {
            if (mEmptyView != null) mEmptyView.setVisibility(View.GONE);
            return;
        }

        List<NewClientStore.Account> list = NewClientStore.visibleAccounts(ctx);
        if (list.isEmpty()) {
            if (mEmptyView != null) mEmptyView.setVisibility(View.VISIBLE);
            return;
        }
        if (mEmptyView != null) mEmptyView.setVisibility(View.GONE);

        String active = NewClientStore.activeAccount(ctx);
        if (active == null || active.isEmpty()) {
            active = list.get(0).name;
            NewClientStore.setActiveAccount(ctx, active);
        }

        LayoutInflater inf = LayoutInflater.from(ctx);
        for (final NewClientStore.Account a : list) {
            View row = inf.inflate(R.layout.item_nc_home_account, mAccountsList, false);
            TextView name = row.findViewById(R.id.nc_home_item_name);
            TextView meta = row.findViewById(R.id.nc_home_item_meta);
            TextView state = row.findViewById(R.id.nc_home_item_state);
            ImageView mark = row.findViewById(R.id.nc_home_item_mark);
            ImageButton delete = row.findViewById(R.id.nc_home_item_delete);

            name.setText(a.name);
            String server = a.server == null || a.server.isEmpty()
                    ? getString(R.string.nc_server_none) : a.server;
            String pw = a.hasPassword() ? getString(R.string.nc_password_set) : getString(R.string.nc_password_unset);
            meta.setText(server + "  ·  " + pw);
            state.setText(a.running ? getString(R.string.nc_state_script)
                    : (a.online ? getString(R.string.nc_state_online) : getString(R.string.nc_state_offline)));
            state.setTextColor(a.online ? 0xFF3EE08A : 0xFF63748F);

            final boolean selected = a.name.equals(active);
            row.setSelected(selected);
            if (mark != null) mark.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);

            row.setOnClickListener(v -> {
                NewClientStore.setActiveAccount(ctx, a.name);
                renderAccountManager();
            });
            row.setOnLongClickListener(v -> {
                openAccountsScreen();
                return true;
            });
            if (delete != null) delete.setOnClickListener(v -> confirmDelete(a));
            mAccountsList.addView(row);
        }
    }

    private void confirmDelete(final NewClientStore.Account account) {
        new AlertDialog.Builder(requireContext())
                .setTitle(getString(R.string.nc_delete_account_title, account.name))
                .setMessage(R.string.nc_delete_account_msg)
                .setPositiveButton(R.string.nc_delete, (d, w) -> {
                    NewClientStore.hideAccount(requireContext(), account.name);
                    Toast.makeText(requireContext(), R.string.nc_account_deleted, Toast.LENGTH_SHORT).show();
                    renderAccountManager();
                })
                .setNegativeButton(R.string.nc_cancel, null)
                .show();
    }

    /** «Добавить аккаунт»: не подключён → линк; подключён → редактор в Telegram. */
    private void onAddAccount() {
        if (!NewClientStore.isLinked(requireContext())) {
            startActivity(new Intent(requireContext(), LinkAccountActivity.class));
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://t.me/" + NewClientConfig.BOT + "?startapp=accounts")));
        } catch (Throwable t) {
            openAccountsScreen();
        }
    }

    private void openAccountsScreen() {
        startActivity(new Intent(requireContext(), NewClientAccountsActivity.class));
    }

    /** Тихо (silent=false) или с индикатором (silent=true) тянем список аккаунтов. */
    private void syncAccounts(boolean showProgress) {
        final Context ctx = requireContext();
        if (!NewClientStore.isLinked(ctx)) return;
        final Context appCtx = ctx.getApplicationContext();
        final String token = NewClientStore.token(appCtx);
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        if (showProgress && mStatusView != null) {
            mStatusView.setText(R.string.nc_home_syncing);
        }
        new Thread(() -> {
            try {
                final List<NewClientStore.Account> list = NewClientApi.accounts(token);
                NewClientStore.saveAccounts(appCtx, list);
                main.post(() -> {
                    /* Фрагмент мог быть уже отсоединён (поворот/уход с экрана),
                       поэтому нельзя звать requireContext()/getString(). */
                    if (!isAdded()) return;
                    renderAccountManager();
                    if (mStatusView != null) {
                        mStatusView.setText(appCtx.getString(R.string.nc_home_synced,
                                android.text.format.DateFormat.format("HH:mm", System.currentTimeMillis())));
                    }
                });
            } catch (final Exception e) {
                main.post(() -> {
                    if (!isAdded()) return;
                    if (showProgress && mStatusView != null) {
                        mStatusView.setText(R.string.nc_home_sync_failed);
                    }
                });
            }
        }, "nc-launcher-home-accounts").start();
    }

    /** Выход из NewClient-аккаунта (отвязка Telegram-токена). */
    private void confirmLogout() {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.nc_logout_confirm_title)
                .setMessage(R.string.nc_logout_confirm_msg)
                .setPositiveButton(R.string.nc_logout, (d, w) -> {
                    NewClientStore.clear(requireContext());
                    Toast.makeText(requireContext(), R.string.nc_logout_done, Toast.LENGTH_SHORT).show();
                    renderAccountManager();
                })
                .setNegativeButton(R.string.nc_cancel, null)
                .show();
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
