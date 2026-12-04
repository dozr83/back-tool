package backtool.ui.pane;

import backtool.ui.component.FxKit;
import backtool.util.OsUtil;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextInputDialog;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * 环境变量查看/编辑（macOS）：JDK、JAVA_HOME、各修改位置现状。
 * 迁移自 fk-pyqt/tools/tool_env.py。
 */
public class EnvPane extends FxKit.FGridPane {
    private static final String JAVA_HOME = "JAVA_HOME";

    private final Label headLabel = new Label();
    private final ObservableList<EnvLocation> locations = FXCollections.observableArrayList();
    private final TableView<EnvLocation> table = new TableView<>(locations);

    public EnvPane() {
        Button refresh = new FxKit.FButton("刷新", event -> reload());
        headLabel.setMaxWidth(Double.MAX_VALUE);
        addRow(FxKit.getHBox(headLabel, refresh));

        TableColumn<EnvLocation, String> nameCol = new TableColumn<>("在哪改");
        nameCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().name));
        nameCol.setPrefWidth(210);
        TableColumn<EnvLocation, String> scopeCol = new TableColumn<>("作用范围");
        scopeCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().scope));
        scopeCol.setPrefWidth(220);
        TableColumn<EnvLocation, String> currentCol = new TableColumn<>("当前设置");
        currentCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().current));
        currentCol.setPrefWidth(420);
        TableColumn<EnvLocation, Void> actionCol = new TableColumn<>("");
        actionCol.setPrefWidth(70);
        actionCol.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setGraphic(null);
                    return;
                }
                EnvLocation loc = getTableView().getItems().get(getIndex());
                if (!loc.editable) {
                    setGraphic(null);
                    return;
                }
                setGraphic(new FxKit.FButton("编辑", event -> edit(loc)));
            }
        });
        table.getColumns().addAll(nameCol, scopeCol, currentCol, actionCol);
        table.setPrefHeight(460);
        table.setMinHeight(300);

        Label tip = new Label("说明：修改 shell 配置文件只影响新开的终端；"
                + "launchctl 值影响 GUI 应用（需重新登录后对全部 GUI 生效）。");
        tip.setStyle("-fx-text-fill: #888888;");
        tip.setWrapText(true);

        addMergeRow(table, 2);
        addMergeRow(tip, 2);
        reload();
    }

    private void reload() {
        JavaEnvInfo info = collectEnvInfo();
        headLabel.setText("当前生效 JDK：" + info.javaVersion
                + "　　JAVA_HOME：" + (info.javaHome.isEmpty() ? "未设置" : info.javaHome));
        locations.setAll(info.locations);
    }

    private static JavaEnvInfo collectEnvInfo() {
        JavaEnvInfo info = new JavaEnvInfo();
        info.javaVersion = javaVersionLine();
        info.javaHome = System.getenv(JAVA_HOME) == null ? "" : System.getenv(JAVA_HOME);

        String home = System.getProperty("user.home", "");
        String[][] configs = {
                {"~/.zshrc", home + "/.zshrc", "每个新终端（zsh 交互）"},
                {"~/.zprofile", home + "/.zprofile", "登录 shell 启动（zsh）"},
                {"~/.bash_profile", home + "/.bash_profile", "bash 登录 shell"},
                {"~/.profile", home + "/.profile", "通用登录 shell"},
                {"/etc/zshenv", "/etc/zshenv", "系统级（所有用户）"},
                {"/etc/profile", "/etc/profile", "系统级（所有用户）"},
        };
        for (String[] config : configs) {
            EnvLocation loc = new EnvLocation(config[0], config[2], "", false, "file", config[1]);
            Path path = Paths.get(config[1]);
            if (!Files.exists(path)) {
                loc.current = "文件不存在";
            } else {
                try {
                    List<String> hits = grepJavaHome(path);
                    loc.current = hits.isEmpty() ? "未设置" : String.join("\n", hits);
                    loc.editable = true;
                } catch (IOException e) {
                    loc.current = "文件不存在";
                }
            }
            info.locations.add(loc);
        }

        String launchctlScope = "GUI 应用生效（Finder 启动）";
        if (OsUtil.isMac()) {
            String value = run("launchctl", "getenv", JAVA_HOME).output.trim();
            info.locations.add(new EnvLocation("launchctl setenv JAVA_HOME", launchctlScope,
                    value.isEmpty() ? "（未设置）" : value, true, "launchctl", ""));
        } else {
            info.locations.add(new EnvLocation("launchctl setenv JAVA_HOME", launchctlScope,
                    "（仅 macOS 支持）", false, "none", ""));
        }

        Path jdkRoot = Paths.get("/Library/Java/JavaVirtualMachines");
        List<String> jdkNames = new ArrayList<>();
        if (Files.isDirectory(jdkRoot)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(jdkRoot, "*.jdk")) {
                for (Path path : stream) {
                    jdkNames.add(path.getFileName().toString());
                }
            } catch (IOException ignored) {
                // 无法列出时按“无 .jdk”展示
            }
        }
        Collections.sort(jdkNames);
        info.locations.add(new EnvLocation("/Library/Java/JavaVirtualMachines/", "JDK 安装位置",
                jdkNames.isEmpty() ? "无 .jdk" : String.join("、", jdkNames), false, "none", ""));
        return info;
    }

    private static List<String> grepJavaHome(Path path) throws IOException {
        List<String> hits = new ArrayList<>();
        for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
            String text = line.trim();
            if (text.contains(JAVA_HOME) && !text.startsWith("#")) {
                hits.add(text);
            }
        }
        return hits;
    }

    private static String javaVersionLine() {
        String output = run("java", "-version").output;
        for (String line : output.split("\\R")) {
            if (line.toLowerCase(Locale.ROOT).contains("version")) {
                return line.trim();
            }
        }
        String[] lines = output.trim().split("\\R");
        return lines.length > 0 && !lines[0].isEmpty() ? lines[0].trim() : "（未找到 java）";
    }

    private void edit(EnvLocation loc) {
        if ("file".equals(loc.kind)) {
            Path path = Paths.get(loc.path);
            String content = "";
            try {
                content = Files.exists(path) ? Files.readString(path, StandardCharsets.UTF_8) : "";
            } catch (IOException e) {
                warn("读取失败：" + e.getMessage());
            }

            Dialog<ButtonType> dialog = new Dialog<>();
            applyAppStyle(dialog.getDialogPane());
            dialog.setTitle("编辑 " + loc.name);
            ButtonType save = new ButtonType("保存", ButtonBar.ButtonData.OK_DONE);
            dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, save);
            TextArea editor = new TextArea(content);
            editor.setPrefSize(900, 620);
            dialog.getDialogPane().setContent(editor);

            Optional<ButtonType> answer = dialog.showAndWait();
            if (answer.isEmpty() || answer.get() != save) {
                return;
            }
            try {
                Files.writeString(path, editor.getText(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                warn("保存失败：" + e.getMessage());
            }
            reload();
        } else if ("launchctl".equals(loc.kind)) {
            String current = "（未设置）".equals(loc.current) ? "" : loc.current;
            TextInputDialog dialog = new TextInputDialog(current);
            applyAppStyle(dialog.getDialogPane());
            dialog.setTitle("launchctl JAVA_HOME");
            dialog.setHeaderText("新的 JAVA_HOME 值（留空 = 清除）：");
            Optional<String> answer = dialog.showAndWait();
            if (answer.isEmpty()) {
                return;
            }
            String value = answer.get().trim();
            CommandResult result;
            if (value.isEmpty()) {
                result = run("launchctl", "unsetenv", JAVA_HOME);
            } else {
                result = run("launchctl", "setenv", JAVA_HOME, value);
            }
            if (result.exitCode != 0) {
                warn("设置失败：" + result.output);
            }
            reload();
        }
    }

    private static void warn(String message) {
        Alert alert = new Alert(Alert.AlertType.WARNING);
        applyAppStyle(alert.getDialogPane());
        alert.setTitle("提示");
        alert.setHeaderText(message);
        alert.showAndWait();
    }

    private static void applyAppStyle(DialogPane pane) {
        var stylesheet = EnvPane.class.getResource("/app.css");
        if (stylesheet != null) {
            pane.getStylesheets().add(stylesheet.toExternalForm());
        }
    }

    private static CommandResult run(String... command) {
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            Process process = builder.start();
            StringBuilder output = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (output.length() > 0) {
                        output.append('\n');
                    }
                    output.append(line);
                }
            }
            if (!process.waitFor(15, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return new CommandResult("（执行超时）", -1);
            }
            return new CommandResult(output.toString(), process.exitValue());
        } catch (Exception e) {
            return new CommandResult("（执行失败：" + e.getMessage() + "）", -1);
        }
    }

    private static class CommandResult {
        final String output;
        final int exitCode;

        CommandResult(String output, int exitCode) {
            this.output = output;
            this.exitCode = exitCode;
        }
    }

    private static class JavaEnvInfo {
        String javaVersion;
        String javaHome;
        final List<EnvLocation> locations = new ArrayList<>();
    }

    private static class EnvLocation {
        final String name;
        final String scope;
        final String kind;
        final String path;
        String current;
        boolean editable;

        EnvLocation(String name, String scope, String current, boolean editable, String kind, String path) {
            this.name = name;
            this.scope = scope;
            this.current = current;
            this.editable = editable;
            this.kind = kind;
            this.path = path;
        }
    }
}
