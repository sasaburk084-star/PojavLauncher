package net.kdt.pojavlaunch.newclient;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import net.kdt.pojavlaunch.LauncherActivity;
import net.kdt.pojavlaunch.R;

/**
 * Вторая, отдельная консоль. Она не использует TerminalBus и не показывает
 * игровой лог: это закрытый инструмент для установки сборки Create.
 */
public class DeveloperConsoleActivity extends Activity {

    private static final int COLOR_HEADER = 0xFFFFB74D;
    private static final int COLOR_INFO = 0xFF8FD9D0;
    private static final int COLOR_OK = 0xFF7ED957;
    private static final int COLOR_WARN = 0xFFFFD166;
    private static final int COLOR_ERR = 0xFFFF6B6B;
    private static final int COLOR_DIM = 0xFF6E8582;
    private static final int COLOR_CMD = 0xFFFFFFFF;

    private TextView mLogView;
    private TextView mStageView;
    private TextView mPercentView;
    private ProgressBar mProgress;
    private ScrollView mScroll;
    private EditText mInput;
    private Button mRunButton;

    private final SpannableStringBuilder mLog = new SpannableStringBuilder();
    private final Handler mUi = new Handler(Looper.getMainLooper());
    private volatile boolean mInstalling;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_nc_dev_console);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        mLogView = findViewById(R.id.nc_dev_log);
        mStageView = findViewById(R.id.nc_dev_stage);
        mPercentView = findViewById(R.id.nc_dev_percent);
        mProgress = findViewById(R.id.nc_dev_progress);
        mScroll = findViewById(R.id.nc_dev_scroll);
        mInput = findViewById(R.id.nc_dev_input);
        mRunButton = findViewById(R.id.nc_dev_run);

        setProgress(0, getString(R.string.nc_dev_waiting));
        appendLine("NC // DEV CONSOLE // SECOND CONSOLE", COLOR_HEADER);
        appendLine("Это отдельная консоль разработчика, не игровой терминал.", COLOR_DIM);
        appendLine("Профиль: " + (NewClientStore.isCreatePackInstalled(this)
                ? "Create 1.20.1 + NewClient доступны"
                : "NewClient 1.21.4"), COLOR_INFO);
        appendLine(getString(R.string.nc_dev_console_hint), COLOR_DIM);
        appendLine("", COLOR_DIM);

        mRunButton.setOnClickListener(v -> runCommand());
        mInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || actionId == EditorInfo.IME_ACTION_GO) {
                runCommand();
                return true;
            }
            return false;
        });
    }

    private void runCommand() {
        if (mInstalling) {
            Toast.makeText(this, R.string.nc_dev_running, Toast.LENGTH_SHORT).show();
            return;
        }
        String command = mInput.getText() == null ? "" : mInput.getText().toString().trim();
        if (command.isEmpty()) return;
        mInput.setText("");
        appendLine("> " + command, COLOR_CMD);

        if ("/help".equalsIgnoreCase(command)) {
            appendLine(getString(R.string.nc_dev_help), COLOR_INFO);
            return;
        }
        if ("/clear".equalsIgnoreCase(command)) {
            mLog.clear();
            mLogView.setText(mLog);
            return;
        }

        final CreatePackInstaller.ParsedCommand parsed;
        try {
            parsed = CreatePackInstaller.parseCommand(command);
        } catch (IllegalArgumentException e) {
            appendLine("ОШИБКА: " + e.getMessage(), COLOR_ERR);
            appendLine(getString(R.string.nc_dev_bad_command), COLOR_WARN);
            return;
        }

        mInstalling = true;
        setInputEnabled(false);
        appendLine("Команда принята. Запускаю установку сборки Create…", COLOR_OK);
        appendLine("Ссылка: " + parsed.manifestUrl, COLOR_DIM);

        CreatePackInstaller.install(this, parsed.manifestUrl, parsed.token,
                new CreatePackInstaller.Listener() {
                    @Override
                    public void onLog(int level, String text) {
                        mUi.post(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            appendLine(text, colorFor(level));
                        });
                    }

                    @Override
                    public void onProgress(int percent, String stage) {
                        mUi.post(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            setProgress(percent, stage);
                        });
                    }

                    @Override
                    public void onDone(boolean ok, String message) {
                        mUi.post(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            mInstalling = false;
                            setInputEnabled(true);
                            appendLine(ok ? "ГОТОВО: " + message : "ОШИБКА: " + message,
                                    ok ? COLOR_OK : COLOR_ERR);
                            if (ok) {
                                setProgress(100, "Готово");
                                showSuccessDialog(message);
                            } else {
                                setProgress(100, "Остановлено");
                                Toast.makeText(DeveloperConsoleActivity.this,
                                        R.string.nc_dev_error, Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                });
    }

    private void setInputEnabled(boolean enabled) {
        mInput.setEnabled(enabled);
        mRunButton.setEnabled(enabled);
        mRunButton.setAlpha(enabled ? 1f : 0.45f);
        mProgress.setIndeterminate(false);
    }

    private void setProgress(int percent, String stage) {
        int p = Math.max(0, Math.min(100, percent));
        mProgress.setProgress(p);
        mPercentView.setText(getString(R.string.nc_dev_progress, p));
        mStageView.setText(stage == null ? getString(R.string.nc_dev_waiting) : stage);
    }

    private void appendLine(String text, int color) {
        int start = mLog.length();
        mLog.append(text == null ? "" : text).append('\n');
        mLog.setSpan(new ForegroundColorSpan(color), start, mLog.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        mLogView.setText(mLog);
        mScroll.post(() -> mScroll.fullScroll(View.FOCUS_DOWN));
    }

    private int colorFor(int level) {
        switch (level) {
            case CreatePackInstaller.LOG_OK:
                return COLOR_OK;
            case CreatePackInstaller.LOG_WARN:
                return COLOR_WARN;
            case CreatePackInstaller.LOG_ERR:
                return COLOR_ERR;
            case CreatePackInstaller.LOG_DIM:
                return COLOR_DIM;
            case CreatePackInstaller.LOG_INFO:
            default:
                return COLOR_INFO;
        }
    }

    private void showSuccessDialog(String message) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.nc_dev_install_done_title)
                .setMessage(getString(R.string.nc_dev_install_done_msg) + "\n\n" + message)
                .setPositiveButton(R.string.nc_dev_open_launcher, (dialog, which) -> {
                    Intent intent = new Intent(this, LauncherActivity.class);
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    startActivity(intent);
                    finish();
                })
                .setNegativeButton(R.string.nc_dev_stay, null)
                .setCancelable(false)
                .show();
    }
}
