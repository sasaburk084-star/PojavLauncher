package net.kdt.pojavlaunch.newclient;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import net.kdt.pojavlaunch.R;

/**
 * Экран «Подключить аккаунт» NewClient.
 *
 * <p>Логика:</p>
 * <ol>
 *   <li>запросить {@code /api/device/start} → получить CODE + poll;</li>
 *   <li>показать код и сразу открыть Telegram-бота ({@code t.me/<BOT>?start=login_CODE});</li>
 *   <li>опрос сервера идёт в {@link LinkPollService} (foreground), поэтому вход
 *       доигрывается даже если Activity уничтожена;</li>
 *   <li>после подтверждения токен сохраняется, статус меняется на «подключено».</li>
 * </ol>
 *
 * <p>Это отдельный Telegram-аккаунт NewClient — он НЕ связан с Minecraft-аккаунтом
 * (Microsoft/оффлайн), который выбирается в {@code mcAccountSpinner}.</p>
 */
public class LinkAccountActivity extends Activity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private volatile boolean alive = true;
    private volatile boolean polling = false;
    private boolean opened = false;

    private String code = "";
    private String poll = "";
    private String bot = "";

    private TextView codeView;
    private TextView statusView;
    private Button openBtn;
    private Button cancelBtn;

    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            if (!alive || poll.isEmpty()) return;
            pollOnce();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_nc_link);
        bindViews();
        initFlow();
    }

    private void bindViews() {
        codeView = findViewById(R.id.nc_link_code);
        statusView = findViewById(R.id.nc_link_status);
        openBtn = findViewById(R.id.nc_link_open);
        cancelBtn = findViewById(R.id.nc_link_cancel);
        openBtn.setOnClickListener(v -> openTelegram());
        cancelBtn.setOnClickListener(v -> cancelLogin());
    }

    /* ------------------------- запуск/продолжение ------------------------- */

    private void initFlow() {
        if (NewClientStore.isLinked(this)) {
            showLinked();
            return;
        }
        NewClientStore.Pending p = NewClientStore.pendingLogin(this);
        if (p.valid()) {
            resume(p);
        } else {
            NewClientStore.clearPendingLogin(this);
            startFlow();
        }
    }

    private void resume(NewClientStore.Pending p) {
        code = p.code;
        poll = p.poll;
        bot = p.bot;
        codeView.setText(pretty(code));
        setStatus("Ожидаю подтверждения в Telegram…", 0xFFFFB86B);
        openBtn.setEnabled(true);
        openBtn.setText("Открыть Telegram");
        startLoginService();
        startPolling();
    }

    private void startFlow() {
        handler.removeCallbacks(pollTask);
        polling = false;
        NewClientStore.clearPendingLogin(this);
        stopService(new Intent(this, LinkPollService.class));

        codeView.setText("---- ----");
        setStatus("Получаю код…", 0xFF93A6A3);
        openBtn.setEnabled(false);
        openBtn.setText("Открыть Telegram");

        new Thread(() -> {
            try {
                JSONObject r = NewClientApi.deviceStart();
                final String c = r.optString("code", "");
                final String p = r.optString("poll", "");
                final String b = r.optString("bot", "");
                final int ttl = r.optInt("expires_in", 600);
                if (!alive) return;
                runOnUiThread(() -> {
                    code = c;
                    poll = p;
                    bot = b;
                    NewClientStore.setPendingLogin(LinkAccountActivity.this, c, p, b,
                            System.currentTimeMillis() + Math.max(60, ttl) * 1000L);
                    codeView.setText(pretty(c));
                    setStatus("Ожидаю подтверждения в Telegram…", 0xFFFFB86B);
                    openBtn.setEnabled(true);
                    openBtn.setText("Открыть Telegram");
                    startLoginService();
                    startPolling();
                    /* Требование: сразу открыть бота с кодом. */
                    openTelegram();
                });
            } catch (final Exception e) {
                if (!alive) return;
                runOnUiThread(() -> {
                    setStatus("Ошибка: " + e.getMessage(), 0xFFF87171);
                    openBtn.setEnabled(true);
                    openBtn.setText("Повторить");
                    bot = "";
                    poll = "";
                });
            }
        }, "nc-launcher-device-start").start();
    }

    private void startLoginService() {
        try {
            Intent i = new Intent(this, LinkPollService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
        } catch (Throwable ignored) {
        }
    }

    /* ------------------------------ опрос ------------------------------ */

    /** Локальный опрос — только для немедленного обновления UI. Сервис делает то же самое. */
    private void startPolling() {
        if (poll.isEmpty()) return;
        handler.removeCallbacks(pollTask);
        handler.postDelayed(pollTask, 1200);
    }

    private void pollOnce() {
        if (polling || opened) return;
        polling = true;
        final String p = poll;
        new Thread(() -> {
            JSONObject r = null;
            Exception err = null;
            try {
                r = NewClientApi.devicePoll(p);
            } catch (Exception e) {
                err = e;
            }
            final JSONObject fr = r;
            final Exception fe = err;
            if (!alive) return;
            runOnUiThread(() -> {
                polling = false;
                if (fr != null) {
                    String st = fr.optString("status", "");
                    if ("ok".equals(st)) {
                        onAccount(fr);
                        return;
                    }
                    if ("expired".equals(st)) {
                        onExpired();
                        return;
                    }
                    handler.postDelayed(pollTask, 2000);
                    return;
                }
                if (fe instanceof NewClientApi.ApiException) {
                    String c = ((NewClientApi.ApiException) fe).code;
                    if ("not_found".equals(c) || "expired".equals(c)) {
                        onExpired();
                        return;
                    }
                }
                setStatus("Нет связи, повторяю…", 0xFFFFB86B);
                handler.postDelayed(pollTask, 3000);
            });
        }, "nc-launcher-device-poll").start();
    }

    private void onAccount(JSONObject r) {
        if (opened) return;
        try {
            JSONObject u = r.optJSONObject("user");
            long id = u == null ? 0L : u.optLong("id", 0L);
            String username = u == null ? "" : u.optString("username", "");
            String name = u == null ? "" : u.optString("name", "");
            boolean admin = u != null && u.optBoolean("admin", false);
            String token = r.optString("token", "");
            if (id == 0L || token.isEmpty()) {
                setStatus("Сервер вернул пустой ответ. Попробуйте ещё раз.", 0xFFF87171);
                return;
            }
            opened = true;
            handler.removeCallbacks(pollTask);
            NewClientStore.saveUser(this, id, username, name, admin, token);
            NewClientStore.clearPendingLogin(this);
            stopService(new Intent(this, LinkPollService.class));
            new Thread(() -> {
                try {
                    NewClientStore.saveAccounts(this, NewClientApi.accounts(token));
                } catch (Throwable ignored) {
                }
            }, "nc-launcher-accounts-warm").start();
            setResult(RESULT_OK);
            Toast.makeText(this, "Аккаунт " + NewClientStore.userTitle(this) + " подключён",
                    Toast.LENGTH_LONG).show();
            showLinked();
        } catch (Throwable t) {
            setStatus("Ошибка сохранения: " + t.getMessage(), 0xFFF87171);
        }
    }

    private void onExpired() {
        handler.removeCallbacks(pollTask);
        NewClientStore.clearPendingLogin(this);
        stopService(new Intent(this, LinkPollService.class));
        code = "";
        poll = "";
        bot = "";
        codeView.setText("---- ----");
        setStatus("Код истёк. Получите новый.", 0xFFF87171);
        openBtn.setText("Получить новый код");
        openBtn.setEnabled(true);
    }

    private void showLinked() {
        opened = true;
        codeView.setText(NewClientStore.userTitle(this));
        setStatus("Telegram-аккаунт подключён", 0xFF5EEAD4);
        openBtn.setEnabled(true);
        openBtn.setText("Мои аккаунты");
        try {
            openBtn.setOnClickListener(v -> {
                startActivity(new Intent(this, NewClientAccountsActivity.class));
                finish();
            });
        } catch (Throwable ignored) {
        }
        cancelBtn.setText("Закрыть");
    }

    /* --------------------------- Telegram/отмена --------------------------- */

    private void openTelegram() {
        /* Если код ещё не пришёл — сначала запросим. */
        if (bot.isEmpty() && poll.isEmpty()) {
            startFlow();
            return;
        }
        String target = bot;
        if (target.isEmpty()) {
            target = "https://t.me/" + NewClientConfig.BOT
                    + (code.isEmpty() ? "" : ("?start=login_" + code));
        }
        Uri uri = Uri.parse(target);
        String[] pkgs = {"org.telegram.messenger", "org.telegram.messenger.web",
                "org.telegram.plus", "org.telegram.messenger.beta"};
        for (String pkg : pkgs) {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, uri);
                i.setPackage(pkg);
                startActivity(i);
                return;
            } catch (ActivityNotFoundException ignored) {
            } catch (Throwable ignored) {
            }
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://t.me/" + NewClientConfig.BOT)));
            } catch (Throwable t2) {
                Toast.makeText(this, "Не удалось открыть Telegram", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void cancelLogin() {
        NewClientStore.clearPendingLogin(this);
        stopService(new Intent(this, LinkPollService.class));
        finish();
    }

    private void setStatus(String text, int color) {
        statusView.setText(text);
        statusView.setTextColor(color);
    }

    private String pretty(String c) {
        if (c == null) return "---- ----";
        if (c.length() == 8) return c.substring(0, 4) + " " + c.substring(4);
        return c;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (opened) return;
        /* Сервис мог завершить вход, пока мы были в Telegram. */
        if (NewClientStore.isLinked(this)) {
            showLinked();
            return;
        }
        if (!poll.isEmpty() && !polling) startPolling();
    }

    @Override
    public void onBackPressed() {
        cancelLogin();
    }

    @Override
    protected void onDestroy() {
        alive = false;
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
