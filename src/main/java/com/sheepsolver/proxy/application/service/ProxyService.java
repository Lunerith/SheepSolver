package com.sheepsolver.proxy.application.service;

import com.sheepsolver.common.domain.exception.BusinessException;
import com.sheepsolver.proxy.domain.enums.ProxyState;
import com.sheepsolver.proxy.domain.model.CertificateMaterial;
import com.sheepsolver.proxy.domain.model.ProxyEndpoint;
import com.sheepsolver.proxy.domain.model.ProxyStatus;
import com.sheepsolver.proxy.infrastructure.mitm.LittleProxyCertificateAdapter;
import com.sheepsolver.proxy.infrastructure.filter.LittleProxyTrafficFilterSource;
import com.sheepsolver.proxy.infrastructure.properties.ProxyProperties;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.littleshoot.proxy.HttpProxyServer;
import org.littleshoot.proxy.impl.DefaultHttpProxyServer;
import org.springframework.stereotype.Service;

import java.net.InetSocketAddress;
import java.time.Instant;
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
    private final ProxyEndpoint endpoint;
    private volatile HttpProxyServer proxyServer;
    private final ProxyProperties properties;
    private final CertificateService certificateService;
    private final CertificateCryptoService certificateCryptoService;
    private final SystemProxyService systemProxyService;
    private final TrafficCaptureService trafficCaptureService;
    private final ReentrantLock lifecycleLock = new ReentrantLock();

    /**
     * 初始化本地代理生命周期服务
     *
     * @param properties              代理运行配置
     * @param certificateService      证书业务服务
     * @param certificateCryptoService 证书加密服务
     * @param systemProxyService      Windows 系统代理服务
     * @param trafficCaptureService   游戏流量采集服务
     */
    public ProxyService(ProxyProperties properties, CertificateService certificateService, CertificateCryptoService certificateCryptoService, SystemProxyService systemProxyService, TrafficCaptureService trafficCaptureService) {
        this.properties = properties;
        this.certificateService = certificateService;
        this.certificateCryptoService = certificateCryptoService;
        this.systemProxyService = systemProxyService;
        this.trafficCaptureService = trafficCaptureService;
        this.endpoint = new ProxyEndpoint(properties.getListenAddress(), properties.getListenPort());
        this.status = new ProxyStatus(ProxyState.STOPPED, endpoint, "代理未启动", Instant.now());
    }

    /**
     * 启动本地代理
     *
     * @return 启动后的代理状态
     */
    public ProxyStatus start() {
        lifecycleLock.lock();
        try {
            if (status.state() == ProxyState.RUNNING) return status;
            if (status.transitioning()) throw new BusinessException("PROXY_STATE_TRANSITIONING", "代理正在变更状态，请稍后重试");

            updateStatus(ProxyState.STARTING, "代理启动中");

            try {
                certificateService.verifyReady();
                CertificateMaterial certificateMaterial = certificateCryptoService.load();

                proxyServer = DefaultHttpProxyServer.bootstrap()
                        .withAddress(new InetSocketAddress(endpoint.address(), endpoint.port()))
                        .withManInTheMiddle(new LittleProxyCertificateAdapter(certificateMaterial))
                        .withFiltersSource(new LittleProxyTrafficFilterSource(properties.getMaxCaptureBodyBytes(), trafficCaptureService))
                        .start();

                if (properties.isSystemProxyEnabled()) systemProxyService.enable(endpoint);

                log.info("LittleProxy 已启动，监听地址：{}:{}", endpoint.address(), endpoint.port());
                return updateStatus(ProxyState.RUNNING, "代理运行中");
            } catch (BusinessException exception) {
                stopRuntimeQuietly();
                updateStatus(ProxyState.FAILED, exception.getMessage());
                throw exception;
            } catch (Exception exception) {
                stopRuntimeQuietly();
                updateStatus(ProxyState.FAILED, "代理启动失败");
                throw new BusinessException("PROXY_START_FAILED", "启动本地代理失败", exception);
            }
        } finally { lifecycleLock.unlock(); }
    }

    /**
     * 停止本地代理
     *
     * @return 停止后的代理状态
     */
    public ProxyStatus stop() {
        lifecycleLock.lock();
        try {
            if (status.state() == ProxyState.STOPPED) return status;
            if (status.transitioning()) throw new BusinessException("PROXY_STATE_TRANSITIONING", "代理正在变更状态，请稍后重试");

            updateStatus(ProxyState.STOPPING, "代理停止中");
            try {
                boolean restored = !properties.isSystemProxyEnabled() || systemProxyService.restore();
                stopRuntime();
                log.info("LittleProxy 已停止");
                String message = restored
                        ? "代理未启动"
                        : "代理已停止, 系统代理已被其他程序修改, 请手动检查";
                return updateStatus(ProxyState.STOPPED, message);
            } catch (Exception exception) {
                updateStatus(ProxyState.FAILED, "代理停止失败");
                throw new BusinessException("PROXY_STOP_FAILED", "停止本地代理失败", exception);
            }
        } finally { lifecycleLock.unlock(); }
    }

    /**
     * 读取当前代理状态
     *
     * @return 当前代理状态
     */
    public ProxyStatus status() { return status; }

    /**
     * 关闭应用时停止本地代理
     */
    @PreDestroy
    public void close() {
        lifecycleLock.lock();
        try {
            if (proxyServer == null && status.state() == ProxyState.STOPPED) return;
            try { stop(); }
            catch (Exception exception) { log.warn("应用关闭时停止代理失败：{}", exception.getMessage()); }
        }
        finally { lifecycleLock.unlock(); }
    }

    /**
     * 更新代理状态并记录状态变更时间
     *
     * @param state   新的代理状态
     * @param message 状态说明
     * @return 更新后的代理状态
     */
    private ProxyStatus updateStatus(ProxyState state, String message) {
        status = new ProxyStatus(state, endpoint, message, Instant.now());
        return status;
    }

    /** 停止 LittleProxy 运行时 */
    private void stopRuntime() {
        if (proxyServer != null) {
            proxyServer.stop();
            proxyServer = null;
        }
    }

    /** 尝试回收 LittleProxy 运行时并保留原始异常处理流程 */
    private void stopRuntimeQuietly() {
        try { stopRuntime(); }
        catch (Exception exception) { log.warn("回收 LittleProxy 运行时失败：{}", exception.getMessage()); }
    }
}
