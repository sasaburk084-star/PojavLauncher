package net.kdt.pojavlaunch.newclient;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import net.kdt.pojavlaunch.LauncherActivity;
import net.kdt.pojavlaunch.R;

/**
 * Блокирующий экран принудительного обновления клиентской сборки NewClient.
 *
 * <p>Единственное действие — кнопка «Обновить». Кнопки «Позже»/«Назад» нет.
 * После успешной установки бандла обновление снимается с очереди, и лаунчер
 * перезапускается.</p>
 */
public class ClientUpdateActivity extends Activity {

    private TextView versionView;
    private TextView notesView;
    private TextView progressView;
    private ProgressBar progressBar;
    private Button updateButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_nc_client_update);

        versionView = findViewById(R.id.nc_cupd_version);
        notesView = findViewById(R.id.nc_cupd_notes);
        progressView = findViewById(R.id.nc_cupd_progress);
        progressBar = findViewById(R.id.nc_cupd_bar);
        updateButton = findViewById(R.id.nc_cupd_button);

        String version = NewClientStore.cupdVersion(this);
        String notes = NewClientStore.cupdNotes(this);
        versionView.setText(version.isEmpty()
                ? getString(R.string.nc_client_update_title)
                : (getString(R.string.nc_client_update_version, version, NewClientConfig.CLIENT_VERSION_NAME)));
        notesView.setText(notes.isEmpty()
                ? getString(R.string.nc_client_update_forced_note) : notes);
        progressView.setText(R.string.nc_client_update_forced_note);
        progressBar.setProgress(0);

        updateButton.setOnClickListener(v -> startDownload());
    }

    private void startDownload() {
        final String url = NewClientStore.cupdUrl(this);
        final String sha1 = NewClientStore.cupdSha1(this);
        final int code = Math.max(NewClientStore.cupdCode(this), NewClientConfig.CLIENT_VERSION_CODE);
        updateButton.setEnabled(false);
        progressView.setText(R.string.nc_client_update_downloading);
        progressBar.setProgress(0);

        ClientUpdater.downloadAndInstall(this, url, sha1, code, new ClientUpdater.Listener() {
            @Override
            public void onProgress(final int percent) {
                runOnUiThread(() -> {
                    if (percent >= 0) {
                        progressBar.setProgress(percent);
                        progressView.setText(getString(R.string.nc_client_update_progress, percent));
                    } else {
                        progressBar.setIndeterminate(true);
                        progressView.setText(R.string.nc_client_update_downloading);
                    }
                });
            }

            @Override
            public void onReady(final int installedCode) {
                runOnUiThread(() -> {
                    progressBar.setIndeterminate(false);
                    progressBar.setProgress(100);
                    progressView.setText(R.string.nc_client_update_done);
                    NewClientStore.setInstalledClientCode(ClientUpdateActivity.this, installedCode);
                    Intent intent = new Intent(ClientUpdateActivity.this, LauncherActivity.class);
                    startActivity(intent);
                    finish();
                });
            }

            @Override
            public void onError(final String message) {
                runOnUiThread(() -> {
                    progressBar.setIndeterminate(false);
                    progressView.setText(getString(R.string.nc_client_update_error, message));
                    updateButton.setEnabled(true);
                });
            }
        });
    }

    /** Никакого выхода без обновления клиента. */
    @Override
    public void onBackPressed() {
        Toast.makeText(this, R.string.nc_client_update_forced_note, Toast.LENGTH_SHORT).show();
    }
}
