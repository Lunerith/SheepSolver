package com.sheepsolver.proxy.domain.model;

import com.sheepsolver.proxy.domain.enums.ProxyRuntimeState;
import com.sheepsolver.proxy.domain.enums.ProxyState;
import lombok.NonNull;
import java.time.Instant;

/**
 * 代理生命周期状态快照
 *
 * @param state 生命周期状态
 * @param endpoint 监听端点
 * @param runtimeState 应用层运行时状态
 * @param recoveryPending 系统代理恢复是否待处理
 * @param message 状态说明
 * @param changedAt 状态更新时间
 * @author Lunerith
 * @since 1.0.0
 */
public record ProxyStatus(@NonNull ProxyState state, @NonNull ProxyEndpoint endpoint,
                          @NonNull ProxyRuntimeState runtimeState, boolean recoveryPending,
                          String message, @NonNull Instant changedAt) {
    public ProxyStatus { message = message == null ? "" : message; }
    public boolean running() { return state == ProxyState.RUNNING && runtimeState == ProxyRuntimeState.RUNNING; }
    public boolean transitioning() { return state == ProxyState.STARTING || state == ProxyState.STOPPING; }
}
