package net.kdt.pojavlaunch;

import android.content.Context;
import android.util.Log;

import net.kdt.pojavlaunch.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.utils.GameLanguageUtils;

import java.io.File;
import java.io.IOException;

/** First-run setup for the NewClient launcher: profile, Fabric, mods, defaults. */
public final class NewClientSetup {
    public static final String PROFILE_KEY = "b6f2b1a8-7c1e-4f3a-9d2e-5a4c8e7f1b20";
    /** Базовая версия Minecraft, на которой стоит клиент. */
    public static final String BASE_VERSION_ID = "1.21.4";
    public static final String FABRIC_VERSION_ID = "fabric-loader-0.20.1-" + BASE_VERSION_ID;
    public static final String LAUNCHER_URL = "https://newclient-api.gggazsell.workers.dev/app/update";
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
            Tools.copyAssetFileIfDifferent(ctx, "newclient/mods/newclient-mod.jar",
                    Tools.DIR_GAME_NEW + "/mods", "newclient-mod.jar");
            Tools.copyAssetFileIfDifferent(ctx, "newclient/mods/baritone-api-fabric-1.13.1.jar",
                    Tools.DIR_GAME_NEW + "/mods", "baritone-api-fabric-1.13.1.jar");
        } catch (IOException e) {
            Log.e("NewClientSetup", "Failed to install NewClient assets", e);
        }
        try {
            /* Автонастройка языка: при установке ставим русский. При последующих
               запусках язык управляется настройкой лаунчера (see GameLanguageUtils). */
            GameLanguageUtils.applyInstallLanguage(ctx, new File(Tools.DIR_GAME_NEW));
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
            /* Одноразово чиним «резаные» настройки графики, если они были нашими
               (уменьшенная дальность/симуляция). Пользовательские не трогаем. */
            java.io.File opt = new java.io.File(new java.io.File(Tools.DIR_GAME_NEW), "options.txt");
            if (opt.isFile()) {
                String oc = Tools.read(opt.getAbsolutePath());
                if (oc != null && oc.contains("entityDistanceScaling:0.5")) {
                    Tools.copyAssetFile(ctx, "options.txt", Tools.DIR_GAME_NEW, "options.txt", true);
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
    }
}