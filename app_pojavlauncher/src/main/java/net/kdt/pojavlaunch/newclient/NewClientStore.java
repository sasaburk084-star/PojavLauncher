package net.kdt.pojavlaunch.newclient;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Состояние интеграции NewClient в лаунчере.
 *
 * <ul>
 *   <li>web-токен Telegram-аккаунта (шифруется AndroidKeyStore);</li>
 *   <li>кэш списка аккаунтов/ников (имя + сервер) для мгновенной отрисовки;</li>
 *   <li>незавершённый вход по коду (code/poll/bot/expires);</li>
 *   <li>кэш последней проверки обновления.</li>
 * </ul>
 *
 * <p>Это НЕ Minecraft-аккаунт. Microsoft/оффлайн аккаунт живёт в
 * {@code mcAccountSpinner} (net.kdt.pojavlaunch), и эти хранилища не пересекаются.</p>
 */
public final class NewClientStore {

    private NewClientStore() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(NewClientConfig.PREFS, Context.MODE_PRIVATE);
    }

    /* ---------------------- подключённый аккаунт ---------------------- */

    public static boolean isLinked(Context c) {
        return !token(c).isEmpty();
    }

    /** Расшифрованный web-токен (пустая строка — не подключён). */
    public static String token(Context c) {
        return NewClientSecureStore.decrypt(prefs(c).getString("token_enc", ""));
    }

    public static void setToken(Context c, String token) {
        prefs(c).edit().putString("token_enc",
                NewClientSecureStore.encrypt(token == null ? "" : token)).apply();
    }

    /** Активный ключ-тариф пользователя (чтобы клиент входил без ручного ввода ключа). */
    public static String activeKey(Context c) {
        return NewClientSecureStore.decrypt(prefs(c).getString("active_key_enc", ""));
    }

    public static void setActiveKey(Context c, String key) {
        prefs(c).edit().putString("active_key_enc",
                NewClientSecureStore.encrypt(key == null ? "" : key)).apply();
    }

    public static long userId(Context c) {
        return prefs(c).getLong("user_id", 0L);
    }

    public static String username(Context c) {
        return prefs(c).getString("user_username", "");
    }

    public static String name(Context c) {
        return prefs(c).getString("user_name", "");
    }

    public static boolean admin(Context c) {
        return prefs(c).getBoolean("user_admin", false);
    }

    /** Сохранить подключённый Telegram-аккаунт. */
    public static void saveUser(Context c, long id, String username, String name, boolean admin, String token) {
        prefs(c).edit()
                .putLong("user_id", id)
                .putString("user_username", username == null ? "" : username)
                .putString("user_name", name == null ? "" : name)
                .putBoolean("user_admin", admin)
                .putString("token_enc", NewClientSecureStore.encrypt(token == null ? "" : token))
                .apply();
    }

    public static String userTitle(Context c) {
        String u = username(c);
        if (!u.isEmpty()) return "@" + u;
        long id = userId(c);
        return id != 0L ? ("id " + id) : "Telegram";
    }

    /** Полная отвязка. Minecraft-аккаунт при этом не трогается. */
    public static void clear(Context c) {
        prefs(c).edit()
                .remove("token_enc")
                .remove("user_id")
                .remove("user_username")
                .remove("user_name")
                .remove("user_admin")
                .remove("accounts_enc")
                .remove("active_account")
                .remove("hidden_accounts")
                .remove("ds_token_enc")
                .remove("ds_cookie_enc")
                .remove("ds_ua_enc")
                .remove("ds_hifdliq_enc")
                .remove("ds_hifleim_enc")
                .remove("ds_ver_enc")
                .remove("ds_linked")
                .apply();
    }

    /* ---------------------- аккаунт DeepSeek (для мода) ---------------------- */

    /**
     * Подключён ли аккаунт DeepSeek. Это отдельная от Telegram
     * авторизация: сессия берётся из WebView-логина и прокидывается
     * клиентскому моду через {@code config/newclient/deepseek.json}.
     */
    public static boolean isDeepSeekLinked(Context c) {
        return prefs(c).getBoolean("ds_linked", false) && !DeepSeekToken(c).isEmpty();
    }

    /** Bearer-токен DeepSeek (пустая строка — не подключён). */
    public static String DeepSeekToken(Context c) {
        return NewClientSecureStore.decrypt(prefs(c).getString("ds_token_enc", ""));
    }

    public static void setDeepSeekToken(Context c, String v) {
        prefs(c).edit()
                .putString("ds_token_enc", NewClientSecureStore.encrypt(nz(v)))
                .putBoolean("ds_linked", v != null && !v.isEmpty())
                .apply();
    }

    /** Cookie-строка сессии chat.deepseek.com. */
    public static String DeepSeekCookie(Context c) {
        return NewClientSecureStore.decrypt(prefs(c).getString("ds_cookie_enc", ""));
    }

    public static void setDeepSeekCookie(Context c, String v) {
        prefs(c).edit().putString("ds_cookie_enc", NewClientSecureStore.encrypt(nz(v))).apply();
    }

    /** User-Agent, с которым получена сессия. */
    public static String DeepSeekUserAgent(Context c) {
        return NewClientSecureStore.decrypt(prefs(c).getString("ds_ua_enc", ""));
    }

    public static void setDeepSeekUserAgent(Context c, String v) {
        prefs(c).edit().putString("ds_ua_enc", NewClientSecureStore.encrypt(nz(v))).apply();
    }

    /** Заголовок x-hif-dliq из запросов веб-клиента. */
    public static String DeepSeekHifDliq(Context c) {
        return NewClientSecureStore.decrypt(prefs(c).getString("ds_hifdliq_enc", ""));
    }

    public static void setDeepSeekHifDliq(Context c, String v) {
        prefs(c).edit().putString("ds_hifdliq_enc", NewClientSecureStore.encrypt(nz(v))).apply();
    }

    /** Заголовок x-hif-leim из запросов веб-клиента. */
    public static String DeepSeekHifLeim(Context c) {
        return NewClientSecureStore.decrypt(prefs(c).getString("ds_hifleim_enc", ""));
    }

    public static void setDeepSeekHifLeim(Context c, String v) {
        prefs(c).edit().putString("ds_hifleim_enc", NewClientSecureStore.encrypt(nz(v))).apply();
    }

    /** Заголовок x-client-version из запросов веб-клиента. */
    public static String DeepSeekClientVersion(Context c) {
        return NewClientSecureStore.decrypt(prefs(c).getString("ds_ver_enc", ""));
    }

    public static void setDeepSeekClientVersion(Context c, String v) {
        prefs(c).edit().putString("ds_ver_enc", NewClientSecureStore.encrypt(nz(v))).apply();
    }

    /** Сохранить всю сессию DeepSeek сразу (WebView-логин). */
    public static void saveDeepSeek(Context c, String token, String cookie, String ua,
                                    String hifDliq, String hifLeim, String ver) {
        prefs(c).edit()
                .putString("ds_token_enc", NewClientSecureStore.encrypt(nz(token)))
                .putString("ds_cookie_enc", NewClientSecureStore.encrypt(nz(cookie)))
                .putString("ds_ua_enc", NewClientSecureStore.encrypt(nz(ua)))
                .putString("ds_hifdliq_enc", NewClientSecureStore.encrypt(nz(hifDliq)))
                .putString("ds_hifleim_enc", NewClientSecureStore.encrypt(nz(hifLeim)))
                .putString("ds_ver_enc", NewClientSecureStore.encrypt(nz(ver)))
                .putBoolean("ds_linked", token != null && !token.isEmpty())
                .apply();
    }

    /** Отвязать только аккаунт DeepSeek (Telegram/Minecraft не трогаются). */
    public static void clearDeepSeek(Context c) {
        prefs(c).edit()
                .remove("ds_token_enc")
                .remove("ds_cookie_enc")
                .remove("ds_ua_enc")
                .remove("ds_hifdliq_enc")
                .remove("ds_hifleim_enc")
                .remove("ds_ver_enc")
                .remove("ds_linked")
                .apply();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    /* ---------------------- активный / скрытые ники ---------------------- */

    /** Ник, выбранный как активный в менеджере аккаунтов. */
    public static String activeAccount(Context c) {
        return prefs(c).getString("active_account", "");
    }

    public static void setActiveAccount(Context c, String name) {
        prefs(c).edit().putString("active_account", name == null ? "" : name).apply();
    }

    private static java.util.Set<String> hiddenAccounts(Context c) {
        java.util.Set<String> s = prefs(c).getStringSet("hidden_accounts", null);
        return s == null ? new java.util.HashSet<>() : new java.util.HashSet<>(s);
    }

    public static boolean isHidden(Context c, String name) {
        return name != null && hiddenAccounts(c).contains(name);
    }

    /** Скрыть ник из списка лаунчера (серверный аккаунт не трогается). */
    public static void hideAccount(Context c, String name) {
        if (name == null || name.isEmpty()) return;
        java.util.Set<String> s = hiddenAccounts(c);
        s.add(name);
        prefs(c).edit().putStringSet("hidden_accounts", s).apply();
        if (name.equals(activeAccount(c))) setActiveAccount(c, "");
    }

    public static void unhideAccount(Context c, String name) {
        java.util.Set<String> s = hiddenAccounts(c);
        if (s.remove(name)) prefs(c).edit().putStringSet("hidden_accounts", s).apply();
    }

    /** Кэш аккаунтов без скрытых ников — то, что показываем в лаунчере. */
    public static List<Account> visibleAccounts(Context c) {
        List<Account> out = new ArrayList<>();
        for (Account a : accounts(c)) {
            if (!isHidden(c, a.name)) out.add(a);
        }
        return out;
    }

    /* ---------------------- кэш списка аккаунтов ---------------------- */

    public static final class Account {
        public String name = "";
        public String server = "";
        public String password = "";
        public boolean online;
        public boolean running;

        public boolean hasPassword() {
            return password != null && !password.isEmpty();
        }
    }

    public static List<Account> accounts(Context c) {
        List<Account> out = new ArrayList<>();
        String raw = NewClientSecureStore.decrypt(prefs(c).getString("accounts_enc", ""));
        if (raw.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Account a = new Account();
                a.name = o.optString("name", "");
                a.server = o.optString("server", "");
                a.password = o.optString("password", "");
                a.online = o.optBoolean("online", false);
                a.running = o.optBoolean("running", false);
                if (!a.name.isEmpty()) out.add(a);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    public static void saveAccounts(Context c, List<Account> list) {
        try {
            JSONArray arr = new JSONArray();
            for (Account a : list) {
                JSONObject o = new JSONObject();
                o.put("name", a.name == null ? "" : a.name);
                o.put("server", a.server == null ? "" : a.server);
                o.put("password", a.password == null ? "" : a.password);
                o.put("online", a.online);
                o.put("running", a.running);
                arr.put(o);
            }
            prefs(c).edit().putString("accounts_enc",
                    NewClientSecureStore.encrypt(arr.toString())).apply();
        } catch (Throwable ignored) {
        }
    }

    /* ---------------------- незавершённый вход ---------------------- */

    public static final class Pending {
        public String code = "";
        public String poll = "";
        public String bot = "";
        public long expiresAt = 0L;

        /** Код ещё валиден (с запасом 3 секунды). */
        public boolean valid() {
            return !poll.isEmpty() && expiresAt > System.currentTimeMillis() + 3000L;
        }
    }

    public static void setPendingLogin(Context c, String code, String poll, String bot, long expiresAt) {
        prefs(c).edit()
                .putString("login_code", code == null ? "" : code)
                .putString("login_poll", poll == null ? "" : poll)
                .putString("login_bot", bot == null ? "" : bot)
                .putLong("login_expires", expiresAt)
                .apply();
    }

    public static Pending pendingLogin(Context c) {
        SharedPreferences p = prefs(c);
        Pending x = new Pending();
        x.code = p.getString("login_code", "");
        x.poll = p.getString("login_poll", "");
        x.bot = p.getString("login_bot", "");
        x.expiresAt = p.getLong("login_expires", 0L);
        return x;
    }

    public static void clearPendingLogin(Context c) {
        prefs(c).edit()
                .remove("login_code")
                .remove("login_poll")
                .remove("login_bot")
                .remove("login_expires")
                .apply();
    }

    /* ---------------------- кэш проверки обновления ---------------------- */

    public static long lastUpdateCheck(Context c) {
        return prefs(c).getLong("last_update_check", 0L);
    }

    public static void setLastUpdateCheck(Context c, long at) {
        prefs(c).edit().putLong("last_update_check", at).apply();
    }

    /** Сохранить «известную обязательную версию» — блокирует запуск офлайн. */
    public static void saveRequiredUpdate(Context c, String version, int code, String notes,
                                          String url, String sha256, boolean force) {
        prefs(c).edit()
                .putString("upd_version", version == null ? "" : version)
                .putInt("upd_code", code)
                .putString("upd_notes", notes == null ? "" : notes)
                .putString("upd_url", url == null ? "" : url)
                .putString("upd_sha256", sha256 == null ? "" : sha256)
                .putBoolean("upd_force", force)
                .apply();
    }

    public static void clearRequiredUpdate(Context c) {
        prefs(c).edit()
                .remove("upd_version").remove("upd_code").remove("upd_notes")
                .remove("upd_url").remove("upd_sha256").remove("upd_force")
                .apply();
    }

    public static boolean hasRequiredUpdate(Context c) {
        return prefs(c).getBoolean("upd_force", false)
                && prefs(c).getInt("upd_code", 0) > NewClientConfig.VERSION_CODE;
    }

    public static String updVersion(Context c) { return prefs(c).getString("upd_version", ""); }
    public static int updCode(Context c) { return prefs(c).getInt("upd_code", 0); }
    public static String updNotes(Context c) { return prefs(c).getString("upd_notes", ""); }
    public static String updUrl(Context c) { return prefs(c).getString("upd_url", ""); }
    public static String updSha256(Context c) { return prefs(c).getString("upd_sha256", ""); }

    /* --------------- обновление КЛИЕНТСКОЙ сборки (не APK) --------------- */

    /** Код установленной клиентской сборки (0 — ещё не проверяли/не копировали). */
    public static int installedClientCode(Context c) {
        /* 0, а не CLIENT_VERSION_CODE: иначе на чистой установке/после сбоя
           копирования лаунчер считает старый мод актуальным и не обновляет. */
        return prefs(c).getInt("client_code", 0);
    }

    public static void setInstalledClientCode(Context c, int code) {
        prefs(c).edit().putInt("client_code", code).apply();
    }

    /** Сохранить «известную обязательную» версию клиента. */
    public static void saveRequiredClientUpdate(Context c, String version, int code, String notes,
                                                String url, String sha1, boolean force) {
        prefs(c).edit()
                .putString("cupd_version", version == null ? "" : version)
                .putInt("cupd_code", code)
                .putString("cupd_notes", notes == null ? "" : notes)
                .putString("cupd_url", url == null ? "" : url)
                .putString("cupd_sha1", sha1 == null ? "" : sha1)
                .putBoolean("cupd_force", force)
                .apply();
    }

    public static void clearRequiredClientUpdate(Context c) {
        prefs(c).edit()
                .remove("cupd_version").remove("cupd_code").remove("cupd_notes")
                .remove("cupd_url").remove("cupd_sha1").remove("cupd_force")
                .apply();
    }

    public static boolean hasRequiredClientUpdate(Context c) {
        return prefs(c).getBoolean("cupd_force", false)
                && prefs(c).getInt("cupd_code", 0) > installedClientCode(c);
    }

    public static String cupdVersion(Context c) { return prefs(c).getString("cupd_version", ""); }
    public static int cupdCode(Context c) { return prefs(c).getInt("cupd_code", 0); }
    public static String cupdNotes(Context c) { return prefs(c).getString("cupd_notes", ""); }
    public static String cupdUrl(Context c) { return prefs(c).getString("cupd_url", ""); }
    public static String cupdSha1(Context c) { return prefs(c).getString("cupd_sha1", ""); }

    /* ---------------------- скрытый режим разработчика ---------------------- */

    /** Режим разработчика включается долгим нажатием на шестерёнку (5 секунд). */
    public static boolean isDeveloperMode(Context c) {
        return prefs(c).getBoolean("dev_mode", false);
    }

    public static void setDeveloperMode(Context c, boolean enabled) {
        prefs(c).edit().putBoolean("dev_mode", enabled).apply();
    }

    /** Установлена ли дополнительная сборка Create (отдельный профиль 1.20.1). */
    public static boolean isCreatePackInstalled(Context c) {
        return prefs(c).getBoolean("dev_create_installed", false);
    }

    public static String createPackVersion(Context c) {
        return prefs(c).getString("dev_create_version", "");
    }

    public static String createProfileKey(Context c) {
        return prefs(c).getString("dev_create_profile", "");
    }

    public static void setCreatePackInstalled(Context c, String version, String profileKey) {
        prefs(c).edit()
                .putBoolean("dev_create_installed", true)
                .putString("dev_create_version", version == null ? "" : version)
                .putString("dev_create_profile", profileKey == null ? "" : profileKey)
                .apply();
    }

    public static void clearCreatePackInstalled(Context c) {
        prefs(c).edit()
                .remove("dev_create_installed")
                .remove("dev_create_version")
                .remove("dev_create_profile")
                .apply();
    }
}
