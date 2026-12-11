package com.sheepsolver.proxy.infrastructure.utils;

import java.util.Locale;
import lombok.experimental.UtilityClass;

/**
 * 证书目标主机工具
 *
 * @author Lunerith
 * @since 1.0.0
 */

@UtilityClass
public class CertificateHostUtils {

    /**
     * 规范化目标主机名
     *
     * @param host 原始主机名
     * @return 规范化后的主机名
     */
    public String normalizeHost(String host) {
        String normalizedHost = host == null ? "" : host.trim().toLowerCase(Locale.ROOT);
        if (normalizedHost.startsWith("[") && normalizedHost.endsWith("]")) normalizedHost = normalizedHost.substring(1, normalizedHost.length() - 1);
        return normalizedHost;
    }

    /**
     * 判断主机名是否为 IP 地址
     *
     * @param host 主机名
     * @return 是否为 IP 地址
     */
    public boolean isIpAddress(String host) {
        return host.contains(":") || host.matches("\\d{1,3}(?:\\.\\d{1,3}){3}");
    }
}
