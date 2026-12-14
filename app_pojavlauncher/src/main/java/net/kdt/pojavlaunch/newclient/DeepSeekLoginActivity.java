package net.kdt.pojavlaunch.newclient;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import net.kdt.pojavlaunch.R;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Экран подключения аккаунта DeepSeek (WebView-логин).
 *
 * <p>Пользователь входит на {@code https://chat.deepseek.com} прямо внутри
 * приложения. Лаунчер перехватывает заголовки веб-клиента
 * ({@code Authorization: Bearer}, {@code x-hif-dliq}, {@code x-hif-leim},
 * {@code x-client-version}) и читает токен из {@code localStorage}
 * ({@code userToken}). Затем сессия сохраняется локально (шифрованно) и
 * отправляется на сервер NewClient, чтобы восстановиться после
 * переустановки APK.</p>
 *
 * <p>Это отдельная авторизация — она НЕ связана с Telegram-аккаунтом
 * NewClient и Minecraft-аккаунтом. Полученные данные попадают в
 * {@code config/newclient/deepseek.json} для клиентского мода.</p>
 */
public class DeepSeekLoginActivity extends Activity {

    private static final String TAG = "NcDeepSeekLogin";
    private static final String DEEPSEEK_HOME = "https://chat.deepseek.com";
    private static final String DEEPSEEK_HOST = "chat.deepseek.com";
    private static final String COOKIE_URL = "https://chat.deepseek.com/api/v0/chat/completion";
    private static final String WEB_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";

    private final Handler main = new Handler(Looper.getMainLooper());
    /** Собранные заголовки веб-клиента (lower-case keys). */
    private final Map<String, String> captured = new ConcurrentHashMap<>();

    private WebView web;
    private TextView statusView;
    private Button actionButton;
    private ProgressBar progressBar;

    private volatile boolean finished = false;
    private boolean checking = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_nc_deepseek);
        statusView = findViewById(R.id.nc_deepseek_status);
        actionButton = findViewById(R.id.nc_deepseek_action);
        progressBar = findViewById(R.id.nc_deepseek_progress);
        Button cancelButton = findViewById(R.id.nc_deepseek_cancel);
        if (actionButton != null) actionButton.setOnClickListener(v -> readToken(true));
        if (cancelButton != null) cancelButton.setOnClickListener(v -> finish());
        if (NewClientStore.isDeepSeekLinked(this)) {
            setStatus(getString(R.string.nc_deepseek_connected), 0xFF5EEAD4);
        } else {
            setStatus(getString(R.string.nc_deepseek_status_wait), 0xFF93A6A3);
        }
        setupWebView(savedInstanceState);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWebView(Bundle savedState) {
        captured.clear();
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);

        web = findViewById(R.id.nc_deepseek_webview);
        if (web == null) return;
        web.setBackgroundColor(0xFF0A0E17);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUserAgentString(WEB_USER_AGENT);
        s.setLoadsImagesAutomatically(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSaveFormData(true);
        if (Build.VERSION.SDK_INT >= 33) {
            s.setAlgorithmicDarkeningAllowed(true);
        } else if (Build.VERSION.SDK_INT >= 29) {
            s.setForceDark(WebSettings.FORCE_DARK_ON);
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                if (progressBar != null) progressBar.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (progressBar != null) progressBar.setVisibility(View.GONE);
                if (finished) return;
                /* После каждой навигации пробуем найти вход автоматически. */
                main.postDelayed(() -> {
                    if (!finished && !checking) readToken(false);
                }, 600);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (request == null || !request.isForMainFrame()) return false;
                Uri uri = request.getUrl();
                if (uri == null) return false;
                String scheme = uri.getScheme();
                if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
                    return false;
                }
                try {
                    startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, uri));
                } catch (Throwable ignored) {
                }
                return true;
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                capture(request);
                return null;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (progressBar != null) progressBar.setProgress(newProgress);
            }
        });

        if (savedState != null && web.restoreState(savedState) != null) {
            /* состояние восстановлено */
        } else {
            web.loadUrl(DEEPSEEK_HOME);
        }
    }

    /* ---------------------- перехват заголовков ---------------------- */

    private void capture(WebResourceRequest request) {
        if (request == null) return;
        try {
            Uri uri = request.getUrl();
            if (uri == null) return;
            String host = uri.getHost();
            if (host == null) return;
            if (!host.equals(DEEPSEEK_HOST) && !host.endsWith(".deepseek.com")) return;
            Map<String, String> hs = request.getRequestHeaders();
            if (hs == null) return;
            for (Map.Entry<String, String> e : hs.entrySet()) {
                if (e.getKey() == null || e.getValue() == null) continue;
                String key = e.getKey().toLowerCase();
                String val = e.getValue();
                if (val.isEmpty() || val.length() > 4096) continue;
                if (key.equals("authorization")) {
                    String v = val.trim();
                    if (v.regionMatches(true, 0, "Bearer ", 0, 7) && v.length() > 24) {
                        captured.put("authorization", v.substring(7).trim());
                    } else {
                        captured.put("authorization", v);
                    }
                } else if (key.equals("x-hif-dliq") || key.equals("x-hif-leim")
                        || key.equals("x-client-version") || key.equals("user-agent")) {
                    captured.put(key, val);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /* ------------------------- чтение сессии ------------------------- */

    private void readToken(boolean manual) {
        if (finished || web == null) return;
        String currentUrl = web.getUrl();
        Uri current = currentUrl == null ? null : Uri.parse(currentUrl);
        String host = current == null ? null : current.getHost();
        if (host == null || !host.equals(DEEPSEEK_HOST)) {
            if (manual) setStatus(getString(R.string.nc_deepseek_not_found), 0xFFFFB86B);
            return;
        }
        if (manual && checking) return;
        if (manual) {
            checking = true;
            if (actionButton != null) actionButton.setEnabled(false);
            setStatus(getString(R.string.nc_deepseek_checking), 0xFF23E0D0);
        }

        final String js = "(function(){try{"
                + "if(location.hostname!=='" + DEEPSEEK_HOST + "')return '';"
                + "var names=['userToken','user_token'];"
                + "for(var i=0;i<names.length;i++){var v=localStorage.getItem(names[i]);"
                + "if(v&&v.length>20)return v;}"
                + "try{var st=sessionStorage.getItem('userToken');if(st&&st.length>20)return st;}catch(e){}"
                + "}catch(e){}return '';})()";

        web.evaluateJavascript(js, value -> {
            if (finished) return;
            String token = normalizeToken(parseJsString(value));
            if (token.length() < 20) {
                /* localStorage может быть пуст — проверим перехваченный Bearer. */
                token = normalizeToken(captured.get("authorization"));
            }
            String cookies = CookieManager.getInstance().getCookie(COOKIE_URL);
            if (cookies == null || cookies.trim().isEmpty()) {
                cookies = CookieManager.getInstance().getCookie(DEEPSEEK_HOME);
            }
            if (cookies == null) cookies = "";

            if (token.length() < 20) {
                checking = false;
                if (actionButton != null) actionButton.setEnabled(true);
                if (manual) setStatus(getString(R.string.nc_deepseek_not_found), 0xFFFFB86B);
                return;
            }
            completeLogin(token, cookies);
        });
    }

    private void completeLogin(String token, String cookies) {
        if (finished) return;
        finished = true;
        checking = false;

        String ua = captured.get("user-agent");
        if (ua == null || ua.isEmpty()) {
            ua = web == null ? WEB_USER_AGENT : web.getSettings().getUserAgentString();
        }
        String hifDliq = captured.get("x-hif-dliq");
        String hifLeim = captured.get("x-hif-leim");
        String ver = captured.get("x-client-version");
        if (hifDliq == null) hifDliq = "";
        if (hifLeim == null) hifLeim = "";
        if (ver == null) ver = "";

        /* 1) локально и зашифрованно */
        NewClientStore.saveDeepSeek(this, token, cookies, ua, hifDliq, hifLeim, ver);

        /* 2) на сервер — чтобы восстановить после переустановки. */
        final String webToken = NewClientStore.token(this);
        final String fToken = token, fCookie = cookies, fUa = ua;
        final String fDliq = hifDliq, fLeim = hifLeim, fVer = ver;
        if (webToken != null && !webToken.isEmpty()) {
            new Thread(() -> {
                try {
                    NewClientApi.deepseekSave(webToken, fToken, fCookie, fUa, fDliq, fLeim, fVer);
                } catch (Throwable t) {
                    /* сеть не критична: локальная копия уже сохранена */
                    Log.w(TAG, "deepseek save failed", t);
                }
            }, "nc-deepseek-save").start();
        }

        setStatus(getString(R.string.nc_deepseek_connected), 0xFF5EEAD4);
        if (actionButton != null) {
            actionButton.setEnabled(false);
            actionButton.setText(R.string.nc_deepseek_done);
        }
        Toast.makeText(this, R.string.nc_deepseek_connected_toast, Toast.LENGTH_LONG).show();
        setResult(RESULT_OK);
        main.postDelayed(this::finish, 450);
    }

    /* ----------------------------- utils ----------------------------- */

    private static String parseJsString(String value) {
        if (value == null) return "";
        try {
            JSONArray a = new JSONArray("[" + value + "]");
            Object o = a.get(0);
            if (o == JSONObject.NULL) return "";
            return String.valueOf(o);
        } catch (Throwable t) {
            return value.replace("\"", "").trim();
        }
    }

    private static String normalizeToken(String raw) {
        if (raw == null) return "";
        String t = raw.trim();
        if (t.startsWith("\"") && t.endsWith("\"") && t.length() > 1) {
            t = t.substring(1, t.length() - 1);
        }
        if (t.regionMatches(true, 0, "Bearer ", 0, 7)) t = t.substring(7).trim();
        if (t.startsWith("{")) {
            try {
                JSONObject o = new JSONObject(t);
                String v = o.optString("token", "");
                if (v.isEmpty()) v = o.optString("value", "");
                if (v.isEmpty()) v = o.optString("access_token", "");
                if (v.isEmpty()) v = o.optString("tokenValue", "");
                if (!v.isEmpty()) t = v;
            } catch (Throwable ignored) {
            }
        }
        return t.trim();
    }

    private void setStatus(String text, int color) {
        if (statusView == null) return;
        statusView.setText(text);
        statusView.setTextColor(color);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        if (web != null) web.saveState(outState);
        super.onSaveInstanceState(outState);
    }

    @Override
    public void onBackPressed() {
        finish();
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (web != null) {
            try {
                web.stopLoading();
                web.destroy();
            } catch (Throwable ignored) {
            }
            web = null;
        }
        super.onDestroy();
    }
}
