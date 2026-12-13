package net.kdt.pojavlaunch.newclient;

import android.content.Context;
import android.content.SharedPreferences;

import net.kdt.pojavlaunch.R;

import java.util.Locale;

/**
 * Выбор языка лаунчера.
 *
 * <p>Хранит код языка в тех же SharedPreferences, что и {@link NewClientConfig#PREFS}.
 * Значение {@link #SYSTEM} ("") означает «как в системе».</p>
 *
 * <p>Код языка одновременно:</p>
 * <ul>
 *   <li>применяется к интерфейсу лаунчера (через {@code LocaleUtils});</li>
 *   <li>передаётся в Minecraft как {@code -Duser.language};</li>
 *   <li>пишется в {@code options.txt} ключом {@code lang} (см. {@link #mcLang}).</li>
 * </ul>
 */
public final class NcLanguage {
    private NcLanguage() {}

    private static final String KEY = "nc_language";
    /** «Как в системе». */
    public static final String SYSTEM = "";

    /** Код Java-локали, нативное название, локаль Minecraft. */
    private static final String[][] ENTRIES = {
            {"", "Как в системе", null},
            {"en", "English", "en_us"},
            {"ru", "Русский", "ru_ru"},
            {"uk", "Українська", "uk_ua"},
            {"be", "Беларуская", "be_by"},
            {"kk", "Қазақша", "kk_kz"},
            {"de", "Deutsch", "de_de"},
            {"fr", "Français", "fr_fr"},
            {"es", "Español", "es_es"},
            {"pt", "Português", "pt_br"},
            {"it", "Italiano", "it_it"},
            {"pl", "Polski", "pl_pl"},
            {"nl", "Nederlands", "nl_nl"},
            {"sv", "Svenska", "sv_se"},
            {"cs", "Čeština", "cs_cz"},
            {"tr", "Türkçe", "tr_tr"},
            {"ar", "العربية", "ar_sa"},
            {"fa", "فارسی", "fa_ir"},
            {"hi", "हिन्दी", "hi_in"},
            {"ja", "日本語", "ja_jp"},
            {"ko", "한국어", "ko_kr"},
            {"zh", "中文", "zh_cn"},
            {"vi", "Tiếng Việt", "vi_vn"},
            {"id", "Bahasa Indonesia", "id_id"},
            {"th", "ไทย", "th_th"},
            {"ro", "Română", "ro_ro"},
            {"hu", "Magyar", "hu_hu"},
            {"el", "Ελληνικά", "el_gr"},
    };

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(NewClientConfig.PREFS, Context.MODE_PRIVATE);
    }

    /** Выбранный код ("", "ru", "en", …). */
    public static String get(Context c) {
        String v = prefs(c).getString(KEY, SYSTEM);
        return v == null ? SYSTEM : v;
    }

    public static void set(Context c, String code) {
        prefs(c).edit().putString(KEY, code == null ? SYSTEM : code).apply();
    }

    /** Язык выбран явно (не «как в системе»). */
    public static boolean isSet(Context c) {
        return !get(c).isEmpty();
    }

    /** Локаль для Java/Android или {@code null}, если выбран «как в системе». */
    public static Locale toLocale(Context c) {
        String code = get(c);
        if (code.isEmpty()) return null;
        return new Locale(code);
    }

    /** Код для {@code -Duser.language} (например "ru") или {@code null}. */
    public static String javaLang(Context c) {
        String code = get(c);
        return code.isEmpty() ? null : code;
    }

    /** Локаль Minecraft (например "ru_ru") или {@code null}. */
    public static String mcLang(Context c) {
        return mcLang(get(c));
    }

    public static String mcLang(String code) {
        if (code == null || code.isEmpty()) return null;
        for (String[] e : ENTRIES) {
            if (e[0].equals(code)) return e[2];
        }
        return null;
    }

    public static String[] codes() {
        String[] out = new String[ENTRIES.length];
        for (int i = 0; i < ENTRIES.length; i++) out[i] = ENTRIES[i][0];
        return out;
    }

    public static String[] labels(Context c) {
        String[] out = new String[ENTRIES.length];
        for (int i = 0; i < ENTRIES.length; i++) {
            out[i] = i == 0 ? c.getString(R.string.nc_language_system) : ENTRIES[i][1];
        }
        return out;
    }

    /** Индекс записи в списке для кода. */
    public static int indexOf(String code) {
        if (code == null) return 0;
        for (int i = 0; i < ENTRIES.length; i++) {
            if (ENTRIES[i][0].equals(code)) return i;
        }
        return 0;
    }

    /** Человекочитаемое название выбранного языка. */
    public static String label(Context c, String code) {
        return labels(c)[indexOf(code)];
    }

    /** Короткая метка для верхнего бара: "AUTO" или "RU". */
    public static String shortLabel(Context c) {
        String code = get(c);
        return code.isEmpty() ? "AUTO" : code.toUpperCase(Locale.ROOT);
    }
}
