package backtool.service;

import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;

/**
 * 捕获 System.out/System.err 到内存环形缓冲，供日志面板查看。
 * fnote 与 backtool 在同一个 JVM，fnote 控制台输出（log4j2 Console）走 System.out，
 * 重定向后即可在 JavaFX 面板里实时看到。
 */
public class FnoteLogCapture {

    private static final int MAX_LINES = 2000;
    private static final FnoteLogCapture INSTANCE = new FnoteLogCapture();

    private final Queue<String> lines = new ArrayDeque<>();
    private PrintStream originalOut;
    private PrintStream originalErr;
    private boolean capturing = false;

    public static FnoteLogCapture get() {
        return INSTANCE;
    }

    /** 开始捕获（保存原始流，替换为捕获流） */
    public synchronized void start() {
        if (capturing) {
            return;
        }
        originalOut = System.out;
        originalErr = System.err;
        System.setOut(new CaptureStream(originalOut));
        System.setErr(new CaptureStream(originalErr));
        capturing = true;
    }

    /** 停止捕获，恢复原始流 */
    public synchronized void stop() {
        if (!capturing) {
            return;
        }
        System.setOut(originalOut);
        System.setErr(originalErr);
        capturing = false;
    }

    public synchronized boolean isCapturing() {
        return capturing;
    }

    /** 获取当前缓冲的所有行（快照） */
    public synchronized List<String> getLines() {
        return List.copyOf(lines);
    }

    public synchronized void clear() {
        lines.clear();
    }

    private synchronized void addLine(String line) {
        lines.add(line);
        while (lines.size() > MAX_LINES) {
            lines.poll();
        }
    }

    /** 捕获流：原样透传给原输出，同时按行写入缓冲 */
    private class CaptureStream extends PrintStream {
        private final StringBuilder pending = new StringBuilder();

        CaptureStream(PrintStream original) {
            super(original, true, StandardCharsets.UTF_8);
        }

        @Override
        public void write(byte[] buf, int off, int len) {
            String chunk = new String(buf, off, len, StandardCharsets.UTF_8);
            appendChunk(chunk);
            super.write(buf, off, len);
        }

        @Override
        public void write(int b) {
            appendChunk(String.valueOf((char) b));
            super.write(b);
        }

        private void appendChunk(String chunk) {
            for (int i = 0; i < chunk.length(); i++) {
                char c = chunk.charAt(i);
                if (c == '\n') {
                    addLine(pending.toString());
                    pending.setLength(0);
                } else if (c != '\r') {
                    pending.append(c);
                }
            }
        }
    }
}
