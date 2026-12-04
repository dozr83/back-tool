package backtool.ui.pane;

import backtool.service.FnoteLauncher;
import backtool.ui.component.FxKit;
import backtool.ui.main.BackToolApplication;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import javafx.geometry.Pos;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.stage.DirectoryChooser;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.prefs.Preferences;

/**
 * Fnote 服务管理面板：启动/重启（并打开文章列表）、关闭、进入文章列表。
 * 服务在 backtool 同一个 JVM 内，通过隔离 ClassLoader 加载 fnote 的 jar 运行。
 */
public class FnotePane extends BorderPane {

    private static final String URL = "http://localhost:8080/article/list?buId=lastEdit";

    private final FnoteLauncher launcher = new FnoteLauncher();
    private final Label status = new Label("状态：未启动");
    private final Button startBtn = new Button("启动或重启，并打开文章列表");
    private final Button stopBtn = new Button("关闭 Fnote");
    private final Button openBtn = new Button("进入文章列表");
    private final Button logBtn = new Button("查看服务日志");
    private final Preferences prefs = Preferences.userNodeForPackage(FnotePane.class);
    private final TextField configRootField = new TextField(prefs.get("configRoot", ""));
    private final Button browseBtn = new Button("浏览...");

    public FnotePane() {
        setPadding(new Insets(10));

        startBtn.setOnAction(e -> doStart());
        stopBtn.setOnAction(e -> doStop());
        openBtn.setOnAction(e -> openBrowser());
        logBtn.setOnAction(e -> BackToolApplication.setCenterWithScrollPane(new FnoteLogPane()));
        browseBtn.setOnAction(e -> chooseConfigRoot());

        // 文字在上，按钮每个占一行，整体居中
        for (Button b : new Button[]{startBtn, stopBtn, openBtn, logBtn}) {
            b.setPrefWidth(360);
            b.setMinHeight(40);
        }
        configRootField.setPromptText("数据目录（可选）");
        HBox.setHgrow(configRootField, Priority.ALWAYS);
        HBox pathBox = new HBox(8, new Label("数据目录:"), configRootField, browseBtn);
        pathBox.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(16, status, pathBox, startBtn, stopBtn, openBtn, logBtn);
        box.setAlignment(Pos.TOP_LEFT);
        box.setMinWidth(FxKit.contentLength);
        box.setPrefWidth(FxKit.contentLength);
        setCenter(box);
        refreshButtons();

        Path jarDir = findFnoteDir();
        status.setText("状态：未启动（jar 目录：" + jarDir + "）");
    }

    private void doStart() {
        Path jarDir = findFnoteDir();
        String configRoot = configRootField.getText().trim();
        if (!configRoot.isEmpty()) {
            System.setProperty("flyRoot", configRoot);   // 覆盖 fnote 的默认相对路径
        }
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                if (launcher.isRunning()) {
                    launcher.stop();   // 已运行则先关闭，实现“重启”
                }
                launcher.start(jarDir);
                return null;
            }
        };
        task.setOnSucceeded(e -> {
            Platform.runLater(() -> {
                status.setText("状态：运行中 " + URL);
                refreshButtons();
            });
            openBrowser();
        });
        task.setOnFailed(e -> {
            Throwable ex = task.getException();
            Platform.runLater(() -> status.setText("状态：启动失败 - " + ex.getMessage()));
            ex.printStackTrace();
        });
        status.setText("状态：启动中...");
        new Thread(task).start();
    }

    /** 选择数据目录，选完立即保存并生效 */
    private void chooseConfigRoot() {
        var chooser = new DirectoryChooser();
        chooser.setTitle("选择数据目录");
        File dir = chooser.showDialog(getScene() == null ? null : getScene().getWindow());
        if (dir != null) {
            String val = dir.getAbsolutePath();
            configRootField.setText(val);
            prefs.put("configRoot", val);
            System.setProperty("flyRoot", val);   // 立即生效，启动时直接用
        }
    }

    private void doStop() {
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                launcher.stop();
                return null;
            }
        };
        task.setOnSucceeded(e -> Platform.runLater(() -> {
            status.setText("状态：已关闭");
            refreshButtons();
        }));
        task.setOnFailed(e -> {
            Throwable ex = task.getException();
            Platform.runLater(() -> status.setText("状态：关闭失败 - " + ex.getMessage()));
        });
        status.setText("状态：关闭中...");
        new Thread(task).start();
    }

    private void openBrowser() {
        try {
            new ProcessBuilder("open", URL).start();
        } catch (Exception e) {
            FxKit.alert("打开浏览器失败：" + e.getMessage());
        }
    }

    private void refreshButtons() {
        boolean running = launcher.isRunning();
        startBtn.setDisable(false);   // 运行中也能点，作为“重启”
        stopBtn.setDisable(!running);
    }

    /** 定位 fnote jar 目录：app 内优先，开发态回退 */
    private Path findFnoteDir() {
        // 打包后：app/Contents/app/fnote/
        String appPath = System.getProperty("jpackage.app-path");
        if (appPath != null) {
            Path p = Path.of(appPath).getParent().resolve("app/fnote");
            if (Files.isDirectory(p)) {
                return p;
            }
        }
        // 通过 code source 定位 app/Contents/app/
        try {
            Path code = Path.of(getClass().getProtectionDomain().getCodeSource()
                    .getLocation().toURI());
            Path dir = Files.isDirectory(code) ? code : code.getParent();
            Path p = dir.resolve("fnote");
            if (Files.isDirectory(p)) {
                return p;
            }
        } catch (Exception ignored) {
        }
        // 开发态：backtool/target/../fnote
        return Path.of("target/../fnote").toAbsolutePath().normalize();
    }
}
