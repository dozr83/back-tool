package backtool.service.translate;

import backtool.service.ConfigStore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;

/**
 * Baidu translate engine (HTTP + MD5 sign).
 * Reads keys from ConfigStore; JSON is parsed with Jackson.
 */
public final class BaiduTranslator implements Translator {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final String appId;
    private final String secret;

    public BaiduTranslator() {
        this.appId = ConfigStore.PROPERTIES
                .getProperty("baidu.trans.appid", "");
        this.secret = ConfigStore.PROPERTIES
                .getProperty("baidu.trans.secret", "");
    }

    @Override
    public String name() {
        return "百度";
    }

    @Override
    public boolean isAvailable() {
        return !appId.isBlank() && !secret.isBlank();
    }

    @Override
    public String translate(String text) throws Exception {
        String salt = String.valueOf(System.currentTimeMillis());
        String sign = md5(appId + text + salt + secret);

        String url = String.format(
                "https://fanyi-api.baidu.com/api/trans/vip/translate"
                        + "?q=%s&from=en&to=zh&appid=%s&salt=%s&sign=%s",
                URLEncoder.encode(text, StandardCharsets.UTF_8),
                appId,
                salt,
                sign
        );

        HttpResponse<String> resp = HTTP.send(
                HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofSeconds(6))
                        .build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
        );

        JsonNode root = MAPPER.readTree(resp.body());
        JsonNode dst = root.path("trans_result").path(0).path("dst");
        if (dst.isMissingNode() || dst.asText().isBlank()) {
            String code = root.path("error_code").asText("");
            throw new IllegalStateException(
                    code.isBlank()
                            ? "百度翻译未返回结果"
                            : "百度翻译失败，错误码 " + code
            );
        }
        return dst.asText();
    }

    private String md5(String input) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(digest);
    }
}
