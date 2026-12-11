package com.sheepsolver.proxy.infrastructure.system;

import com.sheepsolver.proxy.domain.enums.SystemProxyUsage;
import com.sheepsolver.proxy.domain.model.ProxyEndpoint;
import com.sheepsolver.proxy.domain.model.WindowsProxySettings;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 保守判断 WinINet 设置是否依赖本地代理
 *
 * @author Lunerith
 * @since 1.0.0
 */
public final class SystemProxyUsageDetector {
    private static final int DIRECT = 1, PROXY = 2, AUTO_URL = 4, AUTO_DETECT = 8;
    private static final Set<String> PROTOCOLS = Set.of("http", "https", "ftp", "socks");
    private SystemProxyUsageDetector() {}

    /** 仅识别默认回环监听, 不解析 DNS 和 PAC */
    public static SystemProxyUsage detect(WindowsProxySettings settings, ProxyEndpoint endpoint) {
        if (settings == null || endpoint == null || !"127.0.0.1".equals(endpoint.address())) return SystemProxyUsage.UNKNOWN;
        int flags = settings.flags();
        if (flags == 0 || (flags & ~(DIRECT | PROXY | AUTO_URL | AUTO_DETECT)) != 0) return SystemProxyUsage.UNKNOWN;
        boolean automatic = (flags & (AUTO_URL | AUTO_DETECT)) != 0;
        if ((flags & PROXY) == 0) return !automatic && (flags & DIRECT) != 0 ? SystemProxyUsage.NOT_IN_USE : SystemProxyUsage.UNKNOWN;
        String server = settings.server();
        if (server == null || server.isBlank()) return SystemProxyUsage.UNKNOWN;
        String[] entries = server.split(";", -1);
        Set<String> protocols = new HashSet<>();
        boolean unknown = false, general = false, protocolEntry = false;
        for (String raw : entries) {
            String part = raw.strip();
            int eq = part.indexOf('=');
            String address;
            if (eq >= 0) {
                protocolEntry = true;
                String proto = part.substring(0, eq).strip().toLowerCase(Locale.ROOT);
                if (eq != part.lastIndexOf('=') || !PROTOCOLS.contains(proto) || !protocols.add(proto)) { unknown = true; continue; }
                address = part.substring(eq + 1).strip();
            } else { general = true; address = part; }
            SystemProxyUsage result = addressUsage(address, endpoint.port());
            if (result == SystemProxyUsage.IN_USE) return result;
            if (result == SystemProxyUsage.UNKNOWN) unknown = true;
        }
        if (general && (protocolEntry || entries.length != 1)) unknown = true;
        return unknown || automatic ? SystemProxyUsage.UNKNOWN : SystemProxyUsage.NOT_IN_USE;
    }

    private static SystemProxyUsage addressUsage(String text, int port) {
        int colon = text.indexOf(':');
        if (colon <= 0 || colon != text.lastIndexOf(':') || colon == text.length() - 1) return SystemProxyUsage.UNKNOWN;
        String host = text.substring(0, colon).strip();
        String value = text.substring(colon + 1).strip();
        if (!value.matches("[0-9]{1,5}")) return SystemProxyUsage.UNKNOWN;
        int otherPort = Integer.parseInt(value);
        if (otherPort < 1 || otherPort > 65535) return SystemProxyUsage.UNKNOWN;
        // 其他主机可能是本机别名或经过转发, 暂不推断
        if (!"localhost".equalsIgnoreCase(host) && !"127.0.0.1".equals(host)) return SystemProxyUsage.UNKNOWN;
        return otherPort == port ? SystemProxyUsage.IN_USE : SystemProxyUsage.NOT_IN_USE;
    }
}
