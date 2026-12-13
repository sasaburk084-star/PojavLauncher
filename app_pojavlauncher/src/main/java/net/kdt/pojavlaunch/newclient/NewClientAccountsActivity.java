package net.kdt.pojavlaunch.newclient;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import net.kdt.pojavlaunch.R;

import java.util.List;

/**
 * Экран аккаунтов NewClient.
 *
 * <ul>
 *   <li>Не подключён — кнопка «Подключить аккаунт» открывает {@link LinkAccountActivity}.</li>
 *   <li>Подключён — список ников и серверов, статус онлайн, кнопка «Пароль»
 *       (нативный редактор через {@code /api/accounts/set}) и кнопка полного
 *       редактора в мини-приложении Telegram.</li>
 *   <li>Кнопка «Отвязать» удаляет только Telegram-токен NewClient.
 *       Minecraft-аккаунт не затрагивается.</li>
 * </ul>
 */
public class NewClientAccountsActivity extends Activity {

    private TextView statusView;
    private TextView userView;
    private LinearLayout listView;
    private Button linkButton;
    private Button refreshButton;
    private Button telegramButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_nc_accounts);

        statusView = findViewById(R.id.nc_accounts_status);
        userView = findViewById(R.id.nc_accounts_user);
        listView = findViewById(R.id.nc_accounts_list);
        linkButton = findViewById(R.id.nc_accounts_link);
        refreshButton = findViewById(R.id.nc_accounts_refresh);
        telegramButton = findViewById(R.id.nc_accounts_telegram);

        linkButton.setOnClickListener(v -> {
            if (NewClientStore.isLinked(this)) confirmUnlink();
            else startActivity(new Intent(this, LinkAccountActivity.class));
        });
        refreshButton.setOnClickListener(v -> refresh());
        telegramButton.setOnClickListener(v -> openMiniApp());

        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    /** Отрисовка «подключён / не подключён» + кэш списка. */
    private void render() {
        boolean linked = NewClientStore.isLinked(this);
        if (!linked) {
            userView.setText("Telegram-аккаунт не подключён");
            statusView.setText("Подключите аккаунт, чтобы увидеть ники, серверы и управлять паролями.");
            linkButton.setText(R.string.nc_connect_account);
            refreshButton.setEnabled(false);
            telegramButton.setEnabled(false);
            listView.removeAllViews();
            return;
        }
        userView.setText("Telegram: " + NewClientStore.userTitle(this));
        statusView.setText("Ниже — аккаунты, привязанные к этому Telegram-аккаунту.");
        linkButton.setText(R.string.nc_unlink);
        refreshButton.setEnabled(true);
        telegramButton.setEnabled(true);
        List<NewClientStore.Account> cache = NewClientStore.visibleAccounts(this);
        renderList(cache);
        /* Тихо обновляем с сервера. */
        refresh();
    }

    private void refresh() {
        if (!NewClientStore.isLinked(this)) return;
        final String token = NewClientStore.token(this);
        statusView.setText("Обновляю список…");
        new Thread(() -> {
            try {
                final List<NewClientStore.Account> list = NewClientApi.accounts(token);
                NewClientStore.saveAccounts(this, list);
                runOnUiThread(() -> {
                    renderList(NewClientStore.visibleAccounts(this));
                    statusView.setText("Аккаунтов: " + list.size()
                            + "  ·  обновлено " + android.text.format.DateFormat
                            .format("HH:mm", System.currentTimeMillis()));
                });
            } catch (final Exception e) {
                runOnUiThread(() -> statusView.setText("Не удалось обновить: " + e.getMessage()));
            }
        }, "nc-launcher-accounts").start();
    }

    private void renderList(List<NewClientStore.Account> list) {
        listView.removeAllViews();
        LayoutInflater inf = LayoutInflater.from(this);
        if (list == null || list.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Пока нет аккаунтов. Запустите клиент NewClient на нужном нике — он появится здесь.");
            empty.setPadding(0, 24, 0, 24);
            listView.addView(empty);
            return;
        }
        for (NewClientStore.Account a : list) {
            View row = inf.inflate(R.layout.item_nc_account, listView, false);
            TextView name = row.findViewById(R.id.nc_item_name);
            TextView meta = row.findViewById(R.id.nc_item_meta);
            TextView state = row.findViewById(R.id.nc_item_state);
            Button edit = row.findViewById(R.id.nc_item_edit);

            name.setText(a.name);
            String server = a.server == null || a.server.isEmpty() ? "сервер не выбран" : a.server;
            String pw = a.hasPassword() ? "пароль задан" : "пароль не задан";
            meta.setText(server + "  ·  " + pw);
            state.setText(a.running ? "скрипт" : (a.online ? "онлайн" : "оффлайн"));
            state.setTextColor(a.online ? 0xFF5EEAD4 : 0xFF93A6A3);
            edit.setOnClickListener(v -> showEditor(a));
            listView.addView(row);
        }
    }

    /** Нативный редактор пароля/сервера (без Telegram initData, по web-токену). */
    private void showEditor(final NewClientStore.Account account) {
        View root = LayoutInflater.from(this).inflate(R.layout.dialog_nc_account_edit, null);
        final EditText password = root.findViewById(R.id.nc_edit_password);
        final EditText server = root.findViewById(R.id.nc_edit_server);
        TextView title = root.findViewById(R.id.nc_edit_name);
        title.setText(account.name);
        server.setText(account.server == null ? "" : account.server);
        password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);

        new AlertDialog.Builder(this)
                .setTitle("Пароль аккаунта «" + account.name + "»")
                .setView(root)
                .setPositiveButton("Сохранить", (d, w) -> {
                    String pw = password.getText().toString();
                    String sv = server.getText().toString();
                    saveAccount(account.name, pw, sv);
                })
                .setNeutralButton("Редактор в Telegram", (d, w) -> openMiniApp())
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void saveAccount(final String name, final String password, final String server) {
        final String token = NewClientStore.token(this);
        Toast.makeText(this, "Сохраняю…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                NewClientApi.accountSet(token, name, password, server);
                final List<NewClientStore.Account> list = NewClientApi.accounts(token);
                NewClientStore.saveAccounts(this, list);
                runOnUiThread(() -> {
                    renderList(NewClientStore.visibleAccounts(this));
                    Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show();
                });
            } catch (final Exception e) {
                runOnUiThread(() -> Toast.makeText(this,
                        "Ошибка: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }, "nc-launcher-account-set").start();
    }

    /** Полный редактор — мини-приложение Telegram (открывается ботом). */
    private void openMiniApp() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://t.me/" + NewClientConfig.BOT + "?startapp=accounts")));
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(NewClientConfig.MINIAPP_URL)));
            } catch (Throwable t2) {
                Toast.makeText(this, "Не удалось открыть редактор", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void confirmUnlink() {
        new AlertDialog.Builder(this)
                .setTitle("Отвязать Telegram-аккаунт?")
                .setMessage("Лаунчер перестанет синхронизировать ники и скрипты. "
                        + "Minecraft-аккаунт (Microsoft/оффлайн) останется на месте.")
                .setPositiveButton("Отвязать", (d, w) -> {
                    NewClientStore.clear(this);
                    render();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }
}
