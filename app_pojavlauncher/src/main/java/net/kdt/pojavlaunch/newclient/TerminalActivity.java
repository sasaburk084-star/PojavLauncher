package net.kdt.pojavlaunch.newclient;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import net.kdt.pojavlaunch.LauncherActivity;
import net.kdt.pojavlaunch.R;

import java.util.List;

/**
 * Терминальный экран NewClient.
 *
 * <p>Рисует «консоль»: построчный лог, стадию, процент загрузки и полосу
 * прогресса. Всю работу делает {@link NcFlowService} в фоне, а этот экран
 * лишь отображает события из {@link TerminalBus}. Поэтому экран можно
 * спокойно закрыть — подключение и установка продолжатся, а при возврате
 * лог восстановится из буфера.</p>
 */
public class TerminalActivity extends Activity implements TerminalBus.Listener {

    private ScrollView mScroll;
    private TextView mLog;
    private TextView mStage;
    private TextView mPercent;
    private ProgressBar mProgress;
    private View mActions;
    private Button mTelegram;
    private Button mRetry;
    private Button mSkip;

    private final SpannableStringBuilder mBuffer = new SpannableStringBuilder();
    private String mLastBotUrl = "";
    private boolean mOpened = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_nc_terminal);

        mScroll = findViewById(R.id.nc_term_scroll);
        mLog = findViewById(R.id.nc_term_log);
        mStage = findViewById(R.id.nc_term_stage);
        mPercent = findViewById(R.id.nc_term_percent);
        mProgress = findViewById(R.id.nc_term_progress);
        mActions = findViewById(R.id.nc_term_actions);
        mTelegram = findViewById(R.id.nc_term_telegram);
        mRetry = findViewById(R.id.nc_term_retry);
        mSkip = findViewById(R.id.nc_term_skip);

        mTelegram.setOnClickListener(v -> openTelegram(mLastBotUrl));
        mRetry.setOnClickListener(v -> {
            if (TerminalBus.isActive()) NcFlowService.retry(this);
            else NcFlowService.start(this);
        });
        mSkip.setOnClickListener(v -> {
            if (TerminalBus.isActive()) NcFlowService.skip(this);
            else openLauncher();
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        NcFlowService.setHost(this);
        TerminalBus.addListener(this);
        if (TerminalBus.state() == TerminalBus.STATE_IDLE) {
            NcFlowService.start(this);
        }
        // Если вход ждёт подтверждения — даём кнопку открыть Telegram вручную
        // (например, когда пользователь вернулся на экран после сворачивания).
        NewClientStore.Pending pending = NewClientStore.pendingLogin(this);
        if (pending.valid()) {
            mLastBotUrl = pending.bot != null && !pending.bot.isEmpty()
                    ? pending.bot
                    : ("https://t.me/" + NewClientConfig.BOT + "?start=login_" + pending.code);
            mTelegram.setVisibility(View.VISIBLE);
            mActions.setVisibility(View.VISIBLE);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        NcFlowService.setHost(this);
        if (TerminalBus.state() == TerminalBus.STATE_DONE && !mOpened) {
            openLauncher();
        }
    }

    @Override
    protected void onStop() {
        TerminalBus.removeListener(this);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        NcFlowService.clearHost(this);
        super.onDestroy();
    }

    /* ======================= TerminalBus.Listener ======================= */

    @Override
    public void onSnapshot(List<TerminalBus.Line> lines) {
        mBuffer.clear();
        if (lines != null) {
            for (TerminalBus.Line line : lines) appendLine(line, false);
        }
        mLog.setText(mBuffer);
        scrollDown();
    }

    @Override
    public void onLog(TerminalBus.Line line) {
        appendLine(line, true);
        mLog.setText(mBuffer);
        scrollDown();
    }

    @Override
    public void onStage(String stage) {
        if (stage != null && !stage.isEmpty()) mStage.setText(stage);
    }

    @Override
    public void onProgress(int percent, String label) {
        int value = percent < 0 ? 0 : Math.min(100, percent);
        mProgress.setProgress(value);
        if (percent < 0) {
            mPercent.setText("—");
        } else {
            mPercent.setText(value + "%");
        }
    }

    @Override
    public void onState(int state) {
        switch (state) {
            case TerminalBus.STATE_WAITING:
                mActions.setVisibility(View.VISIBLE);
                mTelegram.setVisibility(View.VISIBLE);
                mRetry.setVisibility(View.VISIBLE);
                mSkip.setVisibility(View.VISIBLE);
                break;
            case TerminalBus.STATE_RUNNING:
                mActions.setVisibility(View.GONE);
                break;
            case TerminalBus.STATE_DONE:
                mActions.setVisibility(View.GONE);
                if (!mOpened) openLauncher();
                break;
            case TerminalBus.STATE_ERROR:
                mActions.setVisibility(View.VISIBLE);
                mTelegram.setVisibility(View.GONE);
                mRetry.setVisibility(View.VISIBLE);
                mSkip.setVisibility(View.VISIBLE);
                mSkip.setText(R.string.nc_term_skip);
                break;
            default:
                mActions.setVisibility(View.GONE);
        }
    }

    @Override
    public void onOpenTelegram(String url) {
        mLastBotUrl = url == null ? "" : url;
        openTelegram(mLastBotUrl);
    }

    /* ============================ helpers ============================ */

    private void appendLine(TerminalBus.Line line, boolean scroll) {
        if (line == null) return;
        String time = android.text.format.DateFormat.format("HH:mm:ss", line.time).toString();
        String prefix;
        int color;
        switch (line.level) {
            case OK:
                prefix = " \u2713 ";
                color = 0xFF3EE08A;
                break;
            case WARN:
                prefix = " ! ";
                color = 0xFFFFB86B;
                break;
            case ERR:
                prefix = " \u2717 ";
                color = 0xFFFF5C7A;
                break;
            case DIM:
                prefix = " \u00b7 ";
                color = 0xFF63748F;
                break;
            default:
                prefix = " \u203a ";
                color = 0xFFB8F5E4;
        }
        SpannableString sp = new SpannableString(time + prefix + line.text + "\n");
        sp.setSpan(new ForegroundColorSpan(color), 0, sp.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        mBuffer.append(sp);
    }

    private void scrollDown() {
        mScroll.post(() -> mScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void openLauncher() {
        if (mOpened) return;
        mOpened = true;
        Intent i = new Intent(this, LauncherActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(i);
        finish();
    }

    private void openTelegram(String url) {
        if (url == null || url.isEmpty()) {
            url = "https://t.me/" + NewClientConfig.BOT;
        }
        Uri uri = Uri.parse(url);
        String[] pkgs = {"org.telegram.messenger", "org.telegram.messenger.web",
                "org.telegram.plus", "org.telegram.messenger.beta"};
        for (String pkg : pkgs) {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, uri);
                i.setPackage(pkg);
                startActivity(i);
                return;
            } catch (ActivityNotFoundException ignored) {
            } catch (Throwable ignored) {
            }
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://t.me/" + NewClientConfig.BOT)));
            } catch (Throwable t2) {
                Toast.makeText(this, "Не удалось открыть Telegram", Toast.LENGTH_LONG).show();
            }
        }
    }
}
