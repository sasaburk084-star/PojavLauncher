package net.kdt.pojavlaunch.newclient;

import android.content.Context;
import android.util.Log;

import net.kdt.pojavlaunch.Tools;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Мост «лаунчер → игра».
 *
 * <p>Записывает в игровую папку данные менеджера аккаунтов лаунчера и токен,
 * чтобы клиентский мод подхватил список ников, выбрал активный и авторизовался
 * БЕЗ ключа (только по тарифу).</p>
 *
 * <pre>
 *   &lt;gameDir&gt;/config/newclient/accounts.json  — {"selected":i,"loggedOut":false,"accounts":[{name,password,server}]}
 *   &lt;gameDir&gt;/config/newclient/launcher.json  — {"token":"…","user":{…},"active":"<ник>","ts":…}
 * </pre>
 */
public final class GameAccountBridge {

    private GameAccountBridge() {}

    /** Записать данные аккаунтов/токена в игровую папку прямо перед запуском игры. */
    public static void write(Context ctx) {
        try {
            List<NewClientStore.Account> list = NewClientStore.visibleAccounts(ctx);
            String active = NewClientStore.activeAccount(ctx);
            boolean loggedOut = active == null || active.trim().isEmpty();
            int selected = -1;

            StringBuilder accounts = new StringBuilder("[");
            for (int i = 0; i < list.size(); i++) {
                NewClientStore.Account a = list.get(i);
                if (!loggedOut && active.equalsIgnoreCase(a.name)) selected = i;
                if (i > 0) accounts.append(',');
                accounts.append("{\"name\":").append(q(a.name))
                        .append(",\"password\":").append(q(a.password))
                        .append(",\"server\":").append(q(a.server)).append('}');
            }
            accounts.append(']');
            if (selected < 0 && !list.isEmpty()) selected = 0;

            File dir = new File(new File(Tools.DIR_GAME_NEW, "config"), "newclient");
            if (!dir.exists()) dir.mkdirs();

            String accountsJson = "{\"selected\":" + selected
                    + ",\"loggedOut\":" + loggedOut
                    + ",\"accounts\":" + accounts + "}";
            writeFile(new File(dir, "accounts.json"), accountsJson);

            String launcherJson = "{\"token\":" + q(NewClientStore.token(ctx))
                    + ",\"user\":{\"id\":" + NewClientStore.userId(ctx)
                    + ",\"username\":" + q(NewClientStore.username(ctx)) + "}"
                    + ",\"active\":" + q(active)
                    + ",\"ts\":" + System.currentTimeMillis() + "}";
            writeFile(new File(dir, "launcher.json"), launcherJson);
            writeLicense(ctx, dir);
            writeDeepSeek(ctx, dir);
        } catch (Throwable t) {
            Log.w("NewClientBridge", "account bridge failed", t);
        }
    }

    /** Файл для мода: сессия DeepSeek (или удаление файла, если не подключён). */
    private static void writeDeepSeek(Context ctx, File dir) {
        try {
            File f = new File(dir, "deepseek.json");
            if (!NewClientStore.isDeepSeekLinked(ctx)) {
                if (f.exists()) f.delete();
                return;
            }
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("token", NewClientStore.DeepSeekToken(ctx));
            o.put("cookie", NewClientStore.DeepSeekCookie(ctx));
            o.put("ua", NewClientStore.DeepSeekUserAgent(ctx));
            o.put("hifDliq", NewClientStore.DeepSeekHifDliq(ctx));
            o.put("hifLeim", NewClientStore.DeepSeekHifLeim(ctx));
            o.put("clientVersion", NewClientStore.DeepSeekClientVersion(ctx));
            writeFile(f, o.toString());
        } catch (Throwable t) {
            Log.w("NewClientBridge", "deepseek.json", t);
        }
    }

    /** Прокидываем токен входа (и ключ для старых сборок) в license.json:
     *  мод входит по токену лаунчера, ключи пользователю не нужны. */
    private static void writeLicense(Context ctx, File dir) {
        String key = NewClientStore.activeKey(ctx);
        String token = NewClientStore.token(ctx);
        if ((key == null || key.isEmpty()) && (token == null || token.isEmpty())) return;
        try {
            File f = new File(dir, "license.json");
            org.json.JSONObject o = new org.json.JSONObject();
            if (f.isFile()) {
                try {
                    byte[] buf = new byte[(int) f.length()];
                    try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                        int off = 0, r;
                        while (off < buf.length && (r = in.read(buf, off, buf.length - off)) > 0) off += r;
                    }
                    o = new org.json.JSONObject(new String(buf, StandardCharsets.UTF_8));
                } catch (Throwable ignored) { /* перезапишем */ }
            }
            if (key != null && !key.isEmpty()) o.put("key", key);
            else o.remove("key");
            if (token != null && !token.isEmpty()) o.put("token", token);
            else o.remove("token");
            writeFile(f, o.toString());
        } catch (Throwable t) {
            Log.w("NewClientBridge", "license.json", t);
        }
    }

    private static String q(String s) {
        if (s == null) return "\"\"";
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        return b.append('"').toString();
    }

    private static void writeFile(File f, String content) {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        } catch (Throwable t) {
            Log.w("NewClientBridge", "write " + f.getName(), t);
        }
    }
}
