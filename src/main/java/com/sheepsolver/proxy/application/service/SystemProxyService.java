package com.sheepsolver.proxy.application.service;

import com.sheepsolver.common.domain.exception.BusinessException;
import com.sheepsolver.proxy.domain.enums.SystemProxyUsage;
import com.sheepsolver.proxy.domain.model.ProxyEndpoint;
import com.sheepsolver.proxy.domain.model.WindowsProxySettings;
import com.sheepsolver.proxy.infrastructure.system.SystemProxyUsageDetector;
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
     * 在创建监听前只读检查系统代理状态
     *
     * @param endpoint 本地代理监听端点
     */
    public synchronized void verifySafeToStart(ProxyEndpoint endpoint) {
        if (previous != null) throw new BusinessException("SYSTEM_PROXY_RECOVERY_PENDING", "系统代理恢复记录尚未处理");
        WindowsProxySettings current;
        try { current = proxyStore.read(); }
        catch (RuntimeException | LinkageError exception) {
            throw new BusinessException("SYSTEM_PROXY_PREFLIGHT_FAILED", "读取系统代理失败，无法确认是否可以启动", exception);
        }
        if (SystemProxyUsageDetector.detect(current, endpoint) != SystemProxyUsage.NOT_IN_USE)
            throw new BusinessException("SYSTEM_PROXY_STATUS_UNKNOWN", "当前系统代理可能使用本程序或无法确认，请检查设置");
    }

    /** 保存原设置后启用系统代理 */
    public synchronized void enable(ProxyEndpoint endpoint) {
        if (previous != null) throw new BusinessException("SYSTEM_PROXY_RECOVERY_PENDING", "系统代理恢复记录尚未处理");
        WindowsProxySettings current = proxyStore.read();
        if (SystemProxyUsageDetector.detect(current, endpoint) != SystemProxyUsage.NOT_IN_USE)
            throw new BusinessException("SYSTEM_PROXY_STATUS_UNKNOWN", "当前系统代理可能使用本程序或无法确认，请检查设置");
        WindowsProxySettings target = new WindowsProxySettings(DIRECT | PROXY, endpoint.address() + ":" + endpoint.port(), "", current.autoConfigUrl());
        previous = current;
        applied = target;
        try {
            proxyStore.write(target);
            if (!proxyStore.read().equals(target)) throw new BusinessException("SYSTEM_PROXY_APPLY_FAILED", "Windows 未应用预期系统代理设置");
        } catch (RuntimeException | LinkageError exception) {
            BusinessException failure = exception instanceof BusinessException e ? e : new BusinessException("SYSTEM_PROXY_APPLY_FAILED", "修改 Windows 系统代理失败", exception);
            try {
                if (!restore()) failure.addSuppressed(new BusinessException("SYSTEM_PROXY_CHANGED_EXTERNALLY", "系统代理已变化，请检查设置"));
            } catch (RuntimeException | LinkageError rollback) { failure.addSuppressed(rollback); }
            throw failure;
        }
    }

    /** 仅在当前设置与原值或目标值一致时恢复 */
    public synchronized boolean restore() {
        if (previous == null) return true;
        WindowsProxySettings current = proxyStore.read();
        if (!current.equals(previous) && !current.equals(applied)) return false;
        proxyStore.write(previous);
        if (!proxyStore.read().equals(previous)) throw new BusinessException("SYSTEM_PROXY_RESTORE_FAILED", "Windows 系统代理恢复后与原设置不一致");
        previous = null;
        applied = null;
        return true;
    }

    /** 读取当前设置供用户确认 */
    public synchronized WindowsProxySettings readCurrentSettings() { return proxyStore.read(); }

    /** 判断当前设置是否使用本地代理 */
    public synchronized SystemProxyUsage currentUsage(ProxyEndpoint endpoint) { return SystemProxyUsageDetector.detect(proxyStore.read(), endpoint); }

    /** 用户确认后, 仅在快照未变化且确定不使用本程序时放弃原设置 */
    public synchronized void keepCurrentSettings(WindowsProxySettings confirmed, ProxyEndpoint endpoint) {
        if (confirmed == null || endpoint == null) throw new IllegalArgumentException("确认设置和代理端点不能为空");
        if (previous == null) return;
        WindowsProxySettings actual = proxyStore.read();
        if (!actual.equals(confirmed)) throw new BusinessException("SYSTEM_PROXY_CHANGED_AGAIN", "系统代理已变化，请重新检查");
        if (SystemProxyUsageDetector.detect(actual, endpoint) != SystemProxyUsage.NOT_IN_USE)
            throw new BusinessException("SYSTEM_PROXY_STILL_REQUIRED", "无法确认系统代理不再使用本程序，不能放弃恢复记录");
        previous = null;
        applied = null;
    }

    /** 判断是否存在待恢复记录 */
    public synchronized boolean hasPendingRecovery() { return previous != null; }
}
