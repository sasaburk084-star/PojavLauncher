package net.kdt.pojavlaunch.newclient;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

import net.kdt.pojavlaunch.R;

/**
 * Блокирующий экран принудительного обновления.
 *
 * <p>Единственное действие — кнопка «Обновить». Кнопки «Позже»/«Назад» нет;
 * {@link #onBackPressed()} игнорируется. Пока пользователь не установит новую
 * версию, лаунчер снова откроет этот экран при следующем старте.</p>
 */
public class UpdateActivity extends Activity {

    private TextView versionView;
    private TextView notesView;
    private TextView progressView;
    private Button updateButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_nc_update);

        versionView = findViewById(R.id.nc_upd_version);
        notesView = findViewById(R.id.nc_upd_notes);
        progressView = findViewById(R.id.nc_upd_progress);
        updateButton = findViewById(R.id.nc_upd_button);

        String version = NewClientStore.updVersion(this);
        String notes = NewClientStore.updNotes(this);
        versionView.setText(version.isEmpty()
                ? "Доступно обновление"
                : ("Версия " + version + "  ·  у вас " + NewClientConfig.VERSION_NAME));
        notesView.setText(notes.isEmpty()
                ? "Обновите лаунчер, чтобы продолжить работу." : notes);
        progressView.setText("Обновление обязательно — продолжить без него нельзя.");

        updateButton.setOnClickListener(v -> startDownload());
    }

    private void startDownload() {
        final String url = NewClientStore.updUrl(this);
        final String sha = NewClientStore.updSha256(this);
        final String version = NewClientStore.updVersion(this);
        updateButton.setEnabled(false);
        progressView.setText("Начинаю загрузку…");

        UpdateInstaller.downloadAndInstall(this, url, version, sha, new UpdateInstaller.Listener() {
            @Override
            public void onProgress(final int percent) {
                runOnUiThread(() -> progressView.setText("Загрузка… " + percent + "%"));
            }

            @Override
            public void onReadyToInstall(final File apk) {
                runOnUiThread(() -> {
                    progressView.setText("Загрузка завершена. Запускаю установку…");
                    UpdateInstaller.install(UpdateActivity.this, apk);
                    updateButton.setEnabled(true);
                    updateButton.setText("Установить ещё раз");
                });
            }

            @Override
            public void onError(final String message) {
                runOnUiThread(() -> {
                    progressView.setText("Ошибка загрузки: " + message);
                    updateButton.setEnabled(true);
                });
            }

            @Override
            public void onPermissionNeeded() {
                runOnUiThread(() -> {
                    progressView.setText("Разрешите установку из этого источника и нажмите «Обновить» снова.");
                    updateButton.setEnabled(true);
                });
            }
        });
    }

    /** Никакого выхода без обновления. */
    @Override
    public void onBackPressed() {
        Toast.makeText(this, "Обновление обязательно", Toast.LENGTH_SHORT).show();
    }

    /** Если APK установился — при возврате в лаунчер проверка снова решит, блокировать или нет. */
    @Override
    protected void onResume() {
        super.onResume();
        if (!NewClientStore.hasRequiredUpdate(this)) {
            // Обновились (или кэш сброшен) — закрываем блокирующий экран.
            finish();
        }
    }
}
