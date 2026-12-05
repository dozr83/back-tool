package backtool.ui.pane;

import backtool.service.translate.AppleTranslator;
import backtool.service.translate.BaiduTranslator;
import backtool.service.translate.Translator;
import backtool.util.OsUtil;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.awt.*;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import javax.swing.*;

/**
 * 自动翻译组件
 * 双引擎并行：macOS 上苹果系统翻译与百度翻译对照展示，
 * Windows 上仅百度。密钥从ConfigStore配置文件统一读取
 */
public class AutoTranslatorPane extends BorderPane {

    // 可用引擎在构造时确定一次
    private final List<Translator> engines = new ArrayList<>();
    private final boolean ttsEnabled;

    // 状态标记
    private volatile boolean isListening = false;
    private Thread listenThread = null;
    private String lastCopy = "";

    // UI组件
    private Button btnStart;
    private Button btnStop;
    private Label statusLabel;

    public AutoTranslatorPane() {
        setPadding(new Insets(10));

        // 引擎注册：苹果引擎仅 macOS 且 dylib 可加载时可用
        AppleTranslator apple = new AppleTranslator();
        if (apple.isAvailable()) {
            engines.add(apple);
        }
        BaiduTranslator baidu = new BaiduTranslator();
        if (baidu.isAvailable()) {
            engines.add(baidu);
        }
        ttsEnabled = OsUtil.isMac();

        // 顶部按钮区
        HBox buttonBox = new HBox(10);
        buttonBox.setPadding(new Insets(0, 0, 10, 0));

        btnStart = new Button("开始监听");
        btnStart.setPrefWidth(120);
        btnStart.setOnAction(e -> startListen());

        btnStop = new Button("停止监听");
        btnStop.setPrefWidth(120);
        btnStop.setDisable(true);
        btnStop.setOnAction(e -> stopListen());

        buttonBox.getChildren().addAll(btnStart, btnStop);
        setTop(buttonBox);

        // 中间状态区
        VBox statusBox = new VBox(10);
        statusLabel = new Label("✅ 翻译工具已就绪，点击「开始监听」启用");
        statusLabel.getStyleClass().add("status-label");
        statusBox.getChildren().add(statusLabel);
        setCenter(statusBox);
    }

    private void startListen() {
        // 先检查是否有可用引擎
        if (engines.isEmpty()) {
            updateStatus("⚠️ 无可用翻译引擎：请配置百度密钥或检查苹果翻译环境");
            return;
        }

        if (isListening) {
            updateStatus("⚠️ 已经在监听中了");
            return;
        }

        isListening = true;
        btnStart.setDisable(true);
        btnStop.setDisable(false);
        updateStatus("✅ 已开启自动翻译，复制英文即可自动翻译+朗读");

        // 启动剪贴板监听线程
        listenThread = new Thread(() -> {
            Clipboard cb = Toolkit.getDefaultToolkit().getSystemClipboard();
            while (isListening && !Thread.currentThread().isInterrupted()) {
                try {
                    Transferable t = cb.getContents(null);
                    if (t.isDataFlavorSupported(DataFlavor.stringFlavor)) {
                        String text = (String) t.getTransferData(DataFlavor.stringFlavor);
                        // 只处理英文，避免重复触发
                        if (!text.equals(lastCopy) && text.matches(".*[a-zA-Z]{3,}.*")) {
                            lastCopy = text;
                            translate(text);
                        }
                    }
                    Thread.sleep(1000);
                } catch (Exception ignored) {}
            }
        });
        listenThread.start();
    }

    /**
     * 停止监听剪贴板
     */
    private void stopListen() {
        if (!isListening) {
            updateStatus("⚠️ 还没开启监听呢");
            return;
        }

        isListening = false;
        if (listenThread != null) {
            listenThread.interrupt();
            listenThread = null;
        }

        btnStart.setDisable(false);
        btnStop.setDisable(true);
        updateStatus("⏹️ 已关闭自动翻译");
    }

    /**
     * 核心翻译逻辑：每个引擎独立一个线程，谁先回来谁先填，
     * 另一个回来再刷新一次，互不等待
     */
    private void translate(String text) {
        // 1. 系统原生朗读
        // Only macOS has the say command.
        if (ttsEnabled) {
            try {
                Runtime.getRuntime().exec(new String[]{"say", text});
            } catch (Exception ignored) {}
        }

        // 2. 弹窗立即弹出（占位"翻译中…"），结果回来各自回填
        List<JLabel> labels = showPopup();
        for (int i = 0; i < engines.size(); i++) {
            Translator engine = engines.get(i);
            JLabel label = labels.get(i);
            CompletableFuture.runAsync(() -> {
                String result;
                try {
                    result = engine.translate(text);
                } catch (Throwable e) {
                    result = "（获取失败）";
                }
                final String r = result;
                SwingUtilities.invokeLater(() -> label.setText(engine.name() + "：" + r));
            });
        }
        updateStatus("🔄 正在翻译: " + text);
    }

    /**
     * 右上角翻译结果弹窗：每个可用引擎一行，几秒后自动消失
     * ✅ 修复乱码：指定系统中文字体
     */
    private List<JLabel> showPopup() {
        List<JLabel> labels = new ArrayList<>();
        Runnable create = () -> {
            JWindow win = new JWindow();
            win.setSize(360, engines.size() * 50 + 20);
            Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
            win.setLocation(screen.width - 380, 30);

            JPanel panel = new JPanel();
            panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
            for (Translator engine : engines) {
                JLabel label = new JLabel(engine.name() + "：翻译中…");
                label.setFont(new Font("PingFang SC", Font.PLAIN, 14));
                label.setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
                panel.add(label);
                labels.add(label);
            }
            win.add(panel);
            win.setAlwaysOnTop(true);
            win.setVisible(true);
            new Timer(8000, e -> win.dispose()).start();
        };
        if (SwingUtilities.isEventDispatchThread()) {
            create.run();
        } else {
            try {
                SwingUtilities.invokeAndWait(create);
            } catch (Exception e) {
                throw new IllegalStateException("无法显示翻译弹窗", e);
            }
        }
        return labels;
    }

    /**
     * 更新状态文字
     */
    private void updateStatus(String text) {
        Platform.runLater(() -> statusLabel.setText(text));
    }
}