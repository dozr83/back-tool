package backtool.ui.pane;

import backtool.service.KnowledgeGroup;
import backtool.service.KnowledgeItem;
import backtool.service.KnowledgeStore;
import backtool.service.ConfigStore;
import backtool.ui.component.FxKit;
import backtool.ui.component.KnowledgeIcons;
import backtool.util.OsUtil;
import javafx.event.ActionEvent;
import javafx.event.EventTarget;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class KnowledgePane extends VBox {

    private final KnowledgeStore store = new KnowledgeStore();
    private final VBox groupsBox = new VBox(24);

    public KnowledgePane() {
        super(16);
        setPadding(new Insets(20));

        Label title = new Label("知识卡片");
        title.getStyleClass().add("knowledge-title");
        Label hint = new Label(
                "单击卡片或点“打开”按钮即可打开；右键编辑或删除。");
        hint.getStyleClass().add("knowledge-hint");
        VBox titleBox = new VBox(4, title, hint);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        FxKit.FButton addGroup = new FxKit.FButton("添加分组",
                e -> addGroup());
        FxKit.FButton addItem = new FxKit.FButton("添加条目",
                e -> addItem());
        FxKit.FButton dataDir = new FxKit.FButton("打开数据目录",
                e -> openDataDir());
        HBox header = new HBox(8, titleBox, spacer, addGroup, addItem,
                dataDir);
        header.setAlignment(Pos.CENTER_LEFT);

        ScrollPane scroll = new ScrollPane(groupsBox);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("knowledge-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        getChildren().addAll(header, scroll);
        refresh();
    }

    private void refresh() {
        groupsBox.getChildren().clear();
        if (store.getGroups().isEmpty()) {
            Label empty = new Label("还没有分组，先点右上角“添加分组”。");
            empty.getStyleClass().add("knowledge-empty");
            groupsBox.getChildren().add(empty);
            return;
        }
        for (int i = 0; i < store.getGroups().size(); i++) {
            groupsBox.getChildren().add(
                    groupSection(store.getGroups().get(i), i));
        }
    }

    private VBox groupSection(KnowledgeGroup group, int index) {
        Label order = new Label((index + 1) + ".");
        order.getStyleClass().add("knowledge-group-order");
        Label name = new Label(group.name);
        name.getStyleClass().add("knowledge-group-title");
        Label count = new Label(group.items.size() + " 项");
        count.getStyleClass().add("knowledge-count");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        MenuButton menu = new MenuButton("⋯");
        MenuItem edit = new MenuItem("编辑分组");
        edit.setOnAction(e -> editGroup(group));
        MenuItem delete = new MenuItem("删除分组");
        delete.setOnAction(e -> deleteGroup(group));
        menu.getItems().addAll(edit, delete);

        HBox header = new HBox(8, order, name, count, spacer, menu);
        header.setAlignment(Pos.CENTER_LEFT);

        FlowPane cards = new FlowPane(12, 12);
        if (group.items.isEmpty()) {
            Label empty = new Label("暂无条目");
            empty.getStyleClass().add("knowledge-empty");
            cards.getChildren().add(empty);
        } else {
            for (KnowledgeItem item : group.items) {
                cards.getChildren().add(itemCard(group, item));
            }
        }

        VBox section = new VBox(10, header, cards);
        section.getStyleClass().add("knowledge-section");
        return section;
    }

    private VBox itemCard(KnowledgeGroup group, KnowledgeItem item) {
        Label name = new Label(
                item.name.isBlank() ? "(未命名)" : item.name);
        name.getStyleClass().add("knowledge-item-name");
        name.setWrapText(true);
        name.setMaxWidth(200);

        Label meta = new Label(typeLabel(item.path));
        meta.getStyleClass().add("knowledge-meta");

        VBox textBox = new VBox(2, name, meta);
        HBox.setHgrow(textBox, Priority.ALWAYS);
        HBox top = new HBox(10, typeIcon(item.path), textBox);
        top.setAlignment(Pos.CENTER_LEFT);

        FxKit.FButton openButton = new FxKit.FButton("打开",
                e -> open(item.path));
        openButton.setMinWidth(70);
        HBox actions = new HBox(openButton);
        actions.setAlignment(Pos.CENTER_RIGHT);

        VBox card = new VBox(8, top, actions);
        card.getStyleClass().add("knowledge-card");
        card.setPrefWidth(280);
        Tooltip.install(card, new Tooltip(item.path));
        card.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY
                    && e.getClickCount() == 1
                    && !isButton(e.getTarget())) {
                open(item.path);
            }
        });

        ContextMenu menu = new ContextMenu();
        MenuItem edit = new MenuItem("编辑");
        edit.setOnAction(e -> editItem(group, item));
        MenuItem delete = new MenuItem("删除");
        delete.setOnAction(e -> deleteItem(group, item));
        menu.getItems().addAll(edit, delete);
        card.setOnContextMenuRequested(e ->
                menu.show(card, e.getScreenX(), e.getScreenY()));
        return card;
    }

    private void addGroup() {
        TextInputDialog dialog = new TextInputDialog();
        dialog.setTitle("添加分组");
        dialog.setHeaderText(null);
        dialog.setContentText("分组名称：");
        dialog.showAndWait().ifPresent(value -> {
            String name = value.trim();
            if (name.isEmpty()) {
                return;
            }
            if (findGroup(name) != null) {
                FxKit.alert("分组已存在");
                return;
            }
            store.addGroup(name);
            refresh();
        });
    }

    private void editGroup(KnowledgeGroup group) {
        int currentIndex = store.getGroups().indexOf(group);
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("编辑分组");
        ButtonType save = new ButtonType(
                "保存", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes()
                .addAll(save, ButtonType.CANCEL);

        TextField nameField = new TextField(group.name);
        TextField orderField = new TextField(
                String.valueOf(currentIndex + 1));
        orderField.setPrefColumnCount(4);

        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(10);
        grid.setPadding(new Insets(12));
        grid.add(new Label("名称："), 0, 0);
        grid.add(nameField, 1, 0);
        grid.add(new Label("序号："), 0, 1);
        grid.add(orderField, 1, 1);
        Label hint = new Label("序号就是分组排序，从 1 开始。");
        hint.getStyleClass().add("knowledge-hint");
        grid.add(hint, 1, 2);
        dialog.getDialogPane().setContent(grid);

        Button saveButton =
                (Button) dialog.getDialogPane().lookupButton(save);
        saveButton.addEventFilter(ActionEvent.ACTION, event -> {
            String name = nameField.getText().trim();
            if (name.isEmpty()) {
                FxKit.alert("分组名称不能为空");
                event.consume();
                return;
            }
            KnowledgeGroup existing = findGroup(name);
            if (existing != null && existing != group) {
                FxKit.alert("分组名已存在");
                event.consume();
                return;
            }
            try {
                int order = Integer.parseInt(orderField.getText().trim());
                if (order < 1 || order > store.getGroups().size()) {
                    FxKit.alert("序号范围是 1 到 "
                            + store.getGroups().size());
                    event.consume();
                }
            } catch (NumberFormatException e) {
                FxKit.alert("序号必须是数字");
                event.consume();
            }
        });

        dialog.showAndWait().ifPresent(result -> {
            if (result != save) {
                return;
            }
            String name = nameField.getText().trim();
            int order = Integer.parseInt(orderField.getText().trim());
            group.name = name;
            int newIndex = Math.min(order - 1,
                    store.getGroups().size() - 1);
            if (newIndex != currentIndex) {
                store.getGroups().remove(currentIndex);
                store.getGroups().add(newIndex, group);
            }
            store.save();
            refresh();
        });
    }

    private void deleteGroup(KnowledgeGroup group) {
        if (!group.items.isEmpty()) {
            FxKit.alert("分组不为空，先把条目移到其他分组或删除条目");
            return;
        }
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION,
                "删除分组“" + group.name + "”？",
                ButtonType.OK, ButtonType.CANCEL);
        alert.setHeaderText(null);
        if (alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) {
            store.getGroups().remove(group);
            store.save();
            refresh();
        }
    }

    private void addItem() {
        if (store.getGroups().isEmpty()) {
            FxKit.alert("请先添加一个分组");
            return;
        }
        showItemDialog(null, null);
    }

    private void editItem(KnowledgeGroup group, KnowledgeItem item) {
        showItemDialog(group, item);
    }

    private void deleteItem(KnowledgeGroup group, KnowledgeItem item) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION,
                "删除条目“" + item.name + "”？",
                ButtonType.OK, ButtonType.CANCEL);
        alert.setHeaderText(null);
        if (alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) {
            group.items.remove(item);
            store.save();
            refresh();
        }
    }

    private void showItemDialog(KnowledgeGroup sourceGroup,
                                KnowledgeItem item) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(item == null ? "添加条目" : "编辑条目");
        ButtonType save = new ButtonType(
                "保存", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes()
                .addAll(save, ButtonType.CANCEL);

        TextField nameField = new TextField(
                item == null ? "" : item.name);
        TextField pathField = new TextField(
                item == null ? "" : item.path);
        pathField.setPrefWidth(420);

        ComboBox<String> groupBox = new ComboBox<>();
        for (KnowledgeGroup group : store.getGroups()) {
            groupBox.getItems().add(group.name);
        }
        int groupIndex = sourceGroup == null
                ? 0 : store.getGroups().indexOf(sourceGroup);
        groupBox.getSelectionModel().select(Math.max(groupIndex, 0));

        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(10);
        grid.setPadding(new Insets(12));
        grid.add(new Label("名称："), 0, 0);
        grid.add(nameField, 1, 0);
        grid.add(new Label("路径："), 0, 1);
        grid.add(pathField, 1, 1);
        grid.add(new Label("分组："), 0, 2);
        grid.add(groupBox, 1, 2);
        Label hint = new Label("路径可以手动输入，不存在也允许保存。");
        hint.getStyleClass().add("knowledge-hint");
        grid.add(hint, 1, 3);
        dialog.getDialogPane().setContent(grid);

        Button saveButton =
                (Button) dialog.getDialogPane().lookupButton(save);
        saveButton.addEventFilter(ActionEvent.ACTION, event -> {
            if (nameField.getText().trim().isEmpty()
                    || pathField.getText().trim().isEmpty()) {
                FxKit.alert("名称和路径不能为空");
                event.consume();
            }
        });

        dialog.showAndWait().ifPresent(result -> {
            if (result != save) {
                return;
            }
            String name = nameField.getText().trim();
            String path = normalizePath(pathField.getText());
            KnowledgeGroup target = findGroup(groupBox.getValue());
            if (target == null) {
                return;
            }
            if (item == null) {
                target.items.add(new KnowledgeItem(name, path));
            } else {
                item.name = name;
                item.path = path;
                if (target != sourceGroup) {
                    sourceGroup.items.remove(item);
                    target.items.add(item);
                }
            }
            store.save();
            refresh();
        });
    }

    private KnowledgeGroup findGroup(String name) {
        for (KnowledgeGroup group : store.getGroups()) {
            if (group.name.equals(name)) {
                return group;
            }
        }
        return null;
    }

    private void openDataDir() {
        try {
            Files.createDirectories(ConfigStore.CONFIG_DIR_PATH);
        } catch (IOException e) {
            FxKit.alert("无法创建数据目录: " + e.getMessage());
            return;
        }
        open(ConfigStore.CONFIG_DIR_PATH.toString());
    }

    private void open(String path) {
        File file = new File(expandHome(path));
        if (!file.exists()) {
            FxKit.alert("路径不存在，请右键编辑后重试");
            return;
        }
        try {
            if (Desktop.isDesktopSupported()
                    && Desktop.getDesktop().isSupported(
                    Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(file);
                return;
            }
        } catch (Exception ignored) {
        }
        try {
            if (OsUtil.isMac()) {
                new ProcessBuilder("open", file.getAbsolutePath()).start();
            } else {
                new ProcessBuilder("rundll32",
                        "url.dll,FileProtocolHandler",
                        file.getAbsolutePath()).start();
            }
        } catch (IOException e) {
            FxKit.alert("打开失败: " + e.getMessage());
        }
    }

    private boolean isButton(EventTarget target) {
        Node node = target instanceof Node ? (Node) target : null;
        while (node != null) {
            if (node instanceof Button) {
                return true;
            }
            node = node.getParent();
        }
        return false;
    }

    private String typeLabel(String path) {
        try {
            Path target = Path.of(expandHome(path));
            if (!Files.exists(target)) {
                return "路径不存在";
            }
            if (Files.isDirectory(target)) {
                return "文件夹";
            }
            String ext = extension(target);
            return ext.isEmpty() ? "文件" : ext.toUpperCase() + " 文件";
        } catch (Exception e) {
            return "路径无效";
        }
    }

    private Node typeIcon(String path) {
        try {
            Path target = Path.of(expandHome(path));
            return KnowledgeIcons.tile(iconType(target));
        } catch (Exception e) {
            return KnowledgeIcons.tile("file");
        }
    }

    private String iconType(Path target) {
        if (Files.isDirectory(target)) {
            return "folder";
        }
        return switch (extension(target)) {
            case "md", "markdown" -> "md";
            case "doc", "docx" -> "doc";
            case "xls", "xlsx", "csv" -> "xls";
            case "pdf" -> "pdf";
            case "ppt", "pptx" -> "ppt";
            case "txt" -> "txt";
            case "drawio", "dio" -> "draw";
            case "png", "jpg", "jpeg", "gif", "webp", "svg",
                 "bmp", "tif", "tiff" -> "image";
            case "zip", "tar", "gz", "tgz", "7z", "rar" -> "zip";
            default -> "file";
        };
    }

    private String extension(Path target) {
        Path name = target.getFileName();
        if (name == null) {
            return "";
        }
        String text = name.toString();
        int dot = text.lastIndexOf('.');
        if (dot <= 0 || dot == text.length() - 1) {
            return "";
        }
        return text.substring(dot + 1).toLowerCase();
    }

    private String normalizePath(String path) {
        String expanded = expandHome(path.trim());
        try {
            return Path.of(expanded).toAbsolutePath().normalize().toString();
        } catch (Exception e) {
            return expanded;
        }
    }

    private static String expandHome(String path) {
        if (path.startsWith("~/")) {
            return System.getProperty("user.home") + path.substring(1);
        }
        return path;
    }
}
