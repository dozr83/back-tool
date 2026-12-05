package backtool.service.translate;

/**
 * Translation engine abstraction.
 * Implementations must be thread-safe: translate() runs on
 * worker threads and engines are invoked concurrently.
 */
public interface Translator {

    /** Display name shown in the popup next to the result */
    String name();

    /**
     * Whether this engine can run on the current machine.
     * Engines that return false are skipped entirely:
     * no request, no popup section.
     */
    boolean isAvailable();

    /**
     * Translate English text to Chinese.
     *
     * @return translated text, never null
     * @throws Exception on network/timeout/parsing failure
     */
    String translate(String text) throws Exception;
}
