package net.kdt.pojavlaunch.newclient;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONObject;

/**
 * Проверка версии лаунчера и запуск принудительного обновления.
 *
 * <p>Источник — {@code GET /api/launcher/latest?code=<текущий код>}.
 * Если сервер отдаёт код больше {@link NewClientConfig#VERSION_CODE}, обновление
 * обязательно: открывается {@link UpdateActivity}, а текущий экран закрывается.
 * Кнопки «Позже» нет.</p>
 *
 * <p>Офлайн-поведение: если проверка не удалась, но в кэше уже лежит
 * обязательное обновление, лаунчер всё равно блокируется (см.
 * {@link NewClientStore#hasRequiredUpdate}).</p>
 */
public final class UpdateChecker {

    public interface Callback {
        /**
         * @param forced  нужно ли блокировать запуск
         * @param version версия с сервера (может быть пустой)
         * @param code    код с сервера
         * @param notes   заметки к релизу
         * @param url     ссылка на APK
         * @param sha256  контрольная сумма APK
         */
        void onResult(boolean forced, String version, int code, String notes, String url, String sha256);
    }

    private UpdateChecker() {
    }

    /** Блокирующая проверка на старте: при наличии обновления открывает экран обновления. */
    public static void enforce(final Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        check(activity, true, (forced, version, code, notes, url, sha256) -> {
            if (activity.isFinishing()) return;
            if (forced) {
                NewClientStore.saveRequiredUpdate(activity, version,
                        Math.max(code, NewClientConfig.VERSION_CODE + 1), notes, url, sha256, true);
                activity.startActivity(new Intent(activity, UpdateActivity.class));
                activity.finish();
            } else {
                /* Лаунчер актуален — проверяем версию КЛИЕНТСКОЙ сборки. */
                ClientUpdater.enforce(activity);
            }
        });
    }

    /** Проверка по кнопке (не блокирует, но обновление всё равно обязательное). */
    public static void checkManual(final Activity activity) {
        check(activity, false, null);
    }

    /**
     * Сетевая проверка. Никогда не вызывается в UI-потоке.
     *
     * @param blockOnCacheFallback при ошибке сети учитывать кэш обязательного обновления
     */
    public static void check(final Activity activity, final boolean blockOnCacheFallback, final Callback cb) {
        final Context app = activity.getApplicationContext();
        new Thread(() -> {
            boolean forced = false;
            String version = "", notes = "", url = "", sha256 = "";
            int code = 0;
            try {
                JSONObject r = NewClientApi.launcherLatest(NewClientConfig.VERSION_CODE);
                JSONObject l = r.optJSONObject("launcher");
                if (l == null) {
                    /* Эндпоинт ещё не задеплоен — пробуем старый APK-эндпоинт. */
                    JSONObject a = NewClientApi.appLatest();
                    l = a.optJSONObject("app");
                }
                NewClientStore.setLastUpdateCheck(app, System.currentTimeMillis());
                if (l != null) {
                    version = l.optString("version", "");
                    code = l.optInt("code", NewClientConfig.versionCodeOf(version));
                    notes = l.optString("notes", "");
                    url = l.optString("url", "");
                    sha256 = l.optString("sha256", "");
                    int minCode = l.optInt("min_code", 0);
                    int my = NewClientConfig.VERSION_CODE;
                    boolean newer = code > my;
                    boolean belowMin = minCode > 0 && my < minCode;
                    boolean hard = l.optBoolean("force", false);
                    /* Любая более новая версия — обязательна (без «Позже»). */
                    forced = newer || belowMin || hard;
                    if (forced) {
                        NewClientStore.saveRequiredUpdate(app, version, Math.max(code, my + 1),
                                notes, url, sha256, true);
                    } else {
                        NewClientStore.clearRequiredUpdate(app);
                    }
                }
            } catch (Throwable e) {
                /* Сеть недоступна: если уже знаем про обязательное обновление — блокируем. */
                if (blockOnCacheFallback && NewClientStore.hasRequiredUpdate(app)) {
                    forced = true;
                    version = NewClientStore.updVersion(app);
                    code = NewClientStore.updCode(app);
                    notes = NewClientStore.updNotes(app);
                    url = NewClientStore.updUrl(app);
                    sha256 = NewClientStore.updSha256(app);
                }
            }
            final boolean fForced = forced;
            final String fVersion = version, fNotes = notes, fUrl = url, fSha = sha256;
            final int fCode = code;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (cb != null) {
                    cb.onResult(fForced, fVersion, fCode, fNotes, fUrl, fSha);
                } else if (activity != null && !activity.isFinishing()) {
                    if (fForced) {
                        activity.startActivity(new Intent(activity, UpdateActivity.class));
                        activity.finish();
                    } else {
                        Toast.makeText(activity, "У вас последняя версия", Toast.LENGTH_SHORT).show();
                    }
                }
            });
        }, "nc-launcher-update").start();
    }
}
