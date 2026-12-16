package net.kdt.pojavlaunch;

import android.content.Context;
import android.util.Log;

import net.kdt.pojavlaunch.newclient.NewClientConfig;
import net.kdt.pojavlaunch.newclient.NewClientStore;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.utils.GameLanguageUtils;
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import java.io.File;
import java.io.IOException;

/** First-run setup for the NewClient launcher: profile, Fabric, mods, defaults. */
public final class NewClientSetup {
    public static final String PROFILE_KEY = "b6f2b1a8-7c1e-4f3a-9d2e-5a4c8e7f1b20";
    /** Базовая версия Minecraft, на которой стоит клиент. */
    public static final String BASE_VERSION_ID = "1.21.4";
    public static final String FABRIC_VERSION_ID = "fabric-loader-0.20.1-" + BASE_VERSION_ID;

    /* ---------- скрытая сборка Create (отдельный профиль 1.20.1) ---------- */
    /** Стабильный ключ профиля, чтобы переустановка обновляла его, а не плодила копии. */
    public static final String CREATE_PROFILE_KEY = "c8f1d2e3-4a5b-6c7d-8e9f-0a1b2c3d4e5f";
    public static final String CREATE_PROFILE_NAME = "Create 1.20.1 Fabric";
    public static final String CREATE_BASE_VERSION_ID = "1.20.1";
    public static final String CREATE_VERSION_ID = "fabric-loader-0.20.1-" + CREATE_BASE_VERSION_ID;
    public static final String CREATE_GAME_DIR_NAME = "create-1.20.1";
    /** Маркер в gameDir: по нему лаунчер не подсовывает мод NewClient 1.21.4. */
    public static final String CREATE_MARKER = ".newclient-create-pack";

    public static final String LAUNCHER_URL = "https://nc-relay.vercel.app/app/update";
    public static final String TELEGRAM_URL = "https://t.me/NEWERCLIENTI_BOT";

    private NewClientSetup() {}

    public static void install(Context ctx) {
        try {
            Tools.copyAssetFile(ctx, "launcher_profiles.json", Tools.DIR_GAME_NEW,
                    "launcher_profiles.json", false);
            Tools.copyAssetFile(ctx, "options.txt", Tools.DIR_GAME_NEW,
                    "options.txt", false);
            Tools.copyAssetFile(ctx, "default.json", Tools.CTRLMAP_PATH,
                    "default.json", false);
            Tools.copyAssetFile(ctx, "newclient/fabric-version.json",
                    Tools.DIR_HOME_VERSION + "/" + FABRIC_VERSION_ID,
                    FABRIC_VERSION_ID + ".json", false);
            /* Only refresh the bundled mods when the APK ships a different build.
               Re-copying several MB on every start was a measurable startup cost. */
            Tools.copyAssetFileIfDifferent(ctx, "newclient/mods/baritone-api-fabric-1.13.1.jar",
                    Tools.DIR_GAME_NEW + "/mods", "baritone-api-fabric-1.13.1.jar");
            /* Профиль нужен до копирования мода: игра может использовать
               собственный gameDir (в т.ч. старую папку PojavLauncher), и тогда
               мод должен лежать именно там, а не только в .minecraft. */
            ensureProfile(ctx);
            ensureClientMod(ctx);
        } catch (IOException e) {
            Log.e("NewClientSetup", "Failed to install NewClient assets", e);
        }
        try {
            /* Автонастройка языка: при установке ставим русский. При последующих
               запусках язык управляется настройкой лаунчера (see GameLanguageUtils). */
            File gd = gameDir(ctx);
            GameLanguageUtils.applyInstallLanguage(ctx,
                    gd == null ? new File(Tools.DIR_GAME_NEW) : gd);
        } catch (Exception ignored) { /* язык — не критично для запуска */ }
        try {
            /* Одноразово возвращаем старую раскладку, если установлен UI-вариант.
               Пользовательскую раскладку (другой SHA-1) не трогаем. */
            java.io.File ctrl = new java.io.File(Tools.CTRLDEF_FILE);
            if (ctrl.isFile() && Tools.compareSHA1(ctrl, "ccc694a9cb5fe27b076c73456d8ad17dccb825bc")) {
                Tools.copyAssetFile(ctx, "default.json", Tools.CTRLMAP_PATH,
                        "default.json", true);
            }
        } catch (Exception ignored) { /* раскладка уже своя */ }
        try {
            /* Добавляем кнопку "Deep" (открывает чат DeepSeek) в раскладку
               пользователя, если её ещё нет. Пользовательские кнопки и
               позиции НЕ трогаем — только дописываем одну. */
            java.io.File ctrl = new java.io.File(Tools.CTRLDEF_FILE);
            if (ctrl.isFile()) {
                String content = Tools.read(ctrl.getAbsolutePath());
                if (content != null && content.indexOf("\"Deep\"") < 0) {
                    org.json.JSONObject root = new org.json.JSONObject(content);
                    org.json.JSONArray arr = root.optJSONArray("mControlDataList");
                    if (arr != null) {
                        org.json.JSONObject btn = new org.json.JSONObject();
                        btn.put("bgColor", 1291845632);
                        btn.put("cornerRadius", 0);
                        btn.put("dynamicX", "${margin} * 3 + ${width} * 2");
                        btn.put("dynamicY", "${margin} * 4 + ${height}");
                        btn.put("height", 50);
                        btn.put("isDynamicBtn", false);
                        btn.put("isHideable", false);
                        btn.put("isSwipeable", false);
                        btn.put("isToggle", false);
                        org.json.JSONArray kc = new org.json.JSONArray();
                        kc.put(299);
                        kc.put(0);
                        kc.put(0);
                        kc.put(0);
                        btn.put("keycodes", kc);
                        btn.put("name", "Deep");
                        btn.put("opacity", 1);
                        btn.put("passThruEnabled", false);
                        btn.put("strokeColor", -1);
                        btn.put("strokeWidth", 0);
                        btn.put("width", 50);
                        arr.put(btn);
                        Tools.write(ctrl.getAbsolutePath(), root.toString());
                    }
                }
            }
        } catch (Exception ignored) { /* раскладка не тронута */ }
        try {
            /* Одноразово чиним «резаные» настройки графики, если они были нашими
               (уменьшенная дальность/симуляция). Пользовательские не трогаем. */
            File gd = gameDir(ctx);
            if (gd == null) gd = new File(Tools.DIR_GAME_NEW);
            if (!gd.getAbsolutePath().equals(Tools.DIR_GAME_NEW)) {
                Tools.copyAssetFile(ctx, "options.txt", gd.getAbsolutePath(),
                        "options.txt", false);
            }
            java.io.File opt = new java.io.File(gd, "options.txt");
            if (opt.isFile()) {
                String oc = Tools.read(opt.getAbsolutePath());
                if (oc != null && oc.contains("entityDistanceScaling:0.5")) {
                    Tools.copyAssetFile(ctx, "options.txt", gd.getAbsolutePath(),
                            "options.txt", true);
                }
            }
        } catch (Exception ignored) { /* настройки уже свои */ }
        try {
            String cur = LauncherPreferences.DEFAULT_PREF.getString(
                    LauncherPreferences.PREF_KEY_CURRENT_PROFILE, "");
            if (cur == null || cur.isEmpty()) {
                LauncherPreferences.DEFAULT_PREF.edit()
                        .putString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, PROFILE_KEY)
                        .apply();
            }
        } catch (Exception ignored) { /* prefs not ready */ }

        /* One-time migration: users who installed an earlier build keep the old, untuned
           profile JVM arguments. Replace them only if they are still exactly the legacy
           default, so any user customisation is preserved. */
        try {
            java.io.File profilesFile = new java.io.File(Tools.GAME_PROFILES_FILE);
            if (profilesFile.isFile()) {
                String content = Tools.read(profilesFile.getAbsolutePath());
                final String legacyArgs = "\"-Xmx2048m -XX:+UseG1GC\"";
                if (content.contains(legacyArgs)) {
                    content = content.replace(legacyArgs,
                            "\"" + LauncherPreferences.DEFAULT_JVM_ARGS + "\"");
                    Tools.write(profilesFile.getAbsolutePath(), content);
                }
            }
        } catch (Exception ignored) { /* profile file not ready */ }
        ensureProfile(ctx);
    }

    /**
     * Гарантирует, что в launcher_profiles.json есть наш профиль NewClient с
     * правильной версией Fabric. Если пользователь через скрытый режим
     * разработчика выбрал отдельный профиль Create (маркер в gameDir), его
     * выбор НЕ перезаписывается: иначе кнопка «Играть» всегда возвращала бы
     * NewClient 1.21.4 и сборка Create была бы недоступна.
     */
    public static void ensureProfile(Context ctx) {
        try {
            java.io.File f = new java.io.File(Tools.GAME_PROFILES_FILE);
            org.json.JSONObject root;
            if (f.isFile()) {
                String s = Tools.read(f.getAbsolutePath());
                root = (s == null || s.trim().isEmpty())
                        ? new org.json.JSONObject() : new org.json.JSONObject(s);
            } else {
                root = new org.json.JSONObject();
            }
            org.json.JSONObject profiles = root.optJSONObject("profiles");
            if (profiles == null) {
                profiles = new org.json.JSONObject();
                root.put("profiles", profiles);
            }
            String current = currentProfileKey();
            boolean keepCreate = isCreateProfileJson(ctx, profiles.optJSONObject(current));
            org.json.JSONObject p = profiles.optJSONObject(PROFILE_KEY);
            if (p == null) {
                p = new org.json.JSONObject();
                profiles.put(PROFILE_KEY, p);
            }
            p.put("name", "NewClient");
            p.put("type", "custom");
            /* Версия клиента фиксирована: пользователь не выбирает её вручную. */
            p.put("lastVersionId", FABRIC_VERSION_ID);
            String args = p.optString("javaArgs", "");
            if (args.isEmpty() || args.contains("-Xmx2048m")) {
                p.put("javaArgs", LauncherPreferences.DEFAULT_JVM_ARGS);
            }
            /* Починка уже установленной сборки Create: раньше установщик писал
               абсолютный gameDir, а Tools.getGameDirPath() трактует его как
               относительный и приклеивает к DIR_GAME_HOME. Игра стартовала в
               пустой папке без модов. */
            org.json.JSONObject create = profiles.optJSONObject(CREATE_PROFILE_KEY);
            if (create != null) {
                String gd = create.optString("gameDir", "");
                if (gd.isEmpty() || new java.io.File(gd).isAbsolute()) {
                    create.put("gameDir", CREATE_GAME_DIR_NAME);
                }
                if (create.optString("lastVersionId", "").isEmpty()) {
                    create.put("lastVersionId", CREATE_VERSION_ID);
                }
            }
            if (keepCreate) {
                root.put("selectedProfile", current);
            } else {
                root.put("selectedProfile", PROFILE_KEY);
            }
            Tools.write(f.getAbsolutePath(), root.toString());
            if (!keepCreate) {
                LauncherPreferences.DEFAULT_PREF.edit()
                        .putString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, PROFILE_KEY)
                        .apply();
            }
            LauncherProfiles.mainProfileJson = null;
        } catch (Throwable t) {
            Log.e("NewClientSetup", "ensureProfile failed", t);
        }
    }

    /** Текущий ключ профиля из настроек (с фолбэком на NewClient). */
    public static String currentProfileKey() {
        try {
            String key = LauncherPreferences.DEFAULT_PREF.getString(
                    LauncherPreferences.PREF_KEY_CURRENT_PROFILE, "");
            return key == null ? "" : key;
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * Выбран ли сейчас отдельный профиль Create. Проверяем реальный маркер в
     * gameDir, а не только сохранённый флаг: так лаунчер не застрянет на
     * Create, если папку удалили.
     */
    public static boolean isCreateProfileSelected(Context ctx) {
        if (!NewClientStore.isDeveloperMode(ctx)) return false;
        try {
            String key = currentProfileKey();
            if (key.isEmpty()) return false;
            if (LauncherProfiles.mainProfileJson == null
                    || LauncherProfiles.mainProfileJson.profiles == null
                    || !LauncherProfiles.mainProfileJson.profiles.containsKey(key)) {
                LauncherProfiles.mainProfileJson = null;
                LauncherProfiles.load();
            }
            if (LauncherProfiles.mainProfileJson != null
                    && LauncherProfiles.mainProfileJson.profiles != null) {
                MinecraftProfile p = LauncherProfiles.mainProfileJson.profiles.get(key);
                if (isCreateProfile(gameDirPath(p))) return true;
            }
            /* Фолбэк: профиль мог быть выбран, но JSON ещё не перечитан. */
            String savedKey = NewClientStore.createProfileKey(ctx);
            return NewClientStore.isCreatePackInstalled(ctx) && !savedKey.isEmpty()
                    && savedKey.equals(key)
                    && new File(createGameDir(), CREATE_MARKER).isFile();
        } catch (Throwable t) {
            Log.e("NewClientSetup", "isCreateProfileSelected failed", t);
            return false;
        }
    }

    public static boolean isCreateProfile(MinecraftProfile p) {
        return p != null && isCreateProfile(gameDirPath(p));
    }

    private static boolean isCreateProfile(File gameDir) {
        return gameDir != null && new File(gameDir, CREATE_MARKER).isFile();
    }

    private static File gameDirPath(MinecraftProfile p) {
        if (p == null) return null;
        try {
            return Tools.getGameDirPath(p);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isCreateProfileJson(Context ctx, org.json.JSONObject p) {
        if (p == null) return false;
        String gd = p.optString("gameDir", "");
        if (gd.isEmpty()) return false;
        File dir = new File(gd);
        if (!dir.isAbsolute()) dir = new File(Tools.DIR_GAME_HOME, gd);
        return isCreateProfile(dir);
    }

    /** Папка скрытой сборки Create. */
    public static File createGameDir() {
        File base = Tools.DIR_GAME_HOME == null ? null : new File(Tools.DIR_GAME_HOME);
        if (base == null) base = new File(Tools.DIR_GAME_NEW);
        return new File(base, CREATE_GAME_DIR_NAME);
    }

    /**
     * Переключить профиль запуска. Используется и установщиком Create, и
     * списком профилей в скрытых параметрах разработчика.
     */
    public static void selectProfile(Context ctx, String key) {
        if (key == null || key.isEmpty()) return;
        try {
            LauncherPreferences.DEFAULT_PREF.edit()
                    .putString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, key)
                    .apply();
            java.io.File f = new java.io.File(Tools.GAME_PROFILES_FILE);
            org.json.JSONObject root = new org.json.JSONObject();
            if (f.isFile()) {
                String s = Tools.read(f.getAbsolutePath());
                if (s != null && !s.trim().isEmpty()) root = new org.json.JSONObject(s);
            }
            root.put("selectedProfile", key);
            Tools.write(f.getAbsolutePath(), root.toString());
            LauncherProfiles.mainProfileJson = null;
        } catch (Throwable t) {
            Log.e("NewClientSetup", "selectProfile failed", t);
        }
    }

    /**
     * Реальная игровая папка выбранного профиля. Игра запускается именно с
     * {@link Tools#getGameDirPath(MinecraftProfile)}, поэтому мод и клиентский
     * бандл должны обновляться там, а не только в {@code Tools.DIR_GAME_NEW}.
     * У старых профилей gameDir мог остаться пустым/указывать на старую папку
     * PojavLauncher — в этом и была причина, почему гейт видел мод 1.4.1.
     */
    public static File gameDir(Context ctx) {
        try {
            String key = LauncherPreferences.DEFAULT_PREF.getString(
                    LauncherPreferences.PREF_KEY_CURRENT_PROFILE, PROFILE_KEY);
            if (LauncherProfiles.mainProfileJson == null
                    || LauncherProfiles.mainProfileJson.profiles == null
                    || !LauncherProfiles.mainProfileJson.profiles.containsKey(key)) {
                LauncherProfiles.mainProfileJson = null;
                LauncherProfiles.load();
            }
            MinecraftProfile p = null;
            if (LauncherProfiles.mainProfileJson != null
                    && LauncherProfiles.mainProfileJson.profiles != null) {
                p = LauncherProfiles.mainProfileJson.profiles.get(key);
                if (p == null) {
                    p = LauncherProfiles.mainProfileJson.profiles.get(PROFILE_KEY);
                }
            }
            if (p != null) {
                File dir = Tools.getGameDirPath(p);
                if (dir != null) return dir;
            }
        } catch (Throwable t) {
            Log.e("NewClientSetup", "gameDir resolution failed", t);
        }
        return Tools.DIR_GAME_NEW == null ? null : new File(Tools.DIR_GAME_NEW);
    }

    /**
     * Копирует мод из APK в реальную игровую папку, если он там отсутствует
     * или старше встроенного. Старые версионные jar'ы удаляются: если в mods
     * лежат два NewClient, Fabric может загрузить устаревший.
     */
    public static void ensureClientMod(Context ctx) {
        try {
            /* В профиль Create нельзя копировать NewClient 1.21.4: Fabric
               откажется загружать мод с другой версией Minecraft, а гейт
               клиента всё равно не должен применяться к 1.20.1. */
            if (isCreateProfileSelected(ctx)) return;
            ensureProfile(ctx);
            File gd = gameDir(ctx);
            if (gd == null) return;
            File mods = new File(gd, "mods");
            cleanupOldMods(mods);
            String installed = installedModVersion(gd);
            if (installed.isEmpty()
                    || cmpVer(installed, NewClientConfig.CLIENT_VERSION_NAME) < 0) {
                Tools.copyAssetFile(ctx, "newclient/mods/newclient-mod.jar",
                        mods.getAbsolutePath(), "newclient-mod.jar", true);
            }
            /* Сохранённый код мог остаться от старой папки/сборки. Всегда
               синхронизируем его с фактическим jar (0 — если копия не легла). */
            String actualVersion = installedModVersion(gd);
            NewClientStore.setInstalledClientCode(ctx, actualVersion.isEmpty() ? 0
                    : NewClientConfig.versionCodeOf(actualVersion));
            try {
                Tools.copyAssetFileIfDifferent(ctx,
                        "newclient/mods/baritone-api-fabric-1.13.1.jar",
                        mods.getAbsolutePath(), "baritone-api-fabric-1.13.1.jar");
            } catch (Throwable ignored) {
            }
        } catch (Throwable t) {
            Log.e("NewClientSetup", "ensureClientMod failed", t);
        }
    }

    /** Убрать старые копии мода с другими именами (newclient-1.4.1.jar и т.п.). */
    private static void cleanupOldMods(File mods) {
        if (mods == null || !mods.isDirectory()) return;
        File[] files = mods.listFiles();
        if (files == null) return;
        for (File f : files) {
            String name = f.getName().toLowerCase(java.util.Locale.ROOT);
            if (name.endsWith(".jar") && name.startsWith("newclient")
                    && !name.equals("newclient-mod.jar")) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }

    /** Версия установленного мода NewClient в реальной игровой папке или "". */
    public static String installedModVersion(Context ctx) {
        File gd = gameDir(ctx);
        return gd == null ? "" : installedModVersion(gd);
    }

    /** Код фактически установленного мода (0, если его нет). */
    public static int installedModCode(Context ctx) {
        String v = installedModVersion(ctx);
        return v.isEmpty() ? 0 : NewClientConfig.versionCodeOf(v);
    }

    private static String installedModVersion(File gameDir) {
        if (gameDir == null) return "";
        return modVersion(new File(new File(gameDir, "mods"), "newclient-mod.jar"));
    }

    /** Версия из fabric.mod.json конкретного jar'а или "". */
    private static String modVersion(File jar) {
        if (jar == null || !jar.isFile()) return "";
        try {
            java.util.zip.ZipFile z = new java.util.zip.ZipFile(jar);
            try {
                java.util.zip.ZipEntry e = z.getEntry("fabric.mod.json");
                if (e == null) return "";
                java.io.InputStream in = z.getInputStream(e);
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] b = new byte[4096];
                int n;
                while ((n = in.read(b)) > 0 && out.size() < 262144) out.write(b, 0, n);
                org.json.JSONObject o = new org.json.JSONObject(out.toString("UTF-8"));
                return o.optString("version", "");
            } finally {
                z.close();
            }
        } catch (Throwable t) {
            return "";
        }
    }

    /** Сравнение версий вида 1.4.1 > 1.4.0. Возвращает -1 / 0 / 1. */
    private static int cmpVer(String a, String b) {
        String[] pa = String.valueOf(a).split("[^0-9]+");
        String[] pb = String.valueOf(b).split("[^0-9]+");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int x = i < pa.length && !pa[i].isEmpty() ? Integer.parseInt(pa[i]) : 0;
            int y = i < pb.length && !pb[i].isEmpty() ? Integer.parseInt(pb[i]) : 0;
            if (x < y) return -1;
            if (x > y) return 1;
        }
        return 0;
    }
}