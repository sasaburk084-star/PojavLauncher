package net.kdt.pojavlaunch.newclient;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import net.kdt.pojavlaunch.NewClientSetup;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.utils.DownloadUtils;
import net.kdt.pojavlaunch.utils.FileUtils;
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.Enumeration;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Установщик скрытой сборки Create 1.20.1 Fabric.
 *
 * <p>Работает только из второй (developer) консоли. Сам по себе лаунчер
 * ничего не скачивает из этой команды: нужен явный манифест и ключ. Пакет
 * проверяется по SHA-256, распаковывается в отдельный gameDir, после чего
 * создаётся/обновляется профиль и выставляется выбранным.</p>
 */
public final class CreatePackInstaller {

    /** Часть «секретной» команды. Без неё консоль не запускает установку. */
    public static final String COMMAND_TOKEN = "NC-CREATE-1201-FABRIC";
    public static final String COMMAND_PREFIX = "nc://pack/install";
    /** Ссылка по умолчанию для короткой команды. */
    public static final String DEFAULT_MANIFEST_URL =
            "https://github.com/sasaburk084-star/PojavLauncher/releases/download/create-pack-latest/create-pack.json";

    public static final int LOG_INFO = 0;
    public static final int LOG_OK = 1;
    public static final int LOG_WARN = 2;
    public static final int LOG_ERR = 3;
    public static final int LOG_DIM = 4;

    public interface Listener {
        void onLog(int level, String text);
        void onProgress(int percent, String stage);
        void onDone(boolean ok, String message);
    }

    public static final class ParsedCommand {
        public final String manifestUrl;
        public final String token;

        ParsedCommand(String manifestUrl, String token) {
            this.manifestUrl = manifestUrl;
            this.token = token;
        }
    }

    private CreatePackInstaller() {
    }

    /** Разобрать команду консоли. Бросает IllegalArgumentException с понятным текстом. */
    public static ParsedCommand parseCommand(String raw) {
        if (raw == null) throw new IllegalArgumentException("Пустая команда");
        String rawTrim = raw.trim();
        if (rawTrim.isEmpty()) throw new IllegalArgumentException("Пустая команда");

        String manifest = "";
        String key = "";

        if (rawTrim.regionMatches(true, 0, "ncpack", 0, 6)) {
            /* ncpack <url> <key>: ключ — последний токен, URL — всё до него.
               Так URL можно вставлять даже с переносами строк. */
            String rest = rawTrim.substring(6).trim();
            int keyStart = rest.length();
            while (keyStart > 0 && !Character.isWhitespace(rest.charAt(keyStart - 1))) keyStart--;
            key = stripWhitespace(rest.substring(keyStart));
            manifest = stripWhitespace(rest.substring(0, keyStart));
        } else {
            /* Убираем ВСЕ пробелы, переносы и невидимые символы: длинную
               команду часто вставляют из Telegram, где URL переносится
               на новую строку с отступом. */
            String s = stripWhitespace(rawTrim);
            if (s.startsWith("nc://")) {
                Uri uri = Uri.parse(s);
                manifest = stripWhitespace(uri.getQueryParameter("manifest"));
                if (manifest.isEmpty()) manifest = stripWhitespace(uri.getQueryParameter("url"));
                key = stripWhitespace(uri.getQueryParameter("key"));
                if (key.isEmpty()) key = stripWhitespace(uri.getQueryParameter("token"));
            } else if (s.startsWith("https://")) {
                manifest = s;
                key = COMMAND_TOKEN;
            } else if (s.equals(COMMAND_TOKEN)) {
                /* Совсем короткая форма: только секретный ключ. */
                manifest = DEFAULT_MANIFEST_URL;
                key = COMMAND_TOKEN;
            } else {
                throw new IllegalArgumentException("Неизвестная команда");
            }
        }

        /* Короткая команда без ссылки — подставляем встроенный манифест. */
        if (manifest == null || manifest.isEmpty()) manifest = DEFAULT_MANIFEST_URL;

        if (key == null || !COMMAND_TOKEN.equals(stripWhitespace(key))) {
            throw new IllegalArgumentException("Неверный ключ команды");
        }
        manifest = stripWhitespace(manifest);
        if (!isAllowedUrl(manifest)) {
            throw new IllegalArgumentException("Ссылка на манифест с неразрешённого хоста");
        }
        return new ParsedCommand(manifest, COMMAND_TOKEN);
    }

    /** Убрать пробелы, переносы строк, NBSP и zero-width/BOM-символы. */
    private static String stripWhitespace(String in) {
        if (in == null) return "";
        StringBuilder out = new StringBuilder(in.length());
        for (int i = 0; i < in.length(); i++) {
            char c = in.charAt(i);
            if (Character.isWhitespace(c) || Character.isSpaceChar(c)
                    || c == '\u200B' || c == '\uFEFF') continue;
            out.append(c);
        }
        return out.toString();
    }

    private static boolean isAllowedUrl(String url) {
        try {
            Uri u = Uri.parse(url);
            if (!"https".equalsIgnoreCase(u.getScheme())) return false;
            String host = u.getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            return host.equals("github.com")
                    || host.equals("objects.githubusercontent.com")
                    || host.equals("raw.githubusercontent.com")
                    || host.endsWith(".githubusercontent.com")
                    || host.equals("nc-relay.vercel.app");
        } catch (Throwable t) {
            return false;
        }
    }

    /** Запустить установку в фоне. Колбэки приходят из этого фонового потока. */
    public static void install(final Context context, final String manifestUrl, final String token,
                               final Listener listener) {
        final Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                runInstall(app, manifestUrl, token, listener);
            } catch (Throwable t) {
                Log.e("CreatePackInstaller", "install failed", t);
                String message = humanError(t);
                log(listener, LOG_ERR, "ОШИБКА: " + message);
                progress(listener, 100, "Остановлено");
                done(listener, false, message);
            }
        }, "nc-create-pack-install").start();
    }

    private static void runInstall(Context context, String manifestUrl, String token,
                                   Listener listener) throws Exception {
        if (token == null || !COMMAND_TOKEN.equals(token.trim())) {
            throw new IOException("Неверный ключ команды");
        }
        if (!isAllowedUrl(manifestUrl)) {
            throw new IOException("Ссылка на манифест с неразрешённого хоста");
        }

        log(listener, LOG_OK, "NC DEV CONSOLE // CREATE PACK INSTALLER");
        log(listener, LOG_DIM, "Источник: " + manifestUrl);
        progress(listener, 2, "Чтение манифеста");
        log(listener, LOG_INFO, "Скачиваю манифест…");
        String manifestText = DownloadUtils.downloadString(manifestUrl);
        JSONObject root = new JSONObject(manifestText);
        JSONObject pack = root.optJSONObject("pack");
        if (pack == null) pack = root;

        String zipUrl = pack.optString("zip", pack.optString("url", ""));
        String sha256 = pack.optString("sha256", "").trim();
        long expectedSize = pack.optLong("size", 0L);
        String packVersion = pack.optString("version", "1.0.0");
        String packName = pack.optString("name", "Create: Trains & Mechanisms");
        String profileName = pack.optString("profile_name", NewClientSetup.CREATE_PROFILE_NAME);
        if (zipUrl.isEmpty()) throw new IOException("В манифесте нет ссылки на архив");
        if (!isAllowedUrl(zipUrl)) throw new IOException("Архив лежит на неразрешённом хосте");
        if (sha256.length() != 64) throw new IOException("В манифесте нет корректного SHA-256");

        log(listener, LOG_INFO, "Сборка: " + packName + " " + packVersion);
        log(listener, LOG_INFO, "Minecraft: 1.20.1 / Fabric 0.20.1");
        if (expectedSize > 0) {
            log(listener, LOG_DIM, String.format(Locale.ROOT, "Размер архива: %.1f МБ",
                    expectedSize / 1048576.0));
        }
        progress(listener, 5, "Скачивание архива");

        File cache = new File(Tools.DIR_CACHE, "nc-create-pack.zip");
        FileUtils.ensureDirectory(Tools.DIR_CACHE);
        boolean valid = false;
        for (int attempt = 1; attempt <= 3 && !valid; attempt++) {
            if (cache.isFile() && verifySha256(cache, sha256)) {
                valid = true;
                break;
            }
            if (cache.isFile() && !cache.delete()) {
                Log.w("CreatePackInstaller", "cannot delete stale pack archive");
            }
            final int attemptNumber = attempt;
            log(listener, LOG_INFO, "Загрузка" + (attempt > 1 ? " (попытка " + attempt + ")" : "") + "…");
            DownloadUtils.downloadFileMonitored(zipUrl, cache, null, (curr, max) -> {
                int pct = max > 0 ? (int) Math.min(84L, 5L + (curr * 79L / max)) : 6;
                progress(listener, pct, "Скачивание архива (" + attemptNumber + "/3)");
            });
            if (verifySha256(cache, sha256)) {
                valid = true;
            } else {
                log(listener, LOG_WARN, "SHA-256 не совпал, пробую ещё раз");
                //noinspection ResultOfMethodCallIgnored
                cache.delete();
            }
        }
        if (!valid) throw new IOException("Не удалось скачать архив с правильным SHA-256");
        log(listener, LOG_OK, "Архив проверен по SHA-256");
        progress(listener, 86, "Распаковка");

        File temp = new File(Tools.DIR_CACHE, "nc-create-unpack");
        deleteRecursive(temp);
        FileUtils.ensureDirectory(temp);
        log(listener, LOG_INFO, "Распаковка во временную папку…");
        extractZip(cache, temp, listener);
        progress(listener, 93, "Установка файлов");

        File gameDir = NewClientSetup.createGameDir();
        FileUtils.ensureDirectory(gameDir);
        File marker = new File(gameDir, NewClientSetup.CREATE_MARKER);
        boolean firstInstall = !marker.isFile();

        File targetMods = new File(gameDir, "mods");
        File targetConfig = new File(gameDir, "config");
        File targetDefaultConfigs = new File(gameDir, "defaultconfigs");
        File targetOptions = new File(gameDir, "options.txt");
        File targetReadme = new File(gameDir, "README-CREATE.txt");
        File tempMods = new File(temp, "mods");

        if (firstInstall) {
            FileUtils.ensureDirectory(targetMods);
            FileUtils.ensureDirectory(targetConfig);
        } else {
            /* Чистое обновление пака: старые моды/конфиги/настройки удаляем,
               чтобы не оставались несовместимые jar и хвосты. Миры (saves),
               ресурспаки и установленная версия Fabric/Minecraft сохраняются. */
            log(listener, LOG_WARN, "Обновление: удаляю старые моды и конфиги "
                    + "(версия и миры сохраняются)…");
            deleteRecursive(targetMods);
            deleteRecursive(targetConfig);
            deleteRecursive(targetDefaultConfigs);
            deleteRecursive(targetOptions);
            deleteRecursive(targetReadme);
        }
        FileUtils.ensureDirectory(targetMods);
        copyDirectory(tempMods, targetMods, true);

        copyDirectory(new File(temp, "config"), targetConfig, true);
        copyDirectory(new File(temp, "defaultconfigs"), targetDefaultConfigs, true);
        File packOptions = new File(temp, "options.txt");
        if (firstInstall || !targetOptions.isFile()) {
            copyFile(packOptions, targetOptions, true);
        }
        copyFile(new File(temp, "README.txt"), targetReadme, true);

        installVersionJson(temp, NewClientSetup.CREATE_VERSION_ID);
        installVersionJson(temp, NewClientSetup.CREATE_BASE_VERSION_ID);

        writeMarker(marker, packVersion);
        int modCount = countJars(targetMods);
        log(listener, LOG_OK, "Моды и конфиги разложены в " + gameDir.getName()
                + " (модов: " + modCount + ")");
        log(listener, LOG_DIM, "gameDir: " + gameDir.getAbsolutePath());
        log(listener, LOG_DIM, "В профиле: gameDir=" + NewClientSetup.CREATE_GAME_DIR_NAME);
        if (modCount == 0) {
            throw new IOException("В архиве не найдено ни одного мода — установка отменена");
        }
        progress(listener, 97, "Создание профиля");

        writeProfile(context, profileName, gameDir, packVersion);
        NewClientStore.setCreatePackInstalled(context, packVersion, NewClientSetup.CREATE_PROFILE_KEY);
        NewClientStore.setDeveloperMode(context, true);
        log(listener, LOG_OK, "Профиль «" + profileName + "» создан и выбран");
        log(listener, LOG_INFO, "Версия в настройках профиля разблокирована.");
        log(listener, LOG_DIM, "Версия Fabric 1.20.1 и миры сохранены — заново не скачиваются.");
        log(listener, LOG_DIM, "Нажмите «Назад» и запустите игру кнопкой «Играть».");

        deleteRecursive(temp);
        //noinspection ResultOfMethodCallIgnored
        cache.delete();
        progress(listener, 100, "Готово");
        done(listener, true, "Create " + packVersion + " установлен");
    }

    private static void installVersionJson(File temp, String versionId) throws IOException {
        File source = new File(new File(temp, "bootstrap"), versionId + ".json");
        if (!source.isFile()) throw new IOException("В архиве нет " + versionId + ".json");
        File dir = new File(Tools.DIR_HOME_VERSION, versionId);
        FileUtils.ensureDirectory(dir);
        File target = new File(dir, versionId + ".json");
        copyFile(source, target, true);
    }

    private static void writeProfile(Context context, String profileName, File gameDir,
                                     String packVersion) throws Exception {
        File profilesFile = new File(Tools.GAME_PROFILES_FILE);
        JSONObject root = new JSONObject();
        if (profilesFile.isFile()) {
            String s = Tools.read(profilesFile.getAbsolutePath());
            if (s != null && !s.trim().isEmpty()) root = new JSONObject(s);
        }
        JSONObject profiles = root.optJSONObject("profiles");
        if (profiles == null) {
            profiles = new JSONObject();
            root.put("profiles", profiles);
        }
        /* При обновлении старый профиль заменяется целиком: никаких старых
           рендереров, аргументов и путей. Версия Minecraft/Fabric лежит в
           versions/ и не удаляется. */
        JSONObject p = new JSONObject();
        profiles.put(NewClientSetup.CREATE_PROFILE_KEY, p);
        p.put("name", profileName);
        p.put("type", "custom");
        p.put("lastVersionId", NewClientSetup.CREATE_VERSION_ID);
        /* gameDir в launcher_profiles.json должен быть ОТНОСИТЕЛЬНЫМ:
           Tools.getGameDirPath() приклеивает его к DIR_GAME_HOME. Абсолютный
           путь превращался в .../PojavLauncher/storage/.../create-1.20.1,
           поэтому Fabric стартовал без модов. */
        p.put("gameDir", NewClientSetup.CREATE_GAME_DIR_NAME);
        p.put("javaArgs", LauncherPreferences.DEFAULT_JVM_ARGS);
        root.put("selectedProfile", NewClientSetup.CREATE_PROFILE_KEY);
        Tools.write(profilesFile.getAbsolutePath(), root.toString());

        LauncherPreferences.DEFAULT_PREF.edit()
                .putString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE,
                        NewClientSetup.CREATE_PROFILE_KEY)
                .apply();
        LauncherProfiles.mainProfileJson = null;
    }

    private static void writeMarker(File marker, String version) throws IOException {
        try (FileOutputStream out = new FileOutputStream(marker)) {
            out.write(("version=" + version + "\n"
                    + "minecraft=1.20.1\n"
                    + "loader=fabric\n"
                    + "installed=" + System.currentTimeMillis() + "\n").getBytes("UTF-8"));
        }
    }

    private static void extractZip(File zipFile, File dest, Listener listener) throws IOException {
        String destPrefix = dest.getCanonicalPath() + File.separator;
        try (ZipFile zip = new ZipFile(zipFile)) {
            int total = Math.max(1, zip.size());
            int index = 0;
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                index++;
                String name = entry.getName().replace('\\', '/');
                if (name.isEmpty() || name.startsWith("/")) continue;
                File out = new File(dest, name);
                String canonical = out.getCanonicalPath();
                if (!canonical.startsWith(destPrefix) && !canonical.equals(dest.getCanonicalPath())) {
                    throw new IOException("Небезопасный путь в архиве: " + name);
                }
                if (entry.isDirectory()) {
                    FileUtils.ensureDirectory(out);
                } else {
                    FileUtils.ensureParentDirectory(out);
                    try (InputStream in = zip.getInputStream(entry);
                         OutputStream os = new FileOutputStream(out)) {
                        copyStream(in, os);
                    }
                }
                if (index % 8 == 0) {
                    int pct = 86 + (int) Math.min(6L, index * 6L / total);
                    progress(listener, pct, "Распаковка (" + index + "/" + total + ")");
                }
            }
        }
    }

    private static boolean verifySha256(File file, String expected) {
        if (file == null || !file.isFile() || expected == null) return false;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new FileInputStream(file)) {
                byte[] buffer = new byte[65536];
                int n;
                while ((n = in.read(buffer)) > 0) digest.update(buffer, 0, n);
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : digest.digest()) sb.append(String.format(Locale.ROOT, "%02x", b));
            return sb.toString().equalsIgnoreCase(expected.trim());
        } catch (Throwable t) {
            Log.e("CreatePackInstaller", "sha256 failed", t);
            return false;
        }
    }

    private static int countJars(File mods) {
        File[] files = mods.listFiles();
        if (files == null) return 0;
        int count = 0;
        for (File f : files) {
            if (f.isFile() && f.getName().toLowerCase(Locale.ROOT).endsWith(".jar")) count++;
        }
        return count;
    }

    private static void copyDirectory(File source, File target, boolean overwrite) throws IOException {
        if (source == null || !source.isDirectory()) return;
        FileUtils.ensureDirectory(target);
        File[] files = source.listFiles();
        if (files == null) return;
        for (File f : files) {
            File out = new File(target, f.getName());
            if (f.isDirectory()) {
                copyDirectory(f, out, overwrite);
            } else {
                copyFile(f, out, overwrite);
            }
        }
    }

    private static void copyFile(File source, File target, boolean overwrite) throws IOException {
        if (source == null || !source.isFile()) return;
        if (target.isFile() && !overwrite) return;
        FileUtils.ensureParentDirectory(target);
        try (InputStream in = new FileInputStream(source);
             OutputStream out = new FileOutputStream(target)) {
            copyStream(in, out);
        }
    }

    private static void copyStream(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[65536];
        int n;
        while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
    }

    private static void deleteRecursive(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] files = file.listFiles();
            if (files != null) {
                for (File f : files) deleteRecursive(f);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    private static String humanError(Throwable t) {
        StringBuilder sb = new StringBuilder();
        Throwable cur = t;
        int depth = 0;
        while (cur != null && depth < 5) {
            String msg = cur.getMessage();
            if (msg != null && !msg.trim().isEmpty() && sb.indexOf(msg) < 0) {
                if (sb.length() > 0) sb.append(" / ");
                sb.append(msg);
            }
            cur = cur.getCause();
            depth++;
        }
        if (sb.length() == 0) sb.append(t.getClass().getSimpleName());
        return sb.toString();
    }

    private static void log(Listener l, int level, String text) {
        if (l != null) l.onLog(level, text);
    }

    private static void progress(Listener l, int percent, String stage) {
        if (l != null) l.onProgress(Math.max(0, Math.min(100, percent)), stage);
    }

    private static void done(Listener l, boolean ok, String message) {
        if (l != null) l.onDone(ok, message);
    }
}
