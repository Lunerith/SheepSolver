package com.sheepsolver.proxy.domain.model;

import java.util.Objects;

/**
 * Windows 当前用户的 WinINet 系统代理设置
 *
 * @param flags         代理功能标志
 * @param server        手动代理服务器地址
 * @param bypass        代理绕过列表
 * @param autoConfigUrl 自动代理配置脚本地址
 *
 * @author Lunerith
 * @since 1.0.0
 */
public record WindowsProxySettings(int flags, String server, String bypass, String autoConfigUrl) {

    /** 规范化系统代理文本配置 */
    public WindowsProxySettings {
        server = Objects.requireNonNullElse(server, "").strip();
        bypass = Objects.requireNonNullElse(bypass, "").strip();
        autoConfigUrl = Objects.requireNonNullElse(autoConfigUrl, "").strip();
    }
}