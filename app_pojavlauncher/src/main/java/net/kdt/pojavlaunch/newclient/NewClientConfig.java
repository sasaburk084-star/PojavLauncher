package net.kdt.pojavlaunch.newclient;

/**
 * Константы интеграции NewClient внутри лаунчера.
 *
 * <p>ВАЖНО: {@link #BASE} и {@link #BOT} должны совпадать с
 * {@code net.kdt.pojavlaunch.NewClientSetup} и с настройками воркера
 * ({@code BOT_USERNAME} / домен воркера).</p>
 *
 * <p>{@link #VERSION_CODE}/{@link #VERSION_NAME} — это собственная версия
 * лаунчера для механизма принудительного обновления. Их НЕЛЬЗЯ путать с
 * {@code BuildConfig.VERSION_CODE} из build.gradle (тот зависит от даты/CI).
 * При выпуске новой сборки эти два числа поднимаются вручную вместе с
 * публикацией на воркере (см. worker/release_workflow.md).</p>
 */
public final class NewClientConfig {

    /** Хост API NewClient. */
    public static final String BASE = "https://newclient-api.gggazsell.workers.dev";
    /** Единственный хост, с которого лаунчер что-либо скачивает. */
    public static final String HOST = "newclient-api.gggazsell.workers.dev";
    /** Telegram-бот без @. Ссылка: https://t.me/<BOT>?start=login_CODE */
    public static final String BOT = "NEWERCLIENTI_BOT";
    /** Мини-приложение (редактор аккаунтов) — открывается web_app кнопкой в боте. */
    public static final String MINIAPP_URL = BASE + "/app";

    /** Имя SharedPreferences для всей интеграции. */
    public static final String PREFS = "nc_launcher";

    /**
     * Версия лаунчера для форс-обновления (semver, «1.2.3»).
     * Публикуемое на воркере значение должно быть НЕ МЕНЬШЕ этого,
     * иначе лаунчер предложит пользователю обновление.
     */
    public static final String VERSION_NAME = "1.0.0";
    /** major*10000 + minor*100 + patch. Должно совпадать с VERSION_NAME. */
    public static final int VERSION_CODE = 10000;

    /**
     * Версия КЛИЕНТСКОЙ сборки (Minecraft-бандла: Fabric-версия + моды
     * NewClient/Baritone), встроенной в этот APK. Это НЕ версия лаунчера.
     * Поднимается вручную вместе с публикацией новой сборки на воркере; если
     * сервер отдаёт код больше — лаунчер обязан обновить клиент.
     */
    public static final String CLIENT_VERSION_NAME = "1.0.0";
    /** major*10000 + minor*100 + patch. Должно совпадать с CLIENT_VERSION_NAME. */
    public static final int CLIENT_VERSION_CODE = 10000;

    /** Канал уведомления сервиса входа. */
    public static final String LOGIN_CHANNEL = "nc_login";
    public static final int NOTIF_WAIT = 42;
    public static final int NOTIF_DONE = 43;

    /** Канал уведомления терминального флоу (подключение + установка). */
    public static final String FLOW_CHANNEL = "nc_flow";
    public static final int NOTIF_FLOW = 44;
    public static final int NOTIF_FLOW_DONE = 45;

    /** Код запроса установки APK (REQUEST_INSTALL_PACKAGES). */
    public static final int REQUEST_INSTALL = 7021;

    private NewClientConfig() {
    }

    /** Преобразование «1.2.3» → 10203 (как verCode() на воркере). */
    public static int versionCodeOf(String version) {
        if (version == null) return 0;
        String v = version.replaceAll("^[vV]", "");
        String[] p = v.split("[.\\-+ ]");
        int major = 0, minor = 0, patch = 0;
        try { if (p.length > 0) major = Integer.parseInt(p[0]); } catch (Throwable ignored) {}
        try { if (p.length > 1) minor = Integer.parseInt(p[1]); } catch (Throwable ignored) {}
        try { if (p.length > 2) patch = Integer.parseInt(p[2]); } catch (Throwable ignored) {}
        return major * 10000 + minor * 100 + patch;
    }

    /** -1 / 0 / 1 — сравнение двух semver-строк. */
    public static int compareVersion(String a, String b) {
        int x = versionCodeOf(a), y = versionCodeOf(b);
        return Integer.compare(x, y);
    }
}
