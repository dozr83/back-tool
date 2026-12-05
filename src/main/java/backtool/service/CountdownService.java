package backtool.service;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;

public final class CountdownService {

    public enum State {
        IDLE, RUNNING, RINGING
    }

    public enum Preset {
        WORK_60, BREAK_20, TEST_5, CUSTOM
    }

    private static final CountdownService INSTANCE = new CountdownService();

    private final List<Runnable> listeners = new ArrayList<>();
    private Timeline ticker;
    private long endTimeMillis;
    private int remainingSeconds;
    private State state = State.IDLE;
    private Preset preset;
    private String runName = "";
    private String message = "";

    private CountdownService() {
    }

    public static CountdownService getInstance() {
        return INSTANCE;
    }

    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    public void start(Preset preset, int minutes, int seconds,
                      String runName, String message) {
        int totalSeconds = minutes * 60 + seconds;
        if (totalSeconds <= 0) {
            return;
        }
        stopTicker();
        this.preset = preset;
        this.remainingSeconds = totalSeconds;
        this.endTimeMillis = System.currentTimeMillis() + totalSeconds * 1000L;
        this.runName = runName;
        this.message = message;
        this.state = State.RUNNING;
        ticker = new Timeline(new KeyFrame(Duration.millis(250), e -> tick()));
        ticker.setCycleCount(Timeline.INDEFINITE);
        ticker.play();
        notifyListeners();
    }

    public void cancel() {
        stopTicker();
        state = State.IDLE;
        preset = null;
        remainingSeconds = 0;
        runName = "";
        message = "";
        notifyListeners();
    }

    public void stopRinging() {
        state = State.IDLE;
        preset = null;
        remainingSeconds = 0;
        runName = "";
        message = "";
        notifyListeners();
    }

    private void tick() {
        long left = endTimeMillis - System.currentTimeMillis();
        if (left <= 0) {
            remainingSeconds = 0;
            stopTicker();
            state = State.RINGING;
            notifyListeners();
            return;
        }
        int seconds = (int) ((left + 999) / 1000);
        if (seconds != remainingSeconds) {
            remainingSeconds = seconds;
            notifyListeners();
        }
    }

    private void stopTicker() {
        if (ticker != null) {
            ticker.stop();
            ticker = null;
        }
    }

    private void notifyListeners() {
        for (Runnable listener : new ArrayList<>(listeners)) {
            listener.run();
        }
    }

    public State getState() {
        return state;
    }

    public Preset getPreset() {
        return preset;
    }

    public int getRemainingSeconds() {
        return remainingSeconds;
    }

    public String getRunName() {
        return runName;
    }

    public String getMessage() {
        return message;
    }
}
