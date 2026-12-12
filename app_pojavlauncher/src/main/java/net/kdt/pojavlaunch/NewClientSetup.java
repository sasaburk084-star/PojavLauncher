package net.kdt.pojavlaunch;

import android.content.Context;
import android.util.Log;

import net.kdt.pojavlaunch.prefs.LauncherPreferences;

import java.io.IOException;

/** First-run setup for the NewClient launcher: profile, Fabric, mods, defaults. */
public final class NewClientSetup {
    public static final String PROFILE_KEY = "b6f2b1a8-7c1e-4f3a-9d2e-5a4c8e7f1b20";
    public static final String FABRIC_VERSION_ID = "fabric-loader-0.20.1-1.21.4";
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
            Tools.copyAssetFile(ctx, "newclient/mods/newclient-mod.jar",
                    Tools.DIR_GAME_NEW + "/mods", "newclient-mod.jar", true);
            Tools.copyAssetFile(ctx, "newclient/mods/baritone-api-fabric-1.13.1.jar",
                    Tools.DIR_GAME_NEW + "/mods", "baritone-api-fabric-1.13.1.jar", true);
        } catch (IOException e) {
            Log.e("NewClientSetup", "Failed to install NewClient assets", e);
        }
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
            String cur = LauncherPreferences.DEFAULT_PREF.getString(
                    LauncherPreferences.PREF_KEY_CURRENT_PROFILE, "");
            if (cur == null || cur.isEmpty()) {
                LauncherPreferences.DEFAULT_PREF.edit()
                        .putString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, PROFILE_KEY)
                        .apply();
            }
        } catch (Exception ignored) { /* prefs not ready */ }
    }
}