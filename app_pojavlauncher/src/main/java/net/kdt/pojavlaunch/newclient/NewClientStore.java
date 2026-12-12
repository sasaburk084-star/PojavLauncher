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
                .apply();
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
}
