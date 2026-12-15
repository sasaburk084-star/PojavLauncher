package net.kdt.pojavlaunch.newclient;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import androidx.core.content.ContextCompat;

import com.kdt.mcgui.ProgressLayout;

import net.kdt.pojavlaunch.LauncherActivity;
import net.kdt.pojavlaunch.NewClientSetup;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.extra.ExtraConstants;
import net.kdt.pojavlaunch.extra.ExtraCore;
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;
import net.kdt.pojavlaunch.progresskeeper.ProgressListener;
import net.kdt.pojavlaunch.tasks.AsyncMinecraftDownloader;
import net.kdt.pojavlaunch.tasks.AsyncVersionList;
import net.kdt.pojavlaunch.tasks.MinecraftDownloader;

import org.json.JSONObject;

import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Foreground-сервис терминального флоу: подключение → вход в Telegram →
 * проверка обновления → установка/загрузка → переход в лаунчер.
 *
 * <p>Всё выполняется в отдельном потоке, поэтому работа продолжается, даже
 * если пользователь ушёл с {@link TerminalActivity}. Прогресс и логи
 * публикуются в {@link TerminalBus}. Если сервер сообщает об обязательном
 * обновлении — флоу завершается, а {@code LauncherActivity} сам покажет
 * блокирующий экран обновления.</p>
 */
public class NcFlowService extends Service {

    public static final String ACTION_RETRY = "net.kdt.pojavlaunch.newclient.FLOW_RETRY";
    public static final String ACTION_SKIP = "net.kdt.pojavlaunch.newclient.FLOW_SKIP";

    private static final int CMD_RETRY = 1;
    private static final int CMD_SKIP = 2;
    private static final String TAG = "NcFlowService";

    /** Sentinel-файл в игровой папке: клиент разложен и готов к запуску.
     *  Содержимое — код установленной клиентской сборки. */
    private static final String READY_MARKER = ".nc_client_ready";

    /** Текущая видимая Activity (если есть) — нужна MinecraftDownloader для
     *  определения профиля и установки JRE. Может быть пустой. */
    private static volatile Activity sHost;

    public static void setHost(Activity activity) {
        sHost = activity;
    }

    public static void clearHost(Activity activity) {
        if (sHost == activity) sHost = null;
    }

    private final LinkedBlockingQueue<Integer> mCommands = new LinkedBlockingQueue<>();
    private volatile Thread mRunner;
    private volatile boolean mAlive = true;
    private boolean mForeground = false;

    /* кэш кода входа */
    private volatile String mCode = "";
    private volatile String mPoll = "";
    private volatile String mBot = "";
    private volatile long mTtl = 600;

    /** Запустить флоу из среза приложения (Activity/Context). */
    public static void start(Context context) {
        try {
            ContextCompat.startForegroundService(context, new Intent(context, NcFlowService.class));
        } catch (Throwable t) {
            Log.e(TAG, "start failed", t);
        }
    }

    public static void retry(Context context) {
        try {
            context.startService(new Intent(context, NcFlowService.class).setAction(ACTION_RETRY));
        } catch (Throwable ignored) {
        }
    }

    public static void skip(Context context) {
        try {
            context.startService(new Intent(context, NcFlowService.class).setAction(ACTION_SKIP));
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        ensureForeground();
        String action = intent == null ? null : intent.getAction();
        if (ACTION_RETRY.equals(action) || ACTION_SKIP.equals(action)) {
            if (mRunner != null) {
                mCommands.offer(ACTION_RETRY.equals(action) ? CMD_RETRY : CMD_SKIP);
            } else {
                /* Команда пришла, когда флоу уже не идёт — просто уходим. */
                stopFlowForeground();
                stopSelf();
            }
            return START_NOT_STICKY;
        }
        if (mRunner == null) {
            mAlive = true;
            mRunner = new Thread(this::runFlow, "nc-terminal-flow");
            mRunner.setDaemon(true);
            mRunner.start();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        mAlive = false;
        Thread t = mRunner;
        if (t != null) t.interrupt();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /* ============================ pipeline ============================ */

    private void runFlow() {
        try {
            TerminalBus.reset();
            log(TerminalBus.Level.INFO, "NewClient Launcher " + NewClientConfig.VERSION_NAME);
            log(TerminalBus.Level.DIM, "терминал запущен, инициализация…");
            sleep(350);

            /* 1. Подключение к серверу. */
            TerminalBus.stage("Подключение");
            boolean needLogin = !NewClientStore.isLinked(this);
            stageConnect(needLogin);
            if (!mAlive) return;

            /* 2. Вход в Telegram (только если аккаунт ещё не подключён). */
            if (!NewClientStore.isLinked(this)) {
                TerminalBus.stage("Подтверждение входа");
                stageLogin();
                if (!mAlive) return;
            } else {
                log(TerminalBus.Level.OK, "Аккаунт уже подключён: " + NewClientStore.userTitle(this));
            }

            /* 3. Проверка обновления. */
            TerminalBus.stage("Проверка обновлений");
            boolean forced = stageUpdate();
            if (!mAlive) return;
            if (forced) {
                log(TerminalBus.Level.WARN, "Требуется обновление лаунчера — открываю установку");
                finishToLauncher();
                return;
            }

            /* 4. Установка/загрузка. */
            TerminalBus.stage("Установка");
            stageInstall();
            if (!mAlive) return;

            /* 5. Готово. */
            TerminalBus.stage("Готово");
            log(TerminalBus.Level.OK, "Всё готово. Открываю лаунчер…");
            finishToLauncher();
        } catch (Throwable t) {
            log(TerminalBus.Level.ERR, "Непредвиденный сбой: " + msg(t));
            TerminalBus.state(TerminalBus.STATE_ERROR);
        } finally {
            mRunner = null;
            stopFlowForeground();
            stopSelf();
        }
    }

    /** Проверка связи + получение кода входа (если аккаунт не подключён). */
    private void stageConnect(boolean needLogin) {
        while (mAlive) {
            log(TerminalBus.Level.INFO, "Подключение к серверу…");
            updateNotification("Подключение к серверу…");
            try {
                if (needLogin) {
                    JSONObject r = NewClientApi.deviceStart();
                    mCode = r.optString("code", "");
                    mPoll = r.optString("poll", "");
                    mBot = r.optString("bot", "");
                    mTtl = Math.max(60, r.optInt("expires_in", 600));
                } else {
                    JSONObject me = NewClientApi.me(NewClientStore.token(this));
                    JSONObject k = me.optJSONObject("key");
                    if (k != null) NewClientStore.setActiveKey(this, k.optString("key", ""));
                }
                log(TerminalBus.Level.OK, "Подключение успешно");
                return;
            } catch (NewClientApi.ApiException ae) {
                if (!needLogin && isAuthError(ae.code)) {
                    log(TerminalBus.Level.WARN, "Сессия устарела (" + ae.getMessage()
                            + "), требуется вход заново");
                    NewClientStore.clear(this);
                    needLogin = true;
                    continue;
                }
                log(TerminalBus.Level.ERR, "Не удалось подключиться: " + ae.getMessage());
            } catch (Throwable t) {
                log(TerminalBus.Level.ERR, "Не удалось подключиться: " + msg(t));
            }
            if (!askRetry()) {
                log(TerminalBus.Level.WARN, "Подключение пропущено");
                return;
            }
        }
    }

    /** Показать код, открыть Telegram и дождаться подтверждения. */
    private void stageLogin() {
        while (mAlive) {
            if (mPoll.isEmpty()) {
                log(TerminalBus.Level.INFO, "Запрос кода входа…");
                try {
                    JSONObject r = NewClientApi.deviceStart();
                    mCode = r.optString("code", "");
                    mPoll = r.optString("poll", "");
                    mBot = r.optString("bot", "");
                    mTtl = Math.max(60, r.optInt("expires_in", 600));
                } catch (Throwable t) {
                    log(TerminalBus.Level.ERR, "Не удалось получить код: " + msg(t));
                    if (!askRetry()) return;
                    continue;
                }
            }

            NewClientStore.setPendingLogin(this, mCode, mPoll, mBot,
                    System.currentTimeMillis() + mTtl * 1000L);

            log(TerminalBus.Level.INFO, "Код для входа: " + pretty(mCode));
            log(TerminalBus.Level.DIM, "Подтвердите вход в боте кнопкой «Подтвердить вход»");
            /* Даём пользователю увидеть код в терминале, затем открываем бота. */
            sleep(2000);
            if (!mAlive) return;
            TerminalBus.openTelegram(botUrl(mBot, mCode));
            startLinkPollService();
            updateNotification("Ожидаю подтверждение в Telegram…");

            long deadline = System.currentTimeMillis() + mTtl * 1000L;
            while (mAlive && System.currentTimeMillis() < deadline) {
                if (NewClientStore.isLinked(this)) {
                    log(TerminalBus.Level.OK, "Вход подтверждён: " + NewClientStore.userTitle(this));
                    return;
                }
                if (!NewClientStore.pendingLogin(this).valid()) break;
                sleep(800);
            }
            if (!mAlive) return;
            if (NewClientStore.isLinked(this)) {
                log(TerminalBus.Level.OK, "Вход подтверждён: " + NewClientStore.userTitle(this));
                return;
            }

            log(TerminalBus.Level.ERR, "Вход не подтверждён: код истёк или отклонён");
            stopLinkPollService();
            NewClientStore.clearPendingLogin(this);
            mCode = "";
            mPoll = "";
            mBot = "";
            if (!askRetry()) return;
        }
    }

    /** @return true, если сервер требует обновление лаунчера. */
    private boolean stageUpdate() {
        log(TerminalBus.Level.INFO, "Проверка обновлений…");
        boolean forced = false;
        try {
            JSONObject r = NewClientApi.launcherLatest(NewClientConfig.VERSION_CODE);
            JSONObject l = r.optJSONObject("launcher");
            if (l == null) {
                try {
                    JSONObject a = NewClientApi.appLatest();
                    l = a.optJSONObject("app");
                } catch (Throwable ignored) {
                }
            }
            NewClientStore.setLastUpdateCheck(this, System.currentTimeMillis());
            if (l == null) {
                log(TerminalBus.Level.DIM, "Сервер не сообщил о новых версиях");
            } else {
                String version = l.optString("version", "");
                int code = l.optInt("code", NewClientConfig.versionCodeOf(version));
                int minCode = l.optInt("min_code", 0);
                forced = code > NewClientConfig.VERSION_CODE
                        || (minCode > 0 && NewClientConfig.VERSION_CODE < minCode)
                        || l.optBoolean("force", false);
                if (forced) {
                    NewClientStore.saveRequiredUpdate(this, version,
                            Math.max(code, NewClientConfig.VERSION_CODE + 1),
                            l.optString("notes", ""), l.optString("url", ""),
                            l.optString("sha256", ""), true);
                    log(TerminalBus.Level.WARN, "Доступна новая версия "
                            + (version.isEmpty() ? "" : version + " ") + "— обновление обязательно");
                } else {
                    NewClientStore.clearRequiredUpdate(this);
                    log(TerminalBus.Level.OK, "Установлена актуальная версия " + NewClientConfig.VERSION_NAME);
                }
            }
        } catch (Throwable t) {
            log(TerminalBus.Level.WARN, "Не удалось проверить обновления: " + msg(t));
            if (NewClientStore.hasRequiredUpdate(this)) {
                log(TerminalBus.Level.WARN, "Ранее было найдено обязательное обновление");
                forced = true;
            }
        }
        /* Отдельно проверяем обновление КЛИЕНТСКОЙ сборки (Minecraft-бандла). */
        stageClientUpdate();
        return forced;
    }

    /**
     * Проверка и, при необходимости, скачивание КЛИЕНТСКОЙ сборки
     * (Fabric + моды). Работает независимо от обновления APK. Если сервер не
     * вернул объект {@code client} — ничего не делаем (как раньше).
     */
    private void stageClientUpdate() {
        Context ctx = hostOrSelf();
        int installed = NewClientStore.installedClientCode(ctx);
        try {
            JSONObject r = NewClientApi.clientLatest(installed);
            JSONObject cl = r.optJSONObject("client");
            if (cl == null) return;
            String version = cl.optString("version", "");
            int code = cl.optInt("code", NewClientConfig.versionCodeOf(version));
            int minCode = cl.optInt("min_code", 0);
            boolean forced = code > installed || (minCode > 0 && installed < minCode);
            if (!forced) {
                NewClientStore.clearRequiredClientUpdate(ctx);
                log(TerminalBus.Level.OK, "Клиентская сборка актуальна");
                return;
            }
            int targetCode = Math.max(code, installed + 1);
            String url = cl.optString("url", "");
            String sha1 = cl.optString("sha1", cl.optString("sha256", ""));
            NewClientStore.saveRequiredClientUpdate(ctx, version, targetCode,
                    cl.optString("notes", ""), url, sha1, true);
            log(TerminalBus.Level.INFO, "Обновление клиентской сборки "
                    + (version.isEmpty() ? "" : version + " ") + "…");
            updateNotification("Обновление клиентской сборки…");

            final CountDownLatch done = new CountDownLatch(1);
            final AtomicReference<Throwable> error = new AtomicReference<>();
            ClientUpdater.downloadAndInstall(ctx, url, sha1, targetCode,
                    new ClientUpdater.Listener() {
                        @Override
                        public void onProgress(int percent) {
                            TerminalBus.progress(Math.max(0, Math.min(100, percent)),
                                    "Обновление клиента");
                        }

                        @Override
                        public void onReady(int code) {
                            done.countDown();
                        }

                        @Override
                        public void onError(String message) {
                            error.set(new RuntimeException(message == null ? "ошибка" : message));
                            done.countDown();
                        }
                    });

            boolean completed = false;
            long deadline = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(20);
            while (mAlive && System.currentTimeMillis() < deadline) {
                if (done.await(2, TimeUnit.SECONDS)) {
                    completed = true;
                    break;
                }
            }
            if (!mAlive) return;
            if (!completed) {
                log(TerminalBus.Level.WARN, "Обновление клиентской сборки не завершилось (таймаут)");
                return;
            }
            Throwable failure = error.get();
            if (failure != null) {
                log(TerminalBus.Level.WARN, "Не удалось обновить клиентскую сборку: " + msg(failure));
                return;
            }
            /* Инвалидируем sentinel: stageInstall заново разложит моды из APK. */
            clearGameReady();
            log(TerminalBus.Level.OK, "Клиентская сборка обновлена");
        } catch (Throwable t) {
            log(TerminalBus.Level.WARN, "Не удалось проверить обновление клиента: " + msg(t));
        }
    }

    /** Скачивание/проверка игровых файлов с выводом прогресса в терминал. */
    private void stageInstall() {
        Context ctx = hostOrSelf();
        if (isGameReady(ctx)) {
            log(TerminalBus.Level.OK, "Клиент уже установлен");
            return;
        }
        log(TerminalBus.Level.INFO, "Подготовка установки игровых файлов…");
        ProgressListener listener = new ProgressListener() {
            private int mLastResid = Integer.MIN_VALUE;

            @Override
            public void onProgressStarted() {
            }

            @Override
            public void onProgressUpdated(int progress, int resid, Object... va) {
                String text = format(resid, va);
                TerminalBus.progress(Math.max(0, Math.min(100, progress)), text);
                if (resid != mLastResid) {
                    mLastResid = resid;
                    if (resid != -1 && text != null && !text.isEmpty()) {
                        log(TerminalBus.Level.DIM, text);
                    }
                }
            }

            @Override
            public void onProgressEnded() {
                /* Прогресс сбрасывается, финальное значение выставляем сами. */
            }
        };
        ProgressKeeper.addListener(ProgressLayout.DOWNLOAD_MINECRAFT, listener);

        try {
            log(TerminalBus.Level.DIM, "Синхронизация списка версий…");
            final CountDownLatch vlLatch = new CountDownLatch(1);
            new AsyncVersionList().getVersionList(versions -> {
                if (versions != null) {
                    ExtraCore.setValue(ExtraConstants.RELEASE_TABLE, versions);
                }
                vlLatch.countDown();
            }, false);
            try {
                vlLatch.await(90, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                return;
            }

            while (mAlive) {
                log(TerminalBus.Level.INFO, "Загрузка версии " + NewClientSetup.FABRIC_VERSION_ID + "…");
                updateNotification("Загрузка игровых файлов…");
                final CountDownLatch done = new CountDownLatch(1);
                final AtomicReference<Throwable> error = new AtomicReference<>();
                MinecraftDownloader downloader = new MinecraftDownloader();
                Context c = hostOrSelf();
                downloader.start(c, null, NewClientSetup.FABRIC_VERSION_ID,
                        new AsyncMinecraftDownloader.DoneListener() {
                            @Override
                            public void onDownloadDone() {
                                done.countDown();
                            }

                            @Override
                            public void onDownloadFailed(Throwable throwable) {
                                error.set(throwable);
                                done.countDown();
                            }
                        });

                try {
                    long installDeadline = System.currentTimeMillis()
                            + TimeUnit.MINUTES.toMillis(45);
                    boolean completed = false;
                    while (mAlive && System.currentTimeMillis() < installDeadline) {
                        if (done.await(2, TimeUnit.SECONDS)) {
                            completed = true;
                            break;
                        }
                    }
                    if (!mAlive) return;
                    if (!completed) {
                        log(TerminalBus.Level.ERR, "Установка не завершилась (таймаут)");
                        if (!askRetry()) return;
                        continue;
                    }
                } catch (InterruptedException e) {
                    return;
                }

                Throwable failure = error.get();
                if (failure == null) {
                    /* Финально раскладываем Fabric/mods из APK и помечаем готовность,
                       чтобы следующий вход отработал по fast-path без докачки. */
                    Context readyCtx = hostOrSelf();
                    NewClientSetup.install(readyCtx);
                    markGameReady(readyCtx);
                    TerminalBus.progress(100, "");
                    log(TerminalBus.Level.OK, "Игровые файлы установлены");
                    return;
                }
                log(TerminalBus.Level.ERR, "Ошибка установки: " + msg(failure));
                if (!askRetry()) return;
            }
        } catch (Throwable t) {
            log(TerminalBus.Level.ERR, "Ошибка установки: " + msg(t));
            if (askRetry()) {
                stageInstall();
            }
        } finally {
            ProgressKeeper.removeListener(ProgressLayout.DOWNLOAD_MINECRAFT, listener);
        }
    }

    /* ============================ helpers ============================ */

    private Context hostOrSelf() {
        Activity a = sHost;
        if (a != null && !a.isDestroyed() && !a.isFinishing()) return a;
        return this;
    }

    /**
     * Ключевые файлы клиента уже на месте (без требования sentinel-файла).
     * Нужно для быстрого входа в лаунчер: если игра установлена, терминал
     * не показываем даже после обновления APK/смены кода сборки.
     */
    public static boolean isClientInstalled(Context ctx) {
        try {
            if (Tools.DIR_GAME_NEW == null || Tools.DIR_HOME_VERSION == null) return false;
            File versions = new File(Tools.DIR_HOME_VERSION);
            if (!new File(versions, NewClientSetup.FABRIC_VERSION_ID + "/"
                    + NewClientSetup.FABRIC_VERSION_ID + ".json").isFile()) return false;
            if (!new File(versions, NewClientSetup.FABRIC_VERSION_ID + "/"
                    + NewClientSetup.FABRIC_VERSION_ID + ".jar").isFile()) return false;
            if (!new File(versions, NewClientSetup.BASE_VERSION_ID + "/"
                    + NewClientSetup.BASE_VERSION_ID + ".json").isFile()) return false;
            File gameDir = NewClientSetup.gameDir(ctx);
            if (gameDir == null) gameDir = new File(Tools.DIR_GAME_NEW);
            if (!new File(gameDir, "mods/newclient-mod.jar").isFile()) return false;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Клиент уже разложен: sentinel совпадает с кодом сборки и ключевые файлы на месте. */
    private boolean isGameReady(Context ctx) {
        try {
            if (Tools.DIR_GAME_NEW == null || Tools.DIR_HOME_VERSION == null) return false;
            File marker = new File(Tools.DIR_GAME_NEW, READY_MARKER);
            if (!marker.isFile()) return false;
            String expected = String.valueOf(NewClientStore.installedClientCode(ctx));
            String actual = Tools.read(marker.getAbsolutePath());
            if (actual == null || !expected.equals(actual.trim())) return false;
            File versions = new File(Tools.DIR_HOME_VERSION);
            if (!new File(versions, NewClientSetup.FABRIC_VERSION_ID + "/"
                    + NewClientSetup.FABRIC_VERSION_ID + ".json").isFile()) return false;
            if (!new File(versions, NewClientSetup.FABRIC_VERSION_ID + "/"
                    + NewClientSetup.FABRIC_VERSION_ID + ".jar").isFile()) return false;
            if (!new File(versions, NewClientSetup.BASE_VERSION_ID + "/"
                    + NewClientSetup.BASE_VERSION_ID + ".json").isFile()) return false;
            File gameDir = NewClientSetup.gameDir(ctx);
            if (gameDir == null) gameDir = new File(Tools.DIR_GAME_NEW);
            if (!new File(gameDir, "mods/newclient-mod.jar").isFile()) return false;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Записать sentinel-файл с кодом установленной клиентской сборки. */
    private void markGameReady(Context ctx) {
        try {
            if (Tools.DIR_GAME_NEW == null) return;
            File dir = new File(Tools.DIR_GAME_NEW);
            if (!dir.isDirectory()) {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
            }
            Tools.write(new File(dir, READY_MARKER).getAbsolutePath(),
                    String.valueOf(NewClientStore.installedClientCode(ctx)));
        } catch (Throwable t) {
            Log.e(TAG, "markGameReady failed", t);
        }
    }

    /** Сбросить sentinel готовности (после обновления клиентской сборки). */
    private void clearGameReady() {
        try {
            if (Tools.DIR_GAME_NEW == null) return;
            File marker = new File(Tools.DIR_GAME_NEW, READY_MARKER);
            if (marker.isFile()) {
                //noinspection ResultOfMethodCallIgnored
                marker.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    /** Показать в терминале ожидание действия. @return true — повторить, false — пропустить. */
    private boolean askRetry() {
        TerminalBus.state(TerminalBus.STATE_WAITING);
        try {
            Integer cmd = mCommands.take();
            return cmd != null && cmd == CMD_RETRY;
        } catch (InterruptedException e) {
            return false;
        } finally {
            TerminalBus.state(TerminalBus.STATE_RUNNING);
        }
    }

    private void finishToLauncher() {
        TerminalBus.progress(100, "Готово");
        TerminalBus.state(TerminalBus.STATE_DONE);
        postDoneNotification();
    }

    private boolean isAuthError(String code) {
        if (code == null) return false;
        switch (code) {
            case "bad_init_data":
            case "no_user":
            case "not_found":
            case "expired":
                return true;
            default:
                return false;
        }
    }

    private static String pretty(String code) {
        if (code == null) return "---- ----";
        if (code.length() == 8) return code.substring(0, 4) + " " + code.substring(4);
        return code;
    }

    private static String botUrl(String bot, String code) {
        if (bot != null && !bot.isEmpty()) return bot;
        return "https://t.me/" + NewClientConfig.BOT
                + (code == null || code.isEmpty() ? "" : ("?start=login_" + code));
    }

    private String format(int resid, Object... va) {
        try {
            if (resid == -1) {
                return (va != null && va.length > 0 && va[0] != null) ? String.valueOf(va[0]) : "";
            }
            return getString(resid, va);
        } catch (Throwable t) {
            return "";
        }
    }

    private static String msg(Throwable t) {
        if (t == null) return "неизвестная ошибка";
        String m = t.getMessage();
        return m == null || m.isEmpty() ? t.toString() : m;
    }

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            mAlive = false;
        }
    }

    private void log(TerminalBus.Level level, String text) {
        TerminalBus.log(level, text);
    }

    private void startLinkPollService() {
        try {
            Intent i = new Intent(this, LinkPollService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
        } catch (Throwable ignored) {
        }
    }

    private void stopLinkPollService() {
        try {
            stopService(new Intent(this, LinkPollService.class));
        } catch (Throwable ignored) {
        }
    }

    /* ===================== foreground notification ===================== */

    private void ensureForeground() {
        if (mForeground) return;
        Notification n = buildNotification("Подключение к серверу…", TerminalActivity.class, false);
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NewClientConfig.NOTIF_FLOW, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NewClientConfig.NOTIF_FLOW, n);
        }
        mForeground = true;
    }

    private void updateNotification(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NewClientConfig.NOTIF_FLOW,
                buildNotification(text, TerminalActivity.class, true));
    }

    private void postDoneNotification() {
        Notification n = buildNotification("Готово — нажмите, чтобы открыть лаунчер",
                LauncherActivity.class, false);
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NewClientConfig.NOTIF_FLOW_DONE, n);
    }

    private void stopFlowForeground() {
        if (!mForeground) return;
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
        else stopForeground(true);
        mForeground = false;
    }

    private Notification buildNotification(String text, Class<?> target, boolean ongoing) {
        Intent open = new Intent(this, target);
        open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(this, 30, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, NewClientConfig.FLOW_CHANNEL)
                : new Notification.Builder(this);
        b.setContentTitle("NewClient Launcher")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setOnlyAlertOnce(true)
                .setAutoCancel(!ongoing)
                .setOngoing(ongoing)
                .setContentIntent(pi);
        return b.build();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(NewClientConfig.FLOW_CHANNEL,
                "Установка NewClient", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("Подключение и установка игровых файлов");
        nm.createNotificationChannel(ch);
    }
}
