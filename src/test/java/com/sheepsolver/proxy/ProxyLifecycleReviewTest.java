package com.sheepsolver.proxy;

import com.sheepsolver.proxy.application.service.*;
import com.sheepsolver.proxy.domain.enums.*;
import com.sheepsolver.proxy.domain.exception.ProxyOperationException;
import com.sheepsolver.proxy.domain.model.*;
import com.sheepsolver.proxy.infrastructure.properties.ProxyProperties;
import org.junit.jupiter.api.Test;
import org.littleshoot.proxy.HttpProxyServer;
import org.littleshoot.proxy.HttpProxyServerBootstrap;
import org.littleshoot.proxy.impl.DefaultHttpProxyServer;
import org.mockito.MockedStatic;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ProxyLifecycleReviewTest {
    @Test void normalStopAllowsRestart() throws Exception {
        Fixture f = new Fixture();
        try (MockedStatic<DefaultHttpProxyServer> mocked = mockStatic(DefaultHttpProxyServer.class)) {
            mocked.when(DefaultHttpProxyServer::bootstrap).thenReturn(f.bootstrap);
            when(f.bootstrap.start()).thenReturn(f.server);
            assertEquals(ProxyRuntimeState.RUNNING, f.service.start().runtimeState());
            assertEquals(ProxyRuntimeState.STOPPED, f.service.stop().runtimeState());
            assertEquals(ProxyRuntimeState.RUNNING, f.service.start().runtimeState());
            verify(f.server, times(1)).stop();
        }
    }

    @Test void noStopWhenSystemProxyUsesOrMayUseListener() throws Exception {
        Fixture f = new Fixture();
        try (MockedStatic<DefaultHttpProxyServer> mocked = mockStatic(DefaultHttpProxyServer.class)) {
            mocked.when(DefaultHttpProxyServer::bootstrap).thenReturn(f.bootstrap);
            when(f.bootstrap.start()).thenReturn(f.server);
            f.service.start();
            when(f.system.currentUsage(any())).thenReturn(SystemProxyUsage.IN_USE, SystemProxyUsage.UNKNOWN);
            assertEquals(ProxyRuntimeState.RUNNING, assertThrows(ProxyOperationException.class, f.service::stop).getStatus().runtimeState());
            assertEquals(ProxyRuntimeState.RUNNING, assertThrows(ProxyOperationException.class, f.service::stop).getStatus().runtimeState());
            verify(f.server, never()).stop();
        }
    }

    @Test void failedStopWithEarlyFlagIsNotRetried() throws Exception {
        Fixture f = new Fixture();
        boolean[] stopped = {false};
        doAnswer(inv -> { if (stopped[0]) return null; stopped[0] = true; throw new IllegalStateException("cleanup failed"); }).when(f.server).stop();
        try (MockedStatic<DefaultHttpProxyServer> mocked = mockStatic(DefaultHttpProxyServer.class)) {
            mocked.when(DefaultHttpProxyServer::bootstrap).thenReturn(f.bootstrap);
            when(f.bootstrap.start()).thenReturn(f.server);
            f.service.start();
            assertEquals(ProxyRuntimeState.UNKNOWN, assertThrows(ProxyOperationException.class, f.service::stop).getStatus().runtimeState());
            assertEquals(ProxyRuntimeState.UNKNOWN, assertThrows(ProxyOperationException.class, f.service::stop).getStatus().runtimeState());
            assertThrows(ProxyOperationException.class, f.service::start);
            verify(f.server, times(1)).stop();
            // 模拟底层第二次空返回, 不能作为清理成功的证据
            f.server.stop();
            assertEquals(ProxyRuntimeState.UNKNOWN, f.service.status().runtimeState());
        }
    }

    @Test void startThrowsWithoutReferenceAndCannotRetry() throws Exception {
        Fixture f = new Fixture();
        try (MockedStatic<DefaultHttpProxyServer> mocked = mockStatic(DefaultHttpProxyServer.class)) {
            mocked.when(DefaultHttpProxyServer::bootstrap).thenReturn(f.bootstrap);
            when(f.bootstrap.start()).thenThrow(new IllegalStateException("failed"));
            assertEquals(ProxyRuntimeState.UNKNOWN, assertThrows(ProxyOperationException.class, f.service::start).getStatus().runtimeState());
            assertThrows(ProxyOperationException.class, f.service::start);
            verify(f.bootstrap, times(1)).start();
        }
    }

    @Test void preparationFailureCanRetry() throws Exception {
        Fixture f = new Fixture();
        doThrow(new IllegalStateException("bad certificate")).doNothing().when(f.certificates).verifyReady();
        try (MockedStatic<DefaultHttpProxyServer> mocked = mockStatic(DefaultHttpProxyServer.class)) {
            mocked.when(DefaultHttpProxyServer::bootstrap).thenReturn(f.bootstrap);
            when(f.bootstrap.start()).thenReturn(f.server);
            assertEquals(ProxyRuntimeState.STOPPED, assertThrows(ProxyOperationException.class, f.service::start).getStatus().runtimeState());
            assertEquals(ProxyRuntimeState.RUNNING, f.service.start().runtimeState());
            verify(f.bootstrap, times(1)).start();
        }
    }

    private static final class Fixture {
        final ProxyProperties props = new ProxyProperties();
        final CertificateService certificates = mock(CertificateService.class);
        final CertificateCryptoService crypto = mock(CertificateCryptoService.class);
        final SystemProxyService system = mock(SystemProxyService.class);
        final TrafficCaptureService traffic = mock(TrafficCaptureService.class);
        final HttpProxyServerBootstrap bootstrap = mock(HttpProxyServerBootstrap.class, RETURNS_SELF);
        final HttpProxyServer server = mock(HttpProxyServer.class);
        final ProxyService service;
        Fixture() throws Exception {
            props.setSystemProxyEnabled(false);
            X509Certificate certificate = mock(X509Certificate.class);
            when(certificate.getBasicConstraints()).thenReturn(0);
            when(crypto.load()).thenReturn(new CertificateMaterial(mock(PrivateKey.class), certificate));
            when(system.currentUsage(any())).thenReturn(SystemProxyUsage.NOT_IN_USE);
            service = new ProxyService(props, certificates, crypto, system, traffic);
        }
    }
}
