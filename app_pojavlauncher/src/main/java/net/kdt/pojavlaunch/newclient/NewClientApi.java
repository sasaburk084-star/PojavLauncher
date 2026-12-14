package net.kdt.pojavlaunch.newclient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Тонкий HTTP-клиент к воркеру NewClient. Сеть разрешена только из фоновых
 * потоков (Android кидает NetworkOnMainThreadException иначе).
 *
 * <p>Повторяет семантику api из приложения NewClient: любая операция
 * возвращает {@link JSONObject} при {@code ok:true} или бросает
 * {@link ApiException} с человекочитаемым сообщением.</p>
 */
public final class NewClientApi {

    public static class ApiException extends Exception {
        public final String code;
        public final int status;

        ApiException(String code, int status, String message) {
            super(message);
            this.code = code == null ? "" : code;
            this.status = status;
        }
    }

    private NewClientApi() {
    }

    /* ---------------------- device flow (вход по коду) ---------------------- */

    /** Начать вход: вернёт {code, poll, bot, expires_in}. */
    public static JSONObject deviceStart() throws Exception {
        return post("/api/device/start", new JSONObject());
    }

    /** Опросить статус: {status:"pending"} либо {status:"ok", token, user:{...}}. */
    public static JSONObject devicePoll(String poll) throws Exception {
        JSONObject b = new JSONObject();
        b.put("poll", poll);
        return post("/api/device/poll", b);
    }

    /* ---------------------- версия лаунчера (форс-обновление) ---------------------- */

    /** GET /api/launcher/latest?code=<текущий код лаунчера>. */
    public static JSONObject launcherLatest(int currentCode) throws Exception {
        return get("/api/launcher/latest?code=" + currentCode);
    }

    /** Fallback на старый эндпоинт APK, если /api/launcher/latest ещё не задеплоен. */
    public static JSONObject appLatest() throws Exception {
        return get("/api/app/latest");
    }

    /* ---------------------- версия КЛИЕНТА (Minecraft-бандла) ---------------------- */

    /** GET /api/client/latest?code=<код установленной клиентской сборки>. */
    public static JSONObject clientLatest(int currentCode) throws Exception {
        return get("/api/client/latest?code=" + currentCode);
    }

    /* ---------------------- аккаунты ---------------------- */

    /** Список аккаунтов/ников пользователя. */
    public static List<NewClientStore.Account> accounts(String token) throws Exception {
        JSONObject b = new JSONObject();
        b.put("webToken", token);
        JSONObject r = post("/api/accounts", b);
        List<NewClientStore.Account> out = new ArrayList<>();
        JSONArray arr = r.optJSONArray("accounts");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                NewClientStore.Account a = new NewClientStore.Account();
                a.name = o.optString("name", "");
                a.server = o.optString("server", "");
                a.password = o.optString("password", "");
                a.online = o.optBoolean("online", false);
                a.running = o.optBoolean("running", false);
                out.add(a);
            }
        }
        return out;
    }

    /** Изменить пароль/сервер конкретного аккаунта (нативный редактор). */
    public static void accountSet(String token, String name, String password, String server) throws Exception {
        JSONObject b = new JSONObject();
        b.put("webToken", token);
        b.put("name", name);
        b.put("password", password == null ? "" : password);
        b.put("server", server == null ? "" : server);
        post("/api/accounts/set", b);
    }

    /** Проверка токена/получение профиля. */
    public static JSONObject me(String token) throws Exception {
        JSONObject b = new JSONObject();
        b.put("webToken", token);
        return post("/api/me", b);
    }

    /* ---------------------- аккаунт DeepSeek ---------------------- */

    /**
     * Сохранить сессию DeepSeek на сервере (чтобы восстановить после
     * переустановки лаунчера). Все поля кладутся в тело запроса,
     * webToken — telegram-токен аккаунта NewClient.
     */
    public static JSONObject deepseekSave(String webToken, String token, String cookie, String ua,
                                          String hifDliq, String hifLeim, String ver) throws Exception {
        JSONObject b = new JSONObject();
        b.put("webToken", webToken == null ? "" : webToken);
        b.put("token", token == null ? "" : token);
        b.put("cookie", cookie == null ? "" : cookie);
        b.put("ua", ua == null ? "" : ua);
        b.put("hifDliq", hifDliq == null ? "" : hifDliq);
        b.put("hifLeim", hifLeim == null ? "" : hifLeim);
        b.put("clientVersion", ver == null ? "" : ver);
        return post("/api/deepseek/save", b);
    }

    /** Получить ранее сохранённую сессию DeepSeek. */
    public static JSONObject deepseekGet(String webToken) throws Exception {
        JSONObject b = new JSONObject();
        b.put("webToken", webToken == null ? "" : webToken);
        return post("/api/deepseek/get", b);
    }

    /** Удалить сессию DeepSeek на сервере. */
    public static JSONObject deepseekClear(String webToken) throws Exception {
        JSONObject b = new JSONObject();
        b.put("webToken", webToken == null ? "" : webToken);
        b.put("clear", true);
        return post("/api/deepseek/save", b);
    }

    /* ---------------------- низкий уровень ---------------------- */

    public static JSONObject get(String path) throws Exception {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(NewClientConfig.BASE + path).openConnection();
            c.setRequestMethod("GET");
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestProperty("accept", "application/json");
            c.setRequestProperty("user-agent", "NewClientLauncher/" + NewClientConfig.VERSION_NAME);
            return read(c);
        } finally {
            if (c != null) c.disconnect();
        }
    }

    public static JSONObject post(String path, JSONObject body) throws Exception {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(NewClientConfig.BASE + path).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setDoOutput(true);
            c.setRequestProperty("content-type", "application/json; charset=utf-8");
            c.setRequestProperty("accept", "application/json");
            c.setRequestProperty("user-agent", "NewClientLauncher/" + NewClientConfig.VERSION_NAME);
            byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(data.length);
            OutputStream os = c.getOutputStream();
            os.write(data);
            os.close();
            return read(c);
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static JSONObject read(HttpURLConnection c) throws Exception {
        int status = c.getResponseCode();
        InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
        String text = in == null ? "" : slurp(in);
        JSONObject o = null;
        if (text != null && !text.trim().isEmpty()) {
            try {
                o = new JSONObject(text);
            } catch (Throwable ignored) {
                o = null;
            }
        }
        if (o == null) {
            throw new ApiException("bad_response", status,
                    "Сервер ответил " + status + (text == null || text.isEmpty() ? "" : ": " + text));
        }
        if (status >= 400 || !o.optBoolean("ok", false)) {
            String code = o.optString("error", "http_" + status);
            throw new ApiException(code, status, human(code));
        }
        return o;
    }

    private static String slurp(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toString("UTF-8");
    }

    private static String human(String code) {
        if (code == null) return "ошибка";
        switch (code) {
            case "no_poll": return "нет кода опроса";
            case "not_found": return "код устарел или уже использован";
            case "expired": return "код истёк";
            case "banned": return "аккаунт заблокирован";
            case "restricted": return "доступ временно ограничен";
            case "maintenance": return "проект на обслуживании";
            case "no_user": return "пользователь не найден";
            case "no_active_key": return "нет активного ключа для изменения аккаунтов";
            case "bad_init_data": return "токен входа недействителен";
            case "bad_response": return "нет связи с сервером";
            default:
                if (code.contains("network")) return "нет связи с сервером";
                return code;
        }
    }
}
