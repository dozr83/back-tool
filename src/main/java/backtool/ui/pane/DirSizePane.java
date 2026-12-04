package backtool.ui.pane;

import backtool.service.PaneStateStore;
import backtool.ui.component.FxKit;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.stage.DirectoryChooser;
import javafx.stage.Stage;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/**
 * 目录大小监控：扫描根目录下每个子目录的递归大小。
 * 迁移自 fk-pyqt/tools/tool_dir_size.py。
 */
public class DirSizePane extends FxKit.FGridPane {
    private static final String ROOTS_KEY = "dirSize.roots";
    private static final String LAST_KEY = "dirSize.lastRoot";

    private final List<String> roots = new ArrayList<>();
    private final ComboBox<String> rootCombo = new ComboBox<>();
    private final Button removeBtn = new FxKit.FButton("移除", event -> removeRoot());
    private final Button scanBtn = new FxKit.FButton("重新扫描", event -> startScan());
    private final Button stopBtn = new FxKit.FButton("停止", event -> stopScan());
    private final ProgressBar progressBar = new ProgressBar(0);
    private final Label statusLabel = new Label("请添加目录，添加后会自动扫描。");
    private final ObservableList<DirSizeRow> rows = FXCollections.observableArrayList();
    private final TableView<DirSizeRow> table = new TableView<>(rows);
    private Task<List<DirSizeRow>> currentTask;

    public DirSizePane() {
        loadRoots();
        fillCombo();
        String last = PaneStateStore.get(LAST_KEY, "");
        if (roots.contains(last)) {
            rootCombo.getSelectionModel().select(last);
        }

        Button addBtn = new FxKit.FButton("添加目录", event -> addRoot());
        rootCombo.setPrefWidth(380);
        rootCombo.setOnAction(event -> startScan());
        stopBtn.setDisable(true);

        addRow(FxKit.getHBox(new Label("根目录："), rootCombo, addBtn, removeBtn, scanBtn, stopBtn));

        progressBar.setPrefWidth(FxKit.contentLength);
        addMergeRow(progressBar, 2);
        addMergeRow(statusLabel, 2);

        TableColumn<DirSizeRow, String> nameCol = new TableColumn<>("子目录");
        nameCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().name));
        nameCol.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                setTooltip(empty ? null : new Tooltip(getTableView().getItems().get(getIndex()).path));
            }
        });
        nameCol.setPrefWidth(320);
        TableColumn<DirSizeRow, String> sizeCol = new TableColumn<>("大小");
        sizeCol.setCellValueFactory(data -> new SimpleStringProperty(formatSize(data.getValue().size)));
        sizeCol.setPrefWidth(130);
        TableColumn<DirSizeRow, String> stateCol = new TableColumn<>("状态");
        stateCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().errors > 0 ? "部分条目无法读取" : ""));
        stateCol.setPrefWidth(170);
        table.getColumns().addAll(nameCol, sizeCol, stateCol);
        table.setPrefHeight(440);
        table.setMinHeight(300);
        addMergeRow(table, 2);

        Platform.runLater(() -> {
            if (firstValidRoot() != null) {
                statusLabel.setText("正在准备扫描上次选择的目录...");
                startScan();
            } else if (!roots.isEmpty()) {
                statusLabel.setText("已保存的目录均不存在，请点击“添加目录”重新选择。");
            }
        });
    }

    private void loadRoots() {
        String value = PaneStateStore.get(ROOTS_KEY, "");
        if (value.isEmpty()) {
            return;
        }
        for (String item : value.split("\n", -1)) {
            String path = item.trim();
            if (!path.isEmpty()) {
                roots.add(path);
            }
        }
    }

    private void saveRoots() {
        PaneStateStore.put(ROOTS_KEY, String.join("\n", roots));
    }

    private void fillCombo() {
        String current = rootCombo.getValue();
        rootCombo.getItems().setAll(roots);
        if (current != null && roots.contains(current)) {
            rootCombo.getSelectionModel().select(current);
        } else if (!roots.isEmpty()) {
            rootCombo.getSelectionModel().select(0);
        } else {
            rootCombo.getSelectionModel().clearSelection();
        }
    }

    private String currentRoot() {
        String value = rootCombo.getValue();
        return value == null ? "" : value.trim();
    }

    private void rememberCurrent() {
        PaneStateStore.put(LAST_KEY, currentRoot());
    }

    private String firstValidRoot() {
        for (String path : roots) {
            if (Files.isDirectory(Paths.get(path))) {
                return path;
            }
        }
        return null;
    }

    private String resolveRoot(String requested) {
        if (!requested.isEmpty() && Files.isDirectory(Paths.get(requested))) {
            return requested;
        }
        return firstValidRoot();
    }

    private boolean isScanning() {
        return currentTask != null && !currentTask.isDone();
    }

    private void addRoot() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("选择要监控的根目录");
        String current = currentRoot();
        if (!current.isEmpty() && Files.isDirectory(Paths.get(current))) {
            chooser.setInitialDirectory(new File(current));
        }
        File directory = chooser.showDialog(new Stage());
        if (directory == null) {
            return;
        }
        String path = directory.getAbsolutePath();
        if (!roots.contains(path)) {
            roots.add(path);
            saveRoots();
            fillCombo();
        }
        rootCombo.getSelectionModel().select(path);
        rememberCurrent();
        statusLabel.setText("已选择目录，正在扫描...");
        startScan();
    }

    private void removeRoot() {
        String path = currentRoot();
        if (path.isEmpty()) {
            return;
        }
        if (isScanning()) {
            FxKit.alert("扫描进行中，不能移除目录。");
            return;
        }
        roots.remove(path);
        saveRoots();
        fillCombo();
        rememberCurrent();
        rows.clear();
        statusLabel.setText("已移除目录。");
    }

    private void startScan() {
        String requested = currentRoot();
        String root = resolveRoot(requested);
        if (root == null) {
            rows.clear();
            progressBar.setProgress(0);
            statusLabel.setText(roots.isEmpty()
                    ? "请先点击“添加目录”。"
                    : "当前目录不存在，且没有可用目录，请点击“添加目录”。");
            return;
        }
        if (!root.equals(requested)) {
            rootCombo.getSelectionModel().select(root);
        }
        rememberCurrent();
        if (isScanning()) {
            FxKit.alert("已有扫描正在进行。");
            return;
        }

        rows.clear();
        progressBar.setProgress(0);
        statusLabel.setText("准备扫描...");

        Task<List<DirSizeRow>> task = new Task<>() {
            @Override
            protected List<DirSizeRow> call() throws Exception {
                List<Path> children = new ArrayList<>();
                try (DirectoryStream<Path> stream = Files.newDirectoryStream(Paths.get(root))) {
                    for (Path child : stream) {
                        if (isCancelled()) {
                            return List.of();
                        }
                        if (Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) {
                            children.add(child);
                        }
                    }
                }
                children.sort(Comparator.comparing(
                        path -> path.getFileName().toString().toLowerCase(Locale.ROOT)));
                int total = children.size();
                List<DirSizeRow> scanned = new ArrayList<>();
                for (int i = 0; i < total; i++) {
                    if (isCancelled()) {
                        return List.of();
                    }
                    Path child = children.get(i);
                    long[] sizeAndErrors = directorySize(child, this::isCancelled);
                    if (isCancelled()) {
                        return List.of();
                    }
                    scanned.add(new DirSizeRow(child.getFileName().toString(), sizeAndErrors[0],
                            sizeAndErrors[1], child.toAbsolutePath().toString()));
                    updateProgress(i + 1, total);
                    updateMessage("扫描中：" + (i + 1) + "/" + total + " 个子目录");
                }
                scanned.sort(Comparator.comparingLong(DirSizeRow::getSize).reversed());
                return scanned;
            }
        };
        task.messageProperty().addListener((obs, old, message) -> {
            if (message != null && !message.isEmpty()) {
                statusLabel.setText(message);
            }
        });
        progressBar.progressProperty().bind(task.progressProperty());

        task.setOnSucceeded(event -> {
            unbindStatus();
            progressBar.setProgress(1);
            if (!task.isCancelled()) {
                List<DirSizeRow> scanned = task.getValue();
                rows.setAll(scanned == null ? List.of() : scanned);
                statusLabel.setText("扫描完成：" + rows.size() + " 个子目录");
            } else {
                statusLabel.setText("已取消扫描");
            }
            resetScanState();
        });
        task.setOnCancelled(event -> {
            unbindStatus();
            progressBar.setProgress(0);
            statusLabel.setText("已取消扫描");
            resetScanState();
        });
        task.setOnFailed(event -> {
            unbindStatus();
            progressBar.setProgress(0);
            statusLabel.setText("扫描失败");
            Throwable error = task.getException();
            warn("扫描失败：" + (error == null ? "" : error.getMessage()));
            resetScanState();
        });

        currentTask = task;
        removeBtn.setDisable(true);
        scanBtn.setDisable(true);
        stopBtn.setDisable(false);
        Thread thread = new Thread(task, "dir-size-scan");
        thread.setDaemon(true);
        thread.start();
    }

    private void stopScan() {
        if (isScanning()) {
            statusLabel.setText("正在取消...");
            currentTask.cancel(true);
        }
    }

    private void unbindStatus() {
        progressBar.progressProperty().unbind();
    }

    private void resetScanState() {
        currentTask = null;
        removeBtn.setDisable(false);
        scanBtn.setDisable(false);
        stopBtn.setDisable(true);
    }

    private static long[] directorySize(Path root, BooleanSupplier cancelled) {
        long[] total = {0};
        int[] errors = {0};
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    return cancelled.getAsBoolean() ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (cancelled.getAsBoolean()) {
                        return FileVisitResult.TERMINATE;
                    }
                    if (!attrs.isSymbolicLink()) {
                        total[0] += attrs.size();
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    errors[0]++;
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            errors[0]++;
        }
        return new long[]{total[0], errors[0]};
    }

    private static String formatSize(long value) {
        String[] units = {"B", "KB", "MB", "GB", "TB", "PB"};
        double size = value;
        for (int i = 0; i < units.length; i++) {
            if (size < 1024 || i == units.length - 1) {
                return i == 0
                        ? (long) size + " " + units[i]
                        : String.format(Locale.ROOT, "%.2f %s", size, units[i]);
            }
            size /= 1024;
        }
        return String.format(Locale.ROOT, "%.2f PB", size);
    }

    private static void warn(String message) {
        Alert alert = new Alert(Alert.AlertType.WARNING);
        alert.setTitle("提示");
        alert.setHeaderText(message);
        alert.showAndWait();
    }

    private static class DirSizeRow {
        final String name;
        final long size;
        final long errors;
        final String path;

        DirSizeRow(String name, long size, long errors, String path) {
            this.name = name;
            this.size = size;
            this.errors = errors;
            this.path = path;
        }

        long getSize() {
            return size;
        }
    }
}
