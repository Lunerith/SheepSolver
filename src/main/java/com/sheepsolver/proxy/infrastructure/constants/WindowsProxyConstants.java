package com.sheepsolver.proxy.infrastructure.constants;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Windows WinINet 代理相关常量
 *
 * @author Lunerith
 * @since 1.0.0
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class WindowsProxyConstants {

    // 直接连接标志
    public static final int DIRECT = 1;

    // 手动代理标志
    public static final int PROXY = 2;

    // WinINet 每连接选项
    public static final int PER_CONNECTION = 75;

    // 代理标志选项
    public static final int FLAGS = 1;

    // 代理服务器选项
    public static final int SERVER = 2;

    // 代理绕过列表选项
    public static final int BYPASS = 3;

    // 自动配置脚本选项
    public static final int AUTO_CONFIG = 4;

    // 带用户界面状态的代理标志选项
    public static final int FLAGS_UI = 10;

    // 通知系统代理设置已变更
    public static final int SETTINGS_CHANGED = 39;

    // 刷新系统代理设置
    public static final int REFRESH = 37;
}