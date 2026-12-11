package com.sheepsolver.proxy.infrastructure.utils;

import java.net.URI;
import java.util.Locale;
import java.util.Objects;

import lombok.experimental.UtilityClass;

/**
 * 游戏流量输入处理工具
 *
 * @author Lunerith
 * @since 1.0.0
 */
@UtilityClass
public class GameTrafficUtils {

    /**
     * 规范化 HTTP 主机名
     *
     * @param host 原始主机名
     * @return 不包含端口的规范化主机名
     */
    public String normalizeHost(String host) {
        String normalized = Objects.requireNonNullElse(host, "").strip().toLowerCase(Locale.ROOT);

        if (normalized.startsWith("[")) {
            int closingBracket = normalized.indexOf(']');
            if (closingBracket >= 0) return normalized.substring(1, closingBracket);
        }

        int colon = normalized.lastIndexOf(':');
        if (colon > 0 && normalized.indexOf(':') == colon) return normalized.substring(0, colon);

        return normalized;
    }

    /**
     * 从请求 URI 中提取路径
     *
     * @param uri 原始请求 URI
     * @return 请求路径
     */
    public String extractPath(String uri) {
        if (uri == null || uri.isBlank()) return "";
        String value = uri.strip();

        try {
            String path = URI.create(value).getRawPath();
            return path == null ? "" : path;
        } catch (IllegalArgumentException exception) {
            int queryIndex = value.indexOf('?');
            return queryIndex >= 0 ? value.substring(0, queryIndex) : value;
        }
    }
}
