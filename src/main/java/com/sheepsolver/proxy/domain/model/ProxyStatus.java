package com.sheepsolver.proxy.domain.model;

import com.sheepsolver.proxy.domain.enums.ProxyState;
import lombok.NonNull;

import java.time.Instant;

/**
 * 本地代理运行状态
 *
 * @param state     代理生命周期状态
 * @param endpoint  代理监听端点
 * @param message   状态说明
 * @param changedAt 状态变更时间
 *
 * @author Lunerith
 * @since 1.0.0
 */
public record ProxyStatus(@NonNull ProxyState state, @NonNull ProxyEndpoint endpoint, String message, @NonNull Instant changedAt) {

    /**
     * 规范化代理状态说明
     */
    public ProxyStatus { message = message == null ? "" : message; }

    /**
     * 判断代理是否正在运行
     *
     * @return 代理是否处于运行状态
     */
    public boolean running() { return state == ProxyState.RUNNING; }

    /**
     * 判断代理是否处于变更过程中
     *
     * @return 代理是否正在启动或停止
     */
    public boolean transitioning() { return state == ProxyState.STARTING || state == ProxyState.STOPPING; }
}
