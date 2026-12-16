package net.kdt.pojavlaunch.newclient;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import net.kdt.pojavlaunch.NewClientSetup;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.utils.DownloadUtils;
import net.kdt.pojavlaunch.utils.FileUtils;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Проверка и принудительное обновление КЛИЕНТСКОЙ сборки NewClient
 * (Minecraft-бандла: Fabric-версия + моды NewClient/Baritone).
 *
 * <p>Это НЕ обновление APK лаунчера — за него отвечает {@link UpdateChecker}.
 * Здесь обновляется сам игровой клиент, поэтому источником служит
 * {@code GET /api/client/latest?code=<код установленной сборки>}, а ответ
 * содержит объект {@code client}:</p>
 *
 * <pre>
 * {"ok":true,"client":{
 *    "version":"1.1.0", "code":10100, "force":true,
 *    "notes":"Что нового…",
 *    "url":"https://…/newclient-client-1.1.0.zip",
 *    "sha1":"…"
 * }}
 * </pre>
 *
 * <p>Если сервер отдаёт код больше установленного — обновление обязательно:
 * открывается {@link ClientUpdateActivity}, текущий экран закрывается. ZIP-бандл
 * распаковывается в игровую папку ({@code versions/…} + {@code mods/…}). Офлайн,
 * при уже известном обязательном обновлении, лаунчер не даёт играть со старой
 * сборкой (см. {@link NewClientStore#hasRequiredClientUpdate}).</p>
 */
public final class ClientUpdater {

    private ClientUpdater() {}

    public interface Callback {
        void onResult(boolean forced, String version, int code, String notes, String url, String sha1);
    }

    /** Скачивание/распаковка бандла. Колбэки приходят из фонового потока. */
    public interface Listener {
        void onProgress(int percent);
        void onReady(int code);
        void onError(String message);
    }

    /** Блокирующая проверка на старте: при наличии обновления открывает экран. */
    public static void enforce(final Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        /* У сборки Create свой профиль 1.20.1 без мода NewClient. Клиентский
           апдейтер не должен блокировать её запуск и подменять gameDir. */
        if (NewClientSetup.isCreateProfileSelected(activity)) return;
        check(activity, true, (forced, version, code, notes, url, sha1) -> {
            if (forced && !activity.isFinishing()) {
                NewClientStore.saveRequiredClientUpdate(activity, version, code, notes, url, sha1, true);
                activity.startActivity(new Intent(activity, ClientUpdateActivity.class));
                activity.finish();
            }
        });
    }

    /** Сетевая проверка. Никогда не вызывается в UI-потоке. */
    public static void check(final Activity activity, final boolean blockOnCacheFallback, final Callback cb) {
        final Context app = activity.getApplicationContext();
        new Thread(() -> {
            boolean forced = false;
            String version = "", notes = "", url = "", sha1 = "";
            int code = 0;
            /* Решаем по фактическому jar в игровой папке, а не по сохранённому
               коду: код мог остаться от старой папки/сборки и блокировал
               обновление (гейт мода видел 1.4.1 при "установленном" 10402). */
            final int my = NewClientSetup.installedModCode(app);
            try {
                JSONObject cl = null;
                try {
                    JSONObject r = NewClientApi.clientLatest(my);
                    cl = r.optJSONObject("client");
                } catch (Throwable ignored) {
                    /* Эндпоинт /api/client/latest ещё не задеплоен — ничего, попробуем ниже. */
                }
                if (cl == null) {
                    /* Fallback: манифест может приходить вместе с /api/launcher/latest. */
                    JSONObject l = NewClientApi.launcherLatest(NewClientConfig.VERSION_CODE);
                    cl = l.optJSONObject("client");
                }
                if (cl != null) {
                    version = cl.optString("version", "");
                    code = cl.optInt("code", NewClientConfig.versionCodeOf(version));
                    notes = cl.optString("notes", "");
                    url = cl.optString("url", "");
                    sha1 = cl.optString("sha1", cl.optString("sha256", ""));
                    int minCode = cl.optInt("min_code", 0);
                    boolean newer = code > my;
                    boolean belowMin = minCode > 0 && my < minCode;
                    forced = newer || belowMin;
                    if (forced) {
                        NewClientStore.saveRequiredClientUpdate(app, version, Math.max(code, my + 1),
                                notes, url, sha1, true);
                    } else {
                        NewClientStore.clearRequiredClientUpdate(app);
                    }
                }
            } catch (Throwable e) {
                if (blockOnCacheFallback && NewClientStore.hasRequiredClientUpdate(app)) {
                    forced = true;
                    version = NewClientStore.cupdVersion(app);
                    code = NewClientStore.cupdCode(app);
                    notes = NewClientStore.cupdNotes(app);
                    url = NewClientStore.cupdUrl(app);
                    sha1 = NewClientStore.cupdSha1(app);
                }
            }
            final boolean fForced = forced;
            final String fVersion = version, fNotes = notes, fUrl = url, fSha = sha1;
            final int fCode = code;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (cb != null) cb.onResult(fForced, fVersion, fCode, fNotes, fUrl, fSha);
                else if (activity != null && !activity.isFinishing() && fForced) {
                    activity.startActivity(new Intent(activity, ClientUpdateActivity.class));
                    activity.finish();
                }
            });
        }, "nc-client-update").start();
    }

    /**
     * Скачать ZIP-бандл клиента, проверить SHA1 и распаковать в игровую папку.
     * Блокирующий код — вызывать из фонового потока.
     */
    public static void downloadAndInstall(final Activity activity, final String url,
                                          final String sha1, final int targetCode,
                                          final Listener listener) {
        downloadAndInstall((Context) activity, url, sha1, targetCode, listener);
    }

    /**
     * То же самое, но принимает любой {@link Context} (сервис/приложение), а не
     * только {@link Activity} — чтобы фоновый флоу мог обновлять клиент без UI.
     * Блокирующая логика вынесена сюда и переиспользуется обеими перегрузками.
     */
    public static void downloadAndInstall(final Context ctx, final String url,
                                          final String sha1, final int targetCode,
                                          final Listener listener) {
        if (ctx == null) {
            if (listener != null) listener.onError("Нет контекста для установки клиента");
            return;
        }
        final Context app = ctx.getApplicationContext() != null
                ? ctx.getApplicationContext() : ctx;
        new Thread(() -> {
            File zipFile = null;
            try {
                if (url == null || url.isEmpty()) {
                    listener.onError("Не задана ссылка на обновление клиента");
                    return;
                }
                File cacheDir = Tools.DIR_CACHE;
                if (cacheDir == null) {
                    listener.onError("Нет доступа к кэшу");
                    return;
                }
                FileUtils.ensureDirectory(cacheDir);
                zipFile = new File(cacheDir, "nc-client-bundle.zip");
                final File targetZip = zipFile;
                final int[] lastPct = {-1};
                DownloadUtils.ensureSha1(targetZip, (sha1 == null || sha1.isEmpty()) ? null : sha1, () -> {
                    DownloadUtils.downloadFileMonitored(url, targetZip, null, (curr, max) -> {
                        int pct = max > 0 ? (int) ((long) curr * 100L / max) : -1;
                        if (pct != lastPct[0]) {
                            lastPct[0] = pct;
                            listener.onProgress(pct);
                        }
                    });
                    return null;
                });

                /* Бандл содержит только mods/newclient-mod.jar — кладём его
                   в реальную игровую папку профиля (она может отличаться от
                   Tools.DIR_GAME_NEW, например старая папка PojavLauncher). */
                File gameDir = NewClientSetup.gameDir(app);
                if (gameDir == null) gameDir = new File(Tools.DIR_GAME_NEW);
                FileUtils.ensureDirectory(gameDir);
                extractBundle(targetZip, gameDir);
                /* Синхронизируем фактический jar: чистим старые копии и
                   поднимаем код только если мод реально обновился. */
                NewClientSetup.ensureClientMod(app);
                int installed = NewClientSetup.installedModCode(app);
                if (targetCode > 0 && installed < targetCode) {
                    listener.onError("Клиент не обновился: установлена версия "
                            + installed + ", нужна " + targetCode);
                    return;
                }
                NewClientStore.setInstalledClientCode(app, Math.max(targetCode, installed));
                NewClientStore.clearRequiredClientUpdate(app);
                listener.onProgress(100);
                listener.onReady(targetCode);
            } catch (Throwable t) {
                Log.e("ClientUpdater", "Client bundle install failed", t);
                listener.onError(t.getMessage() == null ? t.toString() : t.getMessage());
            } finally {
                //noinspection ResultOfMethodCallIgnored
                if (zipFile != null) zipFile.delete();
            }
        }, "nc-client-bundle-dl").start();
    }

    /** Безопасная распаковка бандла (защита от path traversal). */
    private static void extractBundle(File zip, File destination) throws IOException {
        final String destPrefix = destination.getCanonicalPath() + File.separator;
        byte[] buffer = new byte[65536];
        try (ZipInputStream zin = new ZipInputStream(new FileInputStream(zip))) {
            ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                String name = entry.getName();
                if (name == null || name.contains("..")) continue;
                File out = new File(destination, name);
                String outPath = out.getCanonicalPath();
                if (!outPath.startsWith(destPrefix)) continue;
                if (entry.isDirectory()) {
                    FileUtils.ensureDirectory(out);
                    continue;
                }
                FileUtils.ensureParentDirectory(out);
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    int n;
                    while ((n = zin.read(buffer)) > 0) fos.write(buffer, 0, n);
                }
            }
        }
    }
}
