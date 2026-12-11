package com.sheepsolver.proxy.application.service;

import com.sheepsolver.common.domain.exception.BusinessException;
import com.sheepsolver.proxy.domain.enums.ProxyRuntimeState;
import com.sheepsolver.proxy.domain.enums.ProxyState;
import com.sheepsolver.proxy.domain.enums.SystemProxyUsage;
import com.sheepsolver.proxy.domain.exception.ProxyOperationException;
import com.sheepsolver.proxy.domain.model.CertificateMaterial;
import com.sheepsolver.proxy.domain.model.ProxyEndpoint;
import com.sheepsolver.proxy.domain.model.ProxyStatus;
import com.sheepsolver.proxy.domain.model.WindowsProxySettings;
import com.sheepsolver.proxy.infrastructure.filter.LittleProxyTrafficFilterSource;
import com.sheepsolver.proxy.infrastructure.mitm.LittleProxyCertificateAdapter;
import com.sheepsolver.proxy.infrastructure.properties.ProxyProperties;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.littleshoot.proxy.HttpProxyServer;
import org.littleshoot.proxy.HttpProxyServerBootstrap;
import org.littleshoot.proxy.impl.DefaultHttpProxyServer;
import org.springframework.stereotype.Service;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 本地代理生命周期服务
 *
 * @author Lunerith
 * @since 1.0.0
 */
@Slf4j
@Service
public class ProxyService {
    private volatile ProxyStatus status;
    private ProxyRuntimeState runtimeState = ProxyRuntimeState.STOPPED;
    private HttpProxyServer proxyServer;
    private boolean stopFailed;
    private final ProxyEndpoint endpoint;
    private final ProxyProperties properties;
    private final CertificateService certificateService;
    private final CertificateCryptoService certificateCryptoService;
    private final SystemProxyService systemProxyService;
    private final TrafficCaptureService trafficCaptureService;
    private final ReentrantLock lifecycleLock = new ReentrantLock();

    /** 初始化代理服务和初始状态 */
    public ProxyService(ProxyProperties properties, CertificateService certificateService,
                        CertificateCryptoService certificateCryptoService, SystemProxyService systemProxyService,
                        TrafficCaptureService trafficCaptureService) {
        this.properties = properties;
        this.certificateService = certificateService;
        this.certificateCryptoService = certificateCryptoService;
        this.systemProxyService = systemProxyService;
        this.trafficCaptureService = trafficCaptureService;
        endpoint = new ProxyEndpoint(properties.getListenAddress(), properties.getListenPort());
        status = new ProxyStatus(ProxyState.STOPPED, endpoint, runtimeState, false, "代理未启动", Instant.now());
    }

    /** 启动代理并按配置接管系统代理 */
    public ProxyStatus start() {
        lifecycleLock.lock();
        try {
            if (status.state() == ProxyState.RUNNING && runtimeState == ProxyRuntimeState.RUNNING) return status;
            if (status.transitioning()) throw precondition("PROXY_STATE_TRANSITIONING", "代理正在变更状态，请稍后重试");
            if (runtimeState != ProxyRuntimeState.STOPPED || proxyServer != null || stopFailed)
                throw precondition("PROXY_RUNTIME_NOT_STOPPED", "代理尚未确认停止，当前进程不能重新启动");
            if (systemProxyService.hasPendingRecovery()) throw precondition("SYSTEM_PROXY_RECOVERY_PENDING", "系统代理恢复记录尚未处理");
            updateStatus(ProxyState.STARTING, "代理启动中");
            try {
                systemProxyService.verifySafeToStart(endpoint);
                certificateService.verifyReady();
                CertificateMaterial material = certificateCryptoService.load();
                InetSocketAddress address = new InetSocketAddress(endpoint.address(), endpoint.port());
                LittleProxyCertificateAdapter adapter = new LittleProxyCertificateAdapter(material);
                LittleProxyTrafficFilterSource filters = new LittleProxyTrafficFilterSource(properties.getMaxCaptureBodyBytes(), trafficCaptureService);
                HttpProxyServerBootstrap bootstrap = Objects.requireNonNull(DefaultHttpProxyServer.bootstrap()
                        .withAddress(address).withManInTheMiddle(adapter).withFiltersSource(filters));
                runtimeState = ProxyRuntimeState.UNKNOWN;
                HttpProxyServer started = bootstrap.start();
                if (started == null) throw new BusinessException("PROXY_START_RESULT_INVALID", "代理启动未返回运行时引用");
                proxyServer = started;
                runtimeState = ProxyRuntimeState.RUNNING;
                if (properties.isSystemProxyEnabled()) systemProxyService.enable(endpoint);
                return updateStatus(ProxyState.RUNNING, "代理运行中");
            } catch (RuntimeException | LinkageError startFailure) {
                CleanupResult result = cleanupRuntime();
                if (result.failure() != null && result.failure() != startFailure) startFailure.addSuppressed(result.failure());
                String reason = startFailure instanceof BusinessException businessException
                        ? businessException.getMessage() : "请检查配置或日志";
                String message = "代理启动失败：" + reason + "；" + cleanupMessage(result);
                ProxyStatus failed = updateStatus(ProxyState.FAILED, message);
                throw new ProxyOperationException("PROXY_START_FAILED", message, startFailure, failed);
            }
        } finally { lifecycleLock.unlock(); }
    }

    /** 恢复系统代理并在确认安全时停止监听 */
    public ProxyStatus stop() {
        lifecycleLock.lock();
        try {
            if (status.transitioning()) throw precondition("PROXY_STATE_TRANSITIONING", "代理正在变更状态，请稍后重试");
            if (runtimeState == ProxyRuntimeState.STOPPED && proxyServer == null && !systemProxyService.hasPendingRecovery())
                return updateStatus(ProxyState.STOPPED, "代理未启动");
            updateStatus(ProxyState.STOPPING, "代理停止中");
            CleanupResult result = cleanupRuntime();
            String message = cleanupMessage(result);
            if (result.runtimeState() != ProxyRuntimeState.STOPPED || result.recoveryPending() || result.failure() != null) {
                ProxyStatus failed = updateStatus(ProxyState.FAILED, message);
                throw new ProxyOperationException("PROXY_STOP_INCOMPLETE", message, result.failure(), failed);
            }
            return updateStatus(ProxyState.STOPPED, "代理未启动");
        } finally { lifecycleLock.unlock(); }
    }

    /** 返回最近一次状态快照 */
    public ProxyStatus status() { return status; }

    /** 返回用户确认前的系统代理快照 */
    public WindowsProxySettings currentSystemProxySettings() { return systemProxyService.readCurrentSettings(); }

    /** 用户确认后尝试放弃旧设置并刷新状态快照 */
    public ProxyStatus keepCurrentSystemProxySettings(WindowsProxySettings confirmed) {
        lifecycleLock.lock();
        try {
            systemProxyService.keepCurrentSettings(confirmed, endpoint);
            return updateStatus(status.state(), "已保留当前系统代理设置");
        } finally { lifecycleLock.unlock(); }
    }

    /** 应用退出时尽力恢复, 交互确认应在窗口关闭前处理 */
    @PreDestroy
    public void close() {
        try { stop(); }
        catch (ProxyOperationException exception) { log.warn("应用关闭时代理清理未完成：{}", exception.getMessage(), exception); }
    }

    private record CleanupResult(ProxyRuntimeState runtimeState, boolean recoveryPending, Throwable failure) {}

    /** 恢复系统代理并在确认不再使用时停止运行时 */
    private CleanupResult cleanupRuntime() {
        Throwable failure = null;
        if (systemProxyService.hasPendingRecovery()) {
            try {
                if (!systemProxyService.restore()) failure = appendFailure(failure, new BusinessException("SYSTEM_PROXY_CHANGED_EXTERNALLY", "系统代理已变化，未覆盖当前设置"));
            } catch (RuntimeException | LinkageError exception) { failure = appendFailure(failure, exception); }
        }
        if (runtimeState == ProxyRuntimeState.UNKNOWN) {
            failure = appendFailure(failure, new BusinessException("PROXY_RUNTIME_STATE_UNKNOWN", "代理运行时状态未知，当前进程不能重启"));
        } else if (runtimeState == ProxyRuntimeState.RUNNING) {
            try {
                SystemProxyUsage usage = systemProxyService.currentUsage(endpoint);
                if (usage == SystemProxyUsage.NOT_IN_USE) stopRuntime();
                else failure = appendFailure(failure, new BusinessException("PROXY_RUNTIME_REQUIRED", "系统代理仍可能使用本程序，已保留监听"));
            } catch (RuntimeException | LinkageError exception) { failure = appendFailure(failure, exception); }
        }
        return new CleanupResult(runtimeState, systemProxyService.hasPendingRecovery(), failure);
    }

    /** 仅首次 stop 返回成功时采用应用层停止语义 */
    private void stopRuntime() {
        if (runtimeState == ProxyRuntimeState.STOPPED) return;
        if (runtimeState == ProxyRuntimeState.UNKNOWN || stopFailed || proxyServer == null) {
            runtimeState = ProxyRuntimeState.UNKNOWN;
            throw new BusinessException("PROXY_RUNTIME_STATE_UNKNOWN", "代理状态未知，不能再次判断底层停止结果");
        }
        try {
            proxyServer.stop();
            proxyServer = null;
            runtimeState = ProxyRuntimeState.STOPPED;
        } catch (RuntimeException | LinkageError exception) {
            stopFailed = true;
            runtimeState = ProxyRuntimeState.UNKNOWN;
            throw exception;
        }
    }

    private Throwable appendFailure(Throwable current, Throwable next) {
        if (current == null) return next;
        if (current != next) current.addSuppressed(next);
        return current;
    }

    private String cleanupMessage(CleanupResult result) {
        if (result.runtimeState() == ProxyRuntimeState.UNKNOWN)
            return result.recoveryPending() ? "代理状态未知，系统代理恢复记录待处理，请检查系统代理后退出" : "代理状态未知，当前进程不能重新启动，请检查系统代理";
        if (result.runtimeState() == ProxyRuntimeState.RUNNING)
            return result.recoveryPending() ? "本地代理仍在运行，系统代理恢复记录待处理" : "本地代理仍在运行，请检查系统代理后重试";
        if (result.recoveryPending()) return "本地代理已停止，系统代理恢复记录待处理";
        return result.failure() == null ? "代理未启动" : "本地代理已停止，但清理中发生错误，请检查系统代理";
    }

    private ProxyOperationException precondition(String code, String message) {
        return new ProxyOperationException(code, message, null, updateStatus(status.state(), message));
    }

    private ProxyStatus updateStatus(ProxyState state, String message) {
        status = new ProxyStatus(state, endpoint, runtimeState, systemProxyService.hasPendingRecovery(), message, Instant.now());
        return status;
    }
}
