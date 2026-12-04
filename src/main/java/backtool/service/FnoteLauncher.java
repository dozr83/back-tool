package backtool.service;

import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 在同一个 JVM 内，用隔离的 URLClassLoader 加载 fnote 的瘦 jar + 依赖 jar，
 * 反射启动 / 关闭 Spring Boot 应用。
 *
 * fnote 与 backtool 的 classpath 完全隔离（parent 用 platformClassLoader），
 * 互不干扰；fnote 独立打包，backtool 只在运行时按路径加载。
 */
public class FnoteLauncher {

    private static final String MAIN_CLASS = "fnote2.Fnote2Application";
    private static final String SPRING_APP_CLASS = "org.springframework.boot.SpringApplication";

    private URLClassLoader classLoader;
    private Object context;

    public boolean isRunning() {
        return context != null;
    }

    /** 启动 fnote 服务，返回是否成功 */
    public synchronized boolean start(Path fnoteDir) throws Exception {
        if (isRunning()) {
            return true;
        }
        Path thinJar = fnoteDir.resolve("fnote-web.jar");
        Path depsDir = fnoteDir.resolve("deps");
        if (!Files.exists(thinJar) || !Files.isDirectory(depsDir)) {
            throw new IllegalStateException("找不到 fnote jar 目录：" + fnoteDir
                    + "（需要 fnote-web.jar 和 deps/）");
        }

        List<URL> urls = new ArrayList<>();
        urls.add(thinJar.toUri().toURL());
        try (var stream = Files.list(depsDir)) {
            stream.filter(p -> p.toString().endsWith(".jar"))
                    .sorted()
                    .forEach(p -> {
                        try { urls.add(p.toUri().toURL()); }
                        catch (Exception e) { throw new RuntimeException(e); }
                    });
        }

        // 开始捕获控制台日志，供日志面板查看
        FnoteLogCapture.get().start();

        // parent 用 platformClassLoader：与 backtool 的 classpath 彻底隔离
        classLoader = new URLClassLoader(urls.toArray(URL[]::new),
                ClassLoader.getPlatformClassLoader());
        Thread.currentThread().setContextClassLoader(classLoader);

        Class<?> appClass = classLoader.loadClass(MAIN_CLASS);
        Class<?> springAppClass = classLoader.loadClass(SPRING_APP_CLASS);
        Method run = springAppClass.getMethod("run", Class.class, String[].class);
        context = run.invoke(null, appClass, (Object) new String[0]);
        return true;
    }

    /** 关闭 fnote 服务 */
    public synchronized void stop() throws Exception {
        if (context != null) {
            Method close = context.getClass().getMethod("close");
            close.invoke(context);
            context = null;
        }
        if (classLoader != null) {
            classLoader.close();
            classLoader = null;
        }
        Thread.currentThread().setContextClassLoader(ClassLoader.getSystemClassLoader());
        // 停止捕获，恢复原始 System.out/err
        FnoteLogCapture.get().stop();
    }
}
