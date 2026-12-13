package net.kdt.pojavlaunch.newclient;

import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Шина событий терминального флоу NewClient.
 *
 * <p>Сервис {@link NcFlowService} выполняет подключение/установку в фоне и
 * «пишет» строки, стадии и проценты сюда. {@code TerminalActivity} подписывается
 * и просто рисует то, что приходит. За счёт этого экран можно закрыть и
 * открыть заново — буфер логов восстанавливается, а работа не прерывается.</p>
 *
 * <p>Все колбэки доставляются в главный поток.</p>
 */
public final class TerminalBus {

    public enum Level { INFO, OK, WARN, ERR, DIM }

    /** Состояния флоу. */
    public static final int STATE_IDLE = 0;
    public static final int STATE_RUNNING = 1;
    public static final int STATE_WAITING = 2; // ждём действия пользователя (retry/skip)
    public static final int STATE_DONE = 3;
    public static final int STATE_ERROR = 4;

    public static final class Line {
        public final long time;
        public final Level level;
        public final String text;

        Line(long time, Level level, String text) {
            this.time = time;
            this.level = level;
            this.text = text;
        }
    }

    public interface Listener {
        /** Полный снимок уже накопленных строк (при подписке/повороте). */
        void onSnapshot(List<Line> lines);
        void onLog(Line line);
        void onStage(String stage);
        void onProgress(int percent, String label);
        void onState(int state);
        /** Открыть Telegram-бота на экране (если он видим). */
        void onOpenTelegram(String url);
    }

    private static final int MAX_LINES = 400;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object LOCK = new Object();
    private static final ArrayList<Line> sLines = new ArrayList<>();
    private static final CopyOnWriteArrayList<Listener> sListeners = new CopyOnWriteArrayList<>();

    private static volatile int sState = STATE_IDLE;
    private static volatile int sProgress = -1;
    private static volatile String sProgressLabel = "";
    private static volatile String sStage = "";

    private TerminalBus() {
    }

    public static void addListener(Listener listener) {
        if (listener == null) return;
        final ArrayList<Line> snapshot;
        final int state, progress;
        final String label, stage;
        synchronized (LOCK) {
            if (!sListeners.contains(listener)) sListeners.add(listener);
            snapshot = new ArrayList<>(sLines);
            state = sState;
            progress = sProgress;
            label = sProgressLabel;
            stage = sStage;
        }
        MAIN.post(() -> {
            listener.onSnapshot(snapshot);
            listener.onStage(stage);
            listener.onProgress(progress, label);
            listener.onState(state);
        });
    }

    public static void removeListener(Listener listener) {
        sListeners.remove(listener);
    }

    public static int state() {
        return sState;
    }

    /** Флоу уже идёт — экран не должен перезапускать сервис. */
    public static boolean isActive() {
        int s = sState;
        return s == STATE_RUNNING || s == STATE_WAITING;
    }

    /** Начать новый прогон: очищаем буфер и переводим в RUNNING. */
    public static void reset() {
        final ArrayList<Line> empty = new ArrayList<>();
        synchronized (LOCK) {
            sLines.clear();
            sState = STATE_RUNNING;
            sProgress = -1;
            sProgressLabel = "";
            sStage = "";
        }
        dispatch(l -> {
            l.onSnapshot(empty);
            l.onProgress(-1, "");
            l.onStage("");
            l.onState(STATE_RUNNING);
        });
    }

    public static void log(Level level, String text) {
        if (text == null) text = "";
        final Line line = new Line(System.currentTimeMillis(), level, text);
        synchronized (LOCK) {
            sLines.add(line);
            while (sLines.size() > MAX_LINES) sLines.remove(0);
        }
        dispatch(l -> l.onLog(line));
    }

    public static void stage(String stage) {
        sStage = stage == null ? "" : stage;
        final String s = sStage;
        dispatch(l -> l.onStage(s));
    }

    public static void progress(int percent, String label) {
        sProgress = percent;
        sProgressLabel = label == null ? "" : label;
        final int p = sProgress;
        final String pl = sProgressLabel;
        dispatch(l -> l.onProgress(p, pl));
    }

    public static void state(int state) {
        sState = state;
        final int s = state;
        dispatch(l -> l.onState(s));
    }

    public static void openTelegram(String url) {
        final String u = url;
        dispatch(l -> l.onOpenTelegram(u));
    }

    private interface Action {
        void run(Listener listener);
    }

    private static void dispatch(Action action) {
        for (final Listener l : sListeners) {
            MAIN.post(() -> {
                try {
                    action.run(l);
                } catch (Throwable ignored) {
                }
            });
        }
    }
}
