package com.sheepsolver.proxy.application.service;

import com.sheepsolver.common.domain.exception.BusinessException;
import com.sheepsolver.proxy.domain.model.ProxyEndpoint;
import com.sheepsolver.proxy.domain.model.WindowsProxySettings;
import com.sheepsolver.proxy.infrastructure.system.WindowsWinInetStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import static com.sheepsolver.proxy.infrastructure.constants.WindowsProxyConstants.DIRECT;
import static com.sheepsolver.proxy.infrastructure.constants.WindowsProxyConstants.PROXY;

/**
 * Windows 系统代理业务服务
 *
 * @author Lunerith
 * @since 1.0.0
 */
@Service
@RequiredArgsConstructor
public class SystemProxyService {

    private WindowsProxySettings previous;
    private WindowsProxySettings applied;
    private final WindowsWinInetStore proxyStore;

    /**
     * 将当前用户系统代理切换到本地代理
     *
     * @param endpoint 本地代理监听端点
     */
    public synchronized void enable(ProxyEndpoint endpoint) {
        if (previous != null) return;

        WindowsProxySettings current = proxyStore.read();
        String endpointAddress = endpoint.address() + ":" + endpoint.port();
        if ((current.flags() & PROXY) != 0 && endpointAddress.equalsIgnoreCase(current.server())) {
            int flags = current.flags() & ~PROXY;
            current = new WindowsProxySettings(flags == 0 ? DIRECT : flags, current.server(), current.bypass(), current.autoConfigUrl());
        }

        WindowsProxySettings target = new WindowsProxySettings(DIRECT | PROXY, endpointAddress, "", current.autoConfigUrl());
        previous = current;
        try {
            proxyStore.write(target);
            WindowsProxySettings actual = proxyStore.read();
            if (!actual.equals(target)) throw new BusinessException("SYSTEM_PROXY_APPLY_FAILED", "Windows 未应用预期系统代理设置");
            applied = actual;
        } catch (RuntimeException | LinkageError exception) {
            BusinessException failure = exception instanceof BusinessException businessException
                    ? businessException
                    : new BusinessException("SYSTEM_PROXY_APPLY_FAILED", "修改 Windows 系统代理失败", exception);
            try { proxyStore.write(current); }
            catch (RuntimeException | LinkageError rollbackException) { failure.addSuppressed(rollbackException); }
            finally { previous = null; applied = null; }
            throw failure;
        }
    }

    /**
     * 恢复接管系统代理前的设置
     *
     * @return 是否成功恢复, false 表示检测到外部修改
     */
    public synchronized boolean restore() {
        if (previous == null) return true;
        WindowsProxySettings current = proxyStore.read();
        if (applied != null && !current.equals(applied)) {
            previous = null;
            applied = null;
            return false;
        }

        proxyStore.write(previous);
        WindowsProxySettings actual = proxyStore.read();
        if (!actual.equals(previous)) throw new BusinessException("SYSTEM_PROXY_RESTORE_FAILED", "Windows 系统代理恢复后与原设置不一致");

        previous = null;
        applied = null;
        return true;
    }
}
