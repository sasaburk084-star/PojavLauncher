package net.kdt.pojavlaunch.utils;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * NewClient: применение языка к самому Minecraft через {@code options.txt}.
 *
 * <p>Лаунчер сам не хранит «язык Minecraft» в отдельном файле — игра читает
 * ключ {@code lang} из {@code options.txt}. Здесь мы:</p>
 * <ul>
 *   <li>при первой установке принудительно ставим русский ({@link #DEFAULT_LANGUAGE});</li>
 *   <li>при каждом запуске игры пишем язык, выбранный в лаунчере
 *       ({@link #PREF_KEY_GAME_LANGUAGE}), либо, если он не задан, язык
 *       интерфейса лаунчера (force_english / системная локаль).</li>
 * </ul>
 *
 * <p>Формат значения — {@code ru_RU} (как в штатном ассете {@code options.txt}).
 * Файл перезаписывается построчно, чтобы не терять остальные настройки и не
 * дублировать ключ {@code lang}.</p>
 */
public final class GameLanguageUtils {

    /** Ключ настройки «язык игры» в общих SharedPreferences лаунчера. */
    public static final String PREF_KEY_GAME_LANGUAGE = "nc_game_language";

    /** Язык по умолчанию для NewClient-клиента. */
    public static final String DEFAULT_LANGUAGE = "ru_RU";

    /** Ключ языка в Minecraft options.txt. */
    private static final String OPTION_KEY = "lang";

    private GameLanguageUtils() {}

    /** Язык игры, выбранный в лаунчере (по умолчанию — русский). */
    public static String selectedLanguage(Context context) {
        String pref = readPref(context);
        if (pref != null && !pref.isEmpty()) return pref;
        if (LauncherPreferences.PREF_FORCE_ENGLISH) return "en_US";
        return DEFAULT_LANGUAGE;
    }

    /** Установить «русский» в {@code options.txt} при первой установке. */
    public static void applyInstallLanguage(Context context, File gameDir) {
        applyLanguage(new File(gameDir, "options.txt"), DEFAULT_LANGUAGE);
    }

    /** Применить к игре язык, выбранный в лаунчере (с учётом настройки). */
    public static void applySelectedLanguage(Context context, File gameDir) {
        applyLanguage(new File(gameDir, "options.txt"), selectedLanguage(context));
    }

    /**
     * Записать язык в конкретный {@code options.txt}, сохранив остальные строки.
     * Если файла ещё нет — он будет создан.
     */
    public static void applyLanguage(File optionsFile, String language) {
        if (optionsFile == null || language == null || language.isEmpty()) return;
        List<String> lines = new ArrayList<>();
        boolean replaced = false;
        if (optionsFile.isFile() && optionsFile.canRead()) {
            try (BufferedReader reader = new BufferedReader(new FileReader(optionsFile))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    int colon = line.indexOf(':');
                    if (colon > 0 && OPTION_KEY.equals(line.substring(0, colon))) {
                        lines.add(OPTION_KEY + ":" + language);
                        replaced = true;
                    } else {
                        lines.add(line);
                    }
                }
            } catch (IOException e) {
                return; // не трогаем файл, если не смогли прочитать
            }
        }
        if (!replaced) lines.add(OPTION_KEY + ":" + language);

        StringBuilder result = new StringBuilder();
        for (String line : lines) result.append(line).append('\n');
        try {
            FileUtils.ensureParentDirectory(optionsFile);
            Tools.write(optionsFile.getAbsolutePath(), result.toString());
        } catch (IOException ignored) {
            // Настройки не критичны для запуска — молча пропускаем.
        }
    }

    private static String readPref(Context context) {
        if (context == null) return null;
        try {
            SharedPreferences pref = LauncherPreferences.DEFAULT_PREF != null
                    ? LauncherPreferences.DEFAULT_PREF
                    : PreferenceManager.getDefaultSharedPreferences(context);
            return pref.getString(PREF_KEY_GAME_LANGUAGE, null);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
