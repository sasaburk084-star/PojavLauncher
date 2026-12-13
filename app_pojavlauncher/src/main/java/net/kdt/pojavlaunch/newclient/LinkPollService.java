package net.kdt.pojavlaunch.newclient;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import org.json.JSONObject;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Foreground-сервис входа по коду. Нужен, чтобы вход завершился, даже если
 * пользователь ушёл в Telegram и Android выгрузил Activity.
 *
 * <p>Алгоритм: раз в 2 секунды дергает {@code /api/device/poll}. При
 * {@code status:"ok"} сохраняет web-токен (и кэш аккаунтов) в
 * {@link NewClientStore} и показывает уведомление «Аккаунт подключён».</p>
 */
public class LinkPollService extends Service {

    public static final String ACTION_CANCEL = "net.kdt.pojavlaunch.newclient.LOGIN_CANCEL";
    private static final int NOTIF_WAIT = NewClientConfig.NOTIF_WAIT;
    private static final int NOTIF_DONE = NewClientConfig.NOTIF_DONE;

    private ScheduledExecutorService pool;
    private volatile boolean finished = false;
    private String poll = "";

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_CANCEL.equals(intent.getAction())) {
            NewClientStore.clearPendingLogin(this);
            stopSelf();
            return START_NOT_STICKY;
        }
        NewClientStore.Pending p = NewClientStore.pendingLogin(this);
        if (!p.valid()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        poll = p.poll;
        startForegroundCompat(waiting());
        startPolling();
        return START_STICKY;
    }

    private void startForegroundCompat(Notification n) {
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_WAIT, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIF_WAIT, n);
        }
    }

    private void startPolling() {
        if (pool != null && !pool.isShutdown()) return;
        pool = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "nc-launcher-login");
            t.setDaemon(true);
            return t;
        });
        pool.scheduleWithFixedDelay(() -> {
            if (finished) return;
            try {
                JSONObject r = NewClientApi.devicePoll(poll);
                String st = r.optString("status", "");
                if ("ok".equals(st)) {
                    onConfirmed(r);
                    return;
                }
                if ("denied".equals(st) || "rejected".equals(st)
                        || "cancel".equals(st) || "cancelled".equals(st)) {
                    onBlocked("Вход отклонён пользователем");
                    return;
                }
                if ("expired".equals(st)) {
                    onExpired();
                }
            } catch (NewClientApi.ApiException ae) {
                if ("not_found".equals(ae.code) || "expired".equals(ae.code)) {
                    onExpired();
                } else if ("banned".equals(ae.code) || "restricted".equals(ae.code)
                        || "maintenance".equals(ae.code)) {
                    onBlocked(ae.getMessage());
                }
                /* прочие ошибки — скорее всего сеть, продолжаем пробовать */
            } catch (Throwable ignored) {
            }
        }, 0, 2, TimeUnit.SECONDS);
    }

    private void onConfirmed(JSONObject r) {
        synchronized (this) {
            if (finished) return;
            finished = true;
        }
        try {
            JSONObject u = r.optJSONObject("user");
            long id = u == null ? 0L : u.optLong("id", 0L);
            String username = u == null ? "" : u.optString("username", "");
            String name = u == null ? "" : u.optString("name", "");
            boolean admin = u != null && u.optBoolean("admin", false);
            String token = r.optString("token", "");
            if (id != 0L && !token.isEmpty()) {
                NewClientStore.saveUser(this, id, username, name, admin, token);
                NewClientStore.clearPendingLogin(this);
                /* Подтягиваем список аккаунтов/ников, чтобы он был готов к экрану списка. */
                try {
                    List<NewClientStore.Account> list = NewClientApi.accounts(token);
                    NewClientStore.saveAccounts(this, list);
                } catch (Throwable ignored) {
                }
                notifyDone(username, id);
            }
        } catch (Throwable ignored) {
        }
        shutdown();
        stopForegroundCompat();
        stopSelf();
    }

    private void onExpired() {
        synchronized (this) {
            if (finished) return;
            finished = true;
        }
        NewClientStore.clearPendingLogin(this);
        notifySimple("Код входа истёк", "Откройте лаунчер и получите новый код.");
        shutdown();
        stopForegroundCompat();
        stopSelf();
    }

    private void onBlocked(String message) {
        synchronized (this) {
            if (finished) return;
            finished = true;
        }
        NewClientStore.clearPendingLogin(this);
        notifySimple("Вход не выполнен", message == null ? "Сервер отклонил вход." : message);
        shutdown();
        stopForegroundCompat();
        stopSelf();
    }

    private Notification waiting() {
        Intent open = new Intent(this, LinkAccountActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 20, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = builder();
        b.setContentTitle("NewClient — подключение аккаунта")
                .setContentText("Ожидаю подтверждение в Telegram…")
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi);
        return b.build();
    }

    private void notifyDone(String username, long id) {
        Intent i = new Intent(this, NewClientAccountsActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 21, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String title = username == null || username.isEmpty() ? ("id " + id) : ("@" + username);
        Notification.Builder b = builder();
        b.setContentTitle("Аккаунт " + title + " подключён")
                .setContentText("Нажмите, чтобы открыть список аккаунтов.")
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setAutoCancel(true)
                .setContentIntent(pi);
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIF_DONE, b.build());
    }

    private void notifySimple(String title, String text) {
        Notification.Builder b = builder();
        b.setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setAutoCancel(true);
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIF_DONE, b.build());
    }

    private Notification.Builder builder() {
        return Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, NewClientConfig.LOGIN_CHANNEL)
                : new Notification.Builder(this);
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(NewClientConfig.LOGIN_CHANNEL,
                "Вход в NewClient", NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("Подтверждение входа в Telegram");
        nm.createNotificationChannel(ch);
    }

    private void stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
        else stopForeground(true);
    }

    private void shutdown() {
        if (pool != null) pool.shutdownNow();
    }

    @Override
    public void onDestroy() {
        shutdown();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
