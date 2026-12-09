package com.sheepsolver;

import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.http.HttpContent;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpObject;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.HttpResponse;
import io.netty.handler.codec.http.LastHttpContent;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.NullMarked;
import org.littleshoot.proxy.HttpFilters;
import org.littleshoot.proxy.HttpFiltersAdapter;
import org.littleshoot.proxy.HttpFiltersSourceAdapter;
import org.littleshoot.proxy.HttpProxyServer;
import org.littleshoot.proxy.impl.DefaultHttpProxyServer;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class SheepProxyService {

    private static final int PROXY_PORT = 8899;
    private static final String GAME_DOMAIN = "easygame2021.com";
    private static final Path CA_DIRECTORY = Path.of(System.getProperty("user.home"), ".sheepsolver");
    private static final Path CA_KEY_STORE = CA_DIRECTORY.resolve("proxy-ca.p12");
    private static final Path CA_CERTIFICATE = CA_DIRECTORY.resolve("proxy-ca.cer");
    private static final Path OPAQUE_CAPTURE_DIRECTORY = CA_DIRECTORY.resolve("captures").resolve("opaque");
    private static final AtomicLong OPAQUE_CAPTURE_SEQUENCE = new AtomicLong();
    private static final Pattern SENSITIVE_JSON_VALUE = Pattern.compile(
            "(?i)(\"#?(?:access_?token|refresh_?token|token|session(?:_?id|_?key)?|authorization|cookie|open_?id|device_?id|account_?id|user_?id|distinct_?id|uuid|uid|player_?id|game_?id|activity_?id|nickname|avatar|contact_?name|secret|encrypt_?key|iv|phone|mobile|email)\"\\s*:\\s*)(\"(?:\\\\.|[^\"\\\\])*\"|[^,}\\]]+)");
    private static final Pattern SENSITIVE_QUERY_VALUE = Pattern.compile(
            "(?i)((?:^|[?&])(?:access_?token|refresh_?token|token|session(?:_?id|_?key)?|authorization|cookie|open_?id|device_?id|account_?id|user_?id|uid|player_?id|game_?id|activity_?id|secret|ticket|auth|t)=)[^&\\s]+");

    private HttpProxyServer proxyServer;
    private final com.sheepsolver.board.BoardCaptureService boardCaptureService;

    public SheepProxyService(com.sheepsolver.board.BoardCaptureService boardCaptureService) {
        this.boardCaptureService = boardCaptureService;
    }

    public boolean caKeyStoreExists() {
        return Files.exists(CA_KEY_STORE);
    }

    public void startProxy(char[] caPassword) {
        if (proxyServer != null) {
            log.info("LittleProxy 已在运行：{}", proxyServer.getListenAddress());
            return;
        }

        SheepMitmManager mitmManager = new SheepMitmManager(
                CA_KEY_STORE,
                CA_CERTIFICATE,
                caPassword);
        try {
            if (!mitmManager.isTrustedByWindows()) {
                throw new IllegalStateException("当前 MITM CA 尚未安装到 Windows 受信任根证书库。请先导入："
                        + CA_CERTIFICATE.toAbsolutePath() + "，再启动代理。");
            }
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("无法检查 Windows 根证书库，暂不启动 MITM 代理", e);
        }

        proxyServer = DefaultHttpProxyServer.bootstrap()
                .withAddress(new InetSocketAddress("127.0.0.1", PROXY_PORT))
                .withManInTheMiddle(mitmManager)
                .withFiltersSource(new HttpFiltersSourceAdapter() {
                    @Override
                    public HttpFilters filterRequest(@NonNull HttpRequest originalRequest, @NonNull ChannelHandlerContext ctx) {
                        return createTrafficFilter(originalRequest, ctx);
                    }
                })
                .start();
        log.info("LittleProxy 已启动，监听地址：{}", proxyServer.getListenAddress());
    }

    private HttpFilters createTrafficFilter(HttpRequest originalRequest, ChannelHandlerContext ctx) {
        String host = originalRequest.headers().get(HttpHeaderNames.HOST, "unknown-host");
        boolean captureGameTraffic = isGameHost(host);
        String target = SENSITIVE_QUERY_VALUE.matcher(originalRequest.uri()).replaceAll("$1[REDACTED]");
        String requestLabel = originalRequest.method() + " " + host + target;
        String requestContentType = originalRequest.headers().get(HttpHeaderNames.CONTENT_TYPE, "");
        String requestContentEncoding = originalRequest.headers().get(HttpHeaderNames.CONTENT_ENCODING, "");
        boolean websocketUpgrade = originalRequest.headers()
                .contains(HttpHeaderNames.CONNECTION, "Upgrade", true)
                && originalRequest.headers().contains(HttpHeaderNames.UPGRADE, "websocket", true);

        return new HttpFiltersAdapter(originalRequest, ctx) {
            private final ByteArrayOutputStream requestBody = new ByteArrayOutputStream();
            private final ByteArrayOutputStream responseBody = new ByteArrayOutputStream();
            private long requestBodySize;
            private long responseBodySize;
            private String responseContentType = "";
             private String responseContentEncoding = "";
            private int responseStatus;

            @Override
            public HttpResponse proxyToServerRequest(@NonNull HttpObject httpObject) {
                if (websocketUpgrade && httpObject instanceof HttpRequest request) {
                    // LittleProxy removes hop-by-hop headers before this hook; restore them so the
                    // game server receives a valid WebSocket handshake instead of a plain GET.
                    request.headers().set(HttpHeaderNames.CONNECTION, "Upgrade");
                    request.headers().set(HttpHeaderNames.UPGRADE, "websocket");
                    if (captureGameTraffic) {
                        log.info("恢复并转发 WebSocket Upgrade：{}", requestLabel);
                    }
                }
                return null;
            }

            @Override
            public HttpResponse clientToProxyRequest(@NonNull HttpObject httpObject) {
                if (captureGameTraffic && httpObject instanceof HttpRequest) {
                    log.info("HTTP 请求：{}", requestLabel);
                }
                if (captureGameTraffic && httpObject instanceof HttpContent content) {
                    requestBodySize += appendContent(requestBody, content.content());
                    if (httpObject instanceof LastHttpContent && log.isInfoEnabled()) {
                        logPayload("请求载荷", requestLabel, requestBody, requestBodySize, requestContentType,
                                requestContentEncoding);
                    }
                }
                return null;
            }

            @Override
            public @NullMarked HttpObject serverToProxyResponse(HttpObject httpObject) {
                if (httpObject instanceof HttpResponse response) {
                    responseStatus = response.status().code();
                    responseContentType = response.headers().get(HttpHeaderNames.CONTENT_TYPE, "");
                    responseContentEncoding = response.headers().get(HttpHeaderNames.CONTENT_ENCODING, "");
                    if (captureGameTraffic) {
                        log.info("HTTP 响应：{} {} | Content-Type={} | Content-Encoding={}",
                                response.status(), requestLabel, responseContentType, responseContentEncoding);
                    }
                }
                if (captureGameTraffic && httpObject instanceof HttpContent content) {
                    responseBodySize += appendContent(responseBody, content.content());
                    if (httpObject instanceof LastHttpContent) {
                        byte[] body = responseBody.toByteArray();
                        if (log.isInfoEnabled()) {
                            logPayload("响应载荷", requestLabel, responseBody, responseBodySize, responseContentType,
                                    responseContentEncoding);
                        }
                        if (captureGameTraffic && requestLabel.contains("/sheep/v1/game/world/game_start")) {
                            try {
                                byte[] decoded = decodeContentEncoding(body, responseContentEncoding);
                                boardCaptureService.acceptWorldGameStartResponse(
                                        new String(decoded, StandardCharsets.UTF_8));
                            } catch (IOException e) {
                                log.warn("world/game_start 响应解压失败：{}", e.getMessage());
                            }
                        }
                        if (captureGameTraffic
                                && requestLabel.contains("cat-match-static.easygame2021.com/maps/")) {
                            boardCaptureService.acceptWorldMapResponse(requestLabel, responseStatus, body);
                        }
                        if (captureGameTraffic && requestLabel.matches(".*?/sheep/v1/game/map_info_ex(?:\\?.*)?$")) {
                            try {
                                byte[] decoded = decodeContentEncoding(body, responseContentEncoding);
                                boardCaptureService.acceptMapInfoResponse(new String(decoded, StandardCharsets.UTF_8));
                            } catch (IOException e) {
                                log.warn("map_info_ex 响应解压失败：{}", e.getMessage());
                            }
                        }
                    }
                }
                return httpObject;
            }
        };
    }

    private static boolean isGameHost(String hostHeader) {
        String host = hostHeader.trim().toLowerCase(Locale.ROOT);
        if (host.startsWith("[")) {
            int closingBracket = host.indexOf(']');
            if (closingBracket >= 0) host = host.substring(0, closingBracket + 1);
        } else {
            int colon = host.lastIndexOf(':');
            if (colon >= 0 && host.indexOf(':') == colon) host = host.substring(0, colon);
        }
        return host.equals(GAME_DOMAIN) || host.endsWith("." + GAME_DOMAIN);
    }

    private static int appendContent(ByteArrayOutputStream target, ByteBuf content) {
        int length = content.readableBytes();
        if (length > 0) {
            byte[] bytes = new byte[length];
            content.getBytes(content.readerIndex(), bytes);
            target.writeBytes(bytes);
        }
        return content.readableBytes();
    }

    private static void logPayload(String label, String requestLabel, ByteArrayOutputStream body, long totalSize,
                                   String contentType, String contentEncoding) {
        byte[] raw = body.toByteArray();
        byte[] decoded;
        try {
            decoded = decodeContentEncoding(raw, contentEncoding);
        } catch (IOException e) {
            logOpaquePayload(label, requestLabel, raw, totalSize, contentType, contentEncoding,
                    "解码失败：" + e.getMessage());
            return;
        }

        String text = decodeUtf8Text(decoded);
        if (text == null) {
            logOpaquePayload(label, requestLabel, raw, totalSize, contentType, contentEncoding, "二进制载荷");
            return;
        }
        text = SENSITIVE_JSON_VALUE.matcher(text).replaceAll("$1\"[REDACTED]\"");
        text = SENSITIVE_QUERY_VALUE.matcher(text).replaceAll("$1[REDACTED]");
        log.info("{} [{}]：{} 字节 | Content-Type={} | Content-Encoding={} | 正文={}",
                label, requestLabel, totalSize, contentType, contentEncoding, text);
    }

    private static void logOpaquePayload(String label, String requestLabel, byte[] raw, long totalSize,
                                         String contentType, String contentEncoding, String description) {
        String file = "未保存";
        try {
            Files.createDirectories(OPAQUE_CAPTURE_DIRECTORY);
            String fileName = "%d-%06d.bin".formatted(System.currentTimeMillis(),
                    OPAQUE_CAPTURE_SEQUENCE.incrementAndGet());
            Path captureFile = OPAQUE_CAPTURE_DIRECTORY.resolve(fileName);
            Files.write(captureFile, raw);
            file = captureFile.toString();
        } catch (IOException e) {
            log.warn("二进制载荷写入失败：{}", e.getMessage());
        }
        log.info("{} [{}]：{} 字节 | Content-Type={} | Content-Encoding={} | {} | SHA-256={} | 前 32 字节 HEX={} | 文件={}",
                label, requestLabel, totalSize, contentType, contentEncoding, description,
                sha256(raw), hexPrefix(raw), file);
    }

    private static byte[] decodeContentEncoding(byte[] body, String contentEncoding) throws IOException {
        String encoding = contentEncoding.trim().toLowerCase(Locale.ROOT);
        if (encoding.isEmpty() || "identity".equals(encoding)) return body;
        InputStream decoder = new ByteArrayInputStream(body);
        if ("gzip".equals(encoding) || "x-gzip".equals(encoding)) {
            decoder = new GZIPInputStream(decoder);
        } else if ("deflate".equals(encoding)) {
            decoder = new InflaterInputStream(decoder);
        } else {
            throw new IOException("unsupported content encoding: " + encoding);
        }
        InputStream input = decoder;
        try (input) {
            return input.readAllBytes();
        }
    }

    private static String decodeUtf8Text(byte[] body) {
        String text = new String(body, StandardCharsets.UTF_8);
        int controlCharacters = 0;
        for (int i = 0; i < text.length(); i++) {
            char value = text.charAt(i);
            if (Character.isISOControl(value) && value != '\n' && value != '\r' && value != '\t') {
                controlCharacters++;
            }
        }
        return controlCharacters > Math.max(1, text.length() / 100) ? null : text;
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private static String hexPrefix(byte[] value) {
        return HexFormat.of().formatHex(value, 0, Math.min(value.length, 32));
    }

    @PreDestroy
    public void stopProxy() {
        if (proxyServer != null) {
            proxyServer.stop();
            proxyServer = null;
            log.info("LittleProxy 已停止");
        }
    }
}
