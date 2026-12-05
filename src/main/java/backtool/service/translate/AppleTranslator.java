package backtool.service.translate;

import backtool.util.OsUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Apple system translation engine.
 * Loads the standalone pl-apple-trans dylib (at_translate C ABI)
 * via JNA; macOS only, silently unavailable on other platforms.
 *
 * Dylib lookup order:
 *   1. packaged app: bin/ directory next to the main jar
 *      (BackTool.app/Contents/app/bin, staged by build-app.sh)
 *   2. dev fallback: SwiftPM build output written by the
 *      library's own build.sh (~/build/pl-apple-trans/release)
 */
public final class AppleTranslator implements Translator {

    /** JNA binding: the entire FFI surface is this interface */
    private interface AppleTransLib extends Library {
        // json array in, json array out, timeout in ms
        int at_translate(String textsJson, Memory out,
                         int outLen, int timeoutMs);
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int TIMEOUT_MS = 5000;
    private static final int OUT_BUFFER_SIZE = 64 * 1024;

    private static volatile AppleTransLib lib = null;
    private static volatile boolean loadAttempted = false;

    public AppleTranslator() {
        ensureLoaded();
    }

    /** Load the dylib once; safe to call repeatedly */
    private static synchronized void ensureLoaded() {
        if (loadAttempted || !OsUtil.isMac()) {
            return;
        }
        loadAttempted = true;
        Path dylib = findDylib();
        if (dylib == null) {
            System.err.println("[translate] libAppleTrans.dylib 未找到，苹果翻译引擎不可用");
            return;
        }
        try {
            lib = Native.load(dylib.toAbsolutePath().toString(),
                    AppleTransLib.class);
        } catch (Throwable t) {
            System.err.println("[translate] dylib 加载失败: " + t);
        }
    }

    private static Path findDylib() {
        // 1. packaged app: bin/ next to the main jar inside the bundle
        try {
            Path jar = Path.of(AppleTranslator.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI());
            Path bundled = jar.getParent().resolve("bin/libAppleTrans.dylib");
            if (Files.exists(bundled)) {
                return bundled;
            }
        } catch (Exception ignored) {
            // not running from a jar (IDE dev launch), try fallback
        }
        // 2. dev fallback: library's SwiftPM build output directory
        Path dev = Path.of(System.getProperty("user.home"),
                "build/pl-apple-trans/release/libAppleTrans.dylib");
        return Files.exists(dev) ? dev : null;
    }

    @Override
    public String name() {
        return "苹果";
    }

    @Override
    public boolean isAvailable() {
        ensureLoaded();
        return OsUtil.isMac() && lib != null;
    }

    @Override
    public String translate(String text) throws Exception {
        AppleTransLib l = lib;
        if (l == null) {
            throw new IllegalStateException("dylib not loaded");
        }

        String input = MAPPER.writeValueAsString(List.of(text));
        Memory out = new Memory(OUT_BUFFER_SIZE);
        int rc = l.at_translate(input, out,
                (int) out.size(), TIMEOUT_MS);
        if (rc != 0) {
            throw new IllegalStateException("苹果翻译失败，返回码 " + rc);
        }

        String json = out.getString(0, "UTF-8");
        String[] results = MAPPER.readValue(json, String[].class);
        if (results.length == 0 || results[0].isBlank()) {
            throw new IllegalStateException("苹果翻译未返回结果");
        }
        return results[0];
    }
}
