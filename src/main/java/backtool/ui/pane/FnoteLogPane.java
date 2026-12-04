package backtool.ui.pane;

import backtool.service.FnoteLogCapture;
import backtool.ui.component.FxKit;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.List;

/**
 * Fnote 服务日志面板：实时显示 fnote 控制台输出（捕获 System.out/err）。
 * 自动刷新，可暂停/清空。
 */
public class FnoteLogPane extends BorderPane {

    private final FxKit.LogTextArea logArea = new FxKit.LogTextArea();
    private final CheckBox autoScrollBox = new CheckBox("自动滚动");
    private int lastLineCount = -1;

    public FnoteLogPane() {
        setPadding(new Insets(10));

        logArea.setEditable(false);
        logArea.setStyle("-fx-font-family: Menlo; -fx-font-size: 12px;");
        setCenter(logArea);

        Button clearBtn = new Button("清空日志");
        clearBtn.setOnAction(e -> {
            FnoteLogCapture.get().clear();
            logArea.clear();
            lastLineCount = 0;
        });
        autoScrollBox.setSelected(true);
        Label tip = new Label("显示 fnote 服务启动后打印的控制台日志（最多保留 2000 行）");
        FlowPane top = new FlowPane();
        top.setHgap(10);
        top.setVgap(5);
        top.getChildren().addAll(clearBtn, autoScrollBox, tip);
        setTop(new VBox(5, top));

        // 每 500ms 刷新一次
        Timeline refresh = new Timeline(new KeyFrame(Duration.millis(500), e -> refresh()));
        refresh.setCycleCount(Animation.INDEFINITE);
        refresh.play();
    }

    private void refresh() {
        List<String> lines = FnoteLogCapture.get().getLines();
        if (lines.size() < lastLineCount) {
            // 被清空过，重新全量显示
            logArea.clear();
            lastLineCount = 0;
        }
        if (lines.size() > lastLineCount) {
            StringBuilder sb = new StringBuilder();
            for (int i = Math.max(0, lastLineCount); i < lines.size(); i++) {
                sb.append(lines.get(i)).append('\n');
            }
            logArea.appendText(sb.toString());
            lastLineCount = lines.size();
            if (autoScrollBox.isSelected()) {
                logArea.setScrollTop(Double.MAX_VALUE);
            }
        }
    }
}
