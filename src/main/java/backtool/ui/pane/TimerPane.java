package backtool.ui.pane;

import backtool.service.CountdownService;
import backtool.ui.component.FxKit;
import backtool.ui.main.BackToolApplication;
import backtool.util.AlarmSound;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.Duration;

import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;
import java.awt.Toolkit;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class TimerPane extends VBox {

    private static final Logger logger =
            Logger.getLogger(TimerPane.class.getName());
    private static TimerPane instance;

    private final Label titleLabel = new Label("闹钟");
    private final Label timeLabel = new Label("60:00");
    private final Label hintLabel = new Label(
            "点击预设直接开始；计时中可切换其他时长；当前时长只能取消；切换工具时计时继续。");
    private final FxKit.FButton workButton = new FxKit.FButton("60分钟工作",
            e -> start(CountdownService.Preset.WORK_60, 60, 0,
                    "工作中", "60分钟工作结束，休息一下"));
    private final FxKit.FButton breakButton = new FxKit.FButton("20分钟休息",
            e -> start(CountdownService.Preset.BREAK_20, 20, 0,
                    "20分钟休息中…", "休息结束，开始工作"));
    private final FxKit.FButton testButton = new FxKit.FButton("5秒测试",
            e -> start(CountdownService.Preset.TEST_5, 0, 5,
                    "测试倒计时", "倒计时测试成功！"));
    private final TextField minuteField = new TextField("60");
    private final TextField secondField = new TextField("0");
    private final FxKit.FButton customButton = new FxKit.FButton("开始",
            e -> startCustom());
    private final FxKit.FButton cancelButton = new FxKit.FButton("取消",
            e -> CountdownService.getInstance().cancel());

    private Stage alarmStage;
    private Label alarmMessageLabel;
    private Clip alarmClip;
    private Timeline beepTimeline;

    private TimerPane() {
        super(18);
        setPadding(new Insets(40));
        setAlignment(Pos.TOP_CENTER);

        titleLabel.getStyleClass().add("timer-title");
        timeLabel.getStyleClass().add("timer-time");
        hintLabel.setWrapText(true);
        hintLabel.setMaxWidth(600);

        workButton.setPrefWidth(130);
        breakButton.setPrefWidth(130);
        testButton.setPrefWidth(130);
        minuteField.setPrefColumnCount(3);
        minuteField.setMaxWidth(80);
        secondField.setPrefColumnCount(3);
        secondField.setMaxWidth(80);
        customButton.setPrefWidth(80);
        cancelButton.setPrefWidth(100);

        HBox presetRow = new HBox(12, workButton, breakButton, testButton);
        presetRow.setAlignment(Pos.CENTER);
        HBox customRow = new HBox(8, new Label("自定义"),
                minuteField, new Label("分"),
                secondField, new Label("秒"), customButton);
        customRow.setAlignment(Pos.CENTER);

        getChildren().addAll(titleLabel, timeLabel, hintLabel,
                presetRow, customRow, cancelButton);

        CountdownService.getInstance().addListener(this::refresh);
        refresh();
    }

    public static TimerPane getInstance() {
        if (instance == null) {
            instance = new TimerPane();
        }
        return instance;
    }

    public static void startDefault() {
        TimerPane pane = getInstance();
        CountdownService service = CountdownService.getInstance();
        if (service.getState() == CountdownService.State.IDLE) {
            service.start(CountdownService.Preset.WORK_60, 60, 0,
                    "工作中", "60分钟工作结束，休息一下");
        }
        BackToolApplication.setCenter(pane);
    }

    private void start(CountdownService.Preset preset, int minutes,
                       int seconds, String runName, String message) {
        CountdownService service = CountdownService.getInstance();
        if (service.getState() == CountdownService.State.RINGING) {
            return;
        }
        service.start(preset, minutes, seconds, runName, message);
    }

    private void startCustom() {
        try {
            int minutes = Integer.parseInt(minuteField.getText().trim());
            int seconds = Integer.parseInt(secondField.getText().trim());
            if (minutes < 0 || seconds < 0 || seconds > 59
                    || minutes * 60 + seconds <= 0) {
                FxKit.alert("请输入有效的分和秒");
                return;
            }
            start(CountdownService.Preset.CUSTOM, minutes, seconds,
                    "倒计时中", "时间到");
        } catch (NumberFormatException e) {
            FxKit.alert("请输入数字");
        }
    }

    private void refresh() {
        CountdownService service = CountdownService.getInstance();
        CountdownService.State state = service.getState();
        boolean idle = state == CountdownService.State.IDLE;
        boolean ringing = state == CountdownService.State.RINGING;
        CountdownService.Preset preset = service.getPreset();

        workButton.setDisable(ringing
                || preset == CountdownService.Preset.WORK_60);
        breakButton.setDisable(ringing
                || preset == CountdownService.Preset.BREAK_20);
        testButton.setDisable(ringing
                || preset == CountdownService.Preset.TEST_5);
        boolean customActive = preset == CountdownService.Preset.CUSTOM;
        minuteField.setDisable(ringing || customActive);
        secondField.setDisable(ringing || customActive);
        customButton.setDisable(ringing || customActive);
        cancelButton.setDisable(state != CountdownService.State.RUNNING);

        if (idle) {
            titleLabel.setText("闹钟");
            timeLabel.setText("60:00");
        } else if (state == CountdownService.State.RINGING) {
            titleLabel.setText("时间到");
            timeLabel.setText("00:00");
        } else {
            titleLabel.setText(service.getRunName());
            timeLabel.setText(formatTime(service.getRemainingSeconds()));
        }

        if (state == CountdownService.State.RINGING) {
            showAlarm();
        }
    }

    private void showAlarm() {
        if (alarmStage == null) {
            createAlarmStage();
        }
        if (alarmStage.isShowing()) {
            alarmStage.toFront();
            return;
        }
        alarmMessageLabel.setText(CountdownService.getInstance().getMessage());
        alarmStage.show();
        alarmStage.toFront();
        alarmStage.requestFocus();
        startAlarmSound();
    }

    private void createAlarmStage() {
        alarmStage = new Stage();
        alarmStage.initModality(Modality.APPLICATION_MODAL);
        alarmStage.setTitle("闹钟");
        alarmStage.setResizable(false);
        alarmStage.setAlwaysOnTop(true);

        Label headline = new Label("时间到");
        headline.getStyleClass().add("timer-title");
        alarmMessageLabel = new Label();
        alarmMessageLabel.setWrapText(true);
        alarmMessageLabel.setMaxWidth(320);
        FxKit.FButton stopButton = new FxKit.FButton("停止",
                e -> stopAlarm());

        VBox root = new VBox(16, headline, alarmMessageLabel, stopButton);
        root.setPadding(new Insets(28, 36, 28, 36));
        root.setAlignment(Pos.CENTER);
        root.setMinWidth(360);

        Scene scene = new Scene(root);
        var stylesheet = BackToolApplication.class.getResource("/app.css");
        if (stylesheet != null) {
            scene.getStylesheets().add(stylesheet.toExternalForm());
        }
        alarmStage.setScene(scene);
        alarmStage.setOnCloseRequest(e -> stopAlarm());
    }

    private void startAlarmSound() {
        stopAlarmSound();
        try {
            alarmClip = AlarmSound.createClip();
            setClipVolume(alarmClip);
            alarmClip.loop(Clip.LOOP_CONTINUOUSLY);
        } catch (Exception e) {
            if (alarmClip != null) {
                alarmClip.close();
                alarmClip = null;
            }
            logger.log(Level.WARNING, "闹钟声音生成失败", e);
            startBeepFallback();
        }
    }

    private void setClipVolume(Clip clip) {
        if (clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
            FloatControl gain = (FloatControl) clip.getControl(
                    FloatControl.Type.MASTER_GAIN);
            gain.setValue(gain.getMaximum());
        }
    }

    private void startBeepFallback() {
        Toolkit.getDefaultToolkit().beep();
        beepTimeline = new Timeline(new KeyFrame(Duration.seconds(1),
                e -> Toolkit.getDefaultToolkit().beep()));
        beepTimeline.setCycleCount(Animation.INDEFINITE);
        beepTimeline.play();
    }

    private void stopAlarmSound() {
        if (alarmClip != null) {
            alarmClip.stop();
            alarmClip.close();
            alarmClip = null;
        }
        if (beepTimeline != null) {
            beepTimeline.stop();
            beepTimeline = null;
        }
    }

    private void stopAlarm() {
        stopAlarmSound();
        if (alarmStage != null && alarmStage.isShowing()) {
            alarmStage.hide();
        }
        CountdownService.getInstance().stopRinging();
    }

    private static String formatTime(int totalSeconds) {
        return String.format("%02d:%02d",
                totalSeconds / 60, totalSeconds % 60);
    }
}
