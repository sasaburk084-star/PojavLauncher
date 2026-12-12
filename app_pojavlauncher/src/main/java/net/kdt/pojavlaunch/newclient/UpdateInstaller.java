package net.kdt.pojavlaunch.newclient;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * Скачивание APK обновления и передача его системному установщику.
 *
 * <p>Файл кладётся в {@code getExternalFilesDir("update")}, отдаётся через
 * {@link FileProvider} (authority {@code <applicationId>.ncfileprovider}). Для
 * установки нужен {@code REQUEST_INSTALL_PACKAGES}; на Android 8+ проверяем
 * разрешение «Установка неизвестных приложений» и при необходимости открываем
 * экран настроек.</p>
 */
public final class UpdateInstaller {

    /** Колбэк прогресса/результата (вызывается в вызывающем потоке или UI — решает вызывающий). */
    public interface Listener {
        void onProgress(int percent);
        void onReadyToInstall(File apk);
        void onError(String message);
        void onPermissionNeeded();
    }

    private UpdateInstaller() {
    }

    /**
     * Скачать APK в фоне и запустить установку. Блокирующий код — вызывать из фонового потока,
     * а {@link Listener} внутри уже сам решает, как вернуться в UI.
     */
    public static void downloadAndInstall(final Activity activity, final String url,
                                          final String version, final String sha256,
                                          final Listener listener) {
        new Thread(() -> {
            try {
                if (url == null || url.isEmpty()) {
                    listener.onError("Не задана ссылка на обновление");
                    return;
                }
                File dir = activity.getExternalFilesDir("update");
                if (dir == null) dir = activity.getCacheDir();
                if (!dir.exists() && !dir.mkdirs()) {
                    listener.onError("Не удалось создать папку загрузки");
                    return;
                }
                String name = "NewClientLauncher"
                        + (version == null || version.isEmpty() ? "" : "-" + version) + ".apk";
                File apk = new File(dir, name);
                if (apk.exists() && !sha256.isEmpty() && sha256.equalsIgnoreCase(sha256(apk))) {
                    listener.onReadyToInstall(apk);
                    return;
                }

                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(20000);
                c.setReadTimeout(60000);
                c.setInstanceFollowRedirects(true);
                c.setRequestProperty("user-agent", "NewClientLauncher/" + NewClientConfig.VERSION_NAME);
                int code = c.getResponseCode();
                if (code >= 400) {
                    listener.onError("HTTP " + code);
                    return;
                }
                long total = c.getContentLength();
                InputStream in = c.getInputStream();
                FileOutputStream out = new FileOutputStream(apk);
                byte[] buf = new byte[65536];
                long done = 0;
                int n, last = -1;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    done += n;
                    if (total > 0) {
                        int pct = (int) (done * 100 / total);
                        if (pct != last && pct % 2 == 0) {
                            last = pct;
                            listener.onProgress(pct);
                        }
                    }
                }
                out.flush();
                out.close();
                in.close();
                c.disconnect();

                if (!sha256.isEmpty()) {
                    String got = sha256(apk);
                    if (!sha256.equalsIgnoreCase(got)) {
                        //noinspection ResultOfMethodCallIgnored
                        apk.delete();
                        listener.onError("Контрольная сумма не совпала");
                        return;
                    }
                }
                listener.onReadyToInstall(apk);
            } catch (Throwable t) {
                listener.onError(t.getMessage() == null ? t.toString() : t.getMessage());
            }
        }, "nc-launcher-update-dl").start();
    }

    /** Открыть системный установщик для уже скачанного APK. */
    public static void install(Activity activity, File apk) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            openUnknownSourcesSettings(activity);
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(activity,
                    activity.getPackageName() + ".ncfileprovider", apk);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(i);
        } catch (Throwable t) {
            // Фолбэк: дать пользователю открыть файл вручную через «Пакеты».
            Intent i = new Intent(Intent.ACTION_INSTALL_PACKAGE);
            i.setData(FileProvider.getUriForFile(activity,
                    activity.getPackageName() + ".ncfileprovider", apk));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                activity.startActivity(i);
            } catch (Throwable t2) {
                listenerErrorToast(activity, "Не удалось запустить установку");
            }
        }
    }

    private static void openUnknownSourcesSettings(Activity activity) {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(i);
        } catch (Throwable t) {
            Intent i = new Intent(Settings.ACTION_SECURITY_SETTINGS);
            try {
                activity.startActivity(i);
            } catch (Throwable t2) {
                listenerErrorToast(activity, "Разрешите установку из этого источника в настройках");
            }
        }
    }

    private static void listenerErrorToast(Context ctx, String msg) {
        android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_LONG).show();
    }

    public static String sha256(File f) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            InputStream in = new java.io.FileInputStream(f);
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            in.close();
            byte[] d = md.digest();
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }
}
