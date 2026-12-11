package com.sheepsolver.proxy.domain.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 本地代理生命周期状态
 *
 * @author Lunerith
 * @since 1.0.0
 */

@Getter
@RequiredArgsConstructor
public enum ProxyState {

    STOPPED("代理未启动"),   // 代理未启动
    STARTING("代理启动中"),  // 代理启动中
    RUNNING("代理运行中"),   // 代理运行中
    STOPPING("代理停止中"),  // 代理停止中
    FAILED("代理失败");      // 代理启动或运行失败

    private final String description;   // 状态说明
}
