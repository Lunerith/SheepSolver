package com.sheepsolver.proxy;

import com.sheepsolver.proxy.application.service.CertificateCryptoService;
import com.sheepsolver.proxy.application.service.CertificateService;
import com.sheepsolver.proxy.application.service.ProxyService;
import com.sheepsolver.proxy.application.service.SystemProxyService;
import com.sheepsolver.proxy.application.service.TrafficCaptureService;
import com.sheepsolver.proxy.domain.enums.ProxyRuntimeState;
import com.sheepsolver.proxy.domain.exception.ProxyOperationException;
import com.sheepsolver.proxy.domain.model.CertificateMaterial;
import com.sheepsolver.proxy.domain.model.WindowsProxySettings;
import com.sheepsolver.proxy.infrastructure.properties.ProxyProperties;
import com.sheepsolver.proxy.infrastructure.system.WindowsWinInetStore;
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

class SystemProxyPreflightTest {
    private static WindowsProxySettings settings(int flags) {
        return new WindowsProxySettings(flags, "", "", "");
    }

    @Test void automaticDetectionIsRejectedBeforeBootstrapEvenWithoutTakeover() {
        assertRejectedBeforeBootstrap(settings(1 | 8), "127.0.0.1", false);
    }

    @Test void pacIsRejectedBeforeBootstrap() {
        assertRejectedBeforeBootstrap(new WindowsProxySettings(1 | 4, "", "", "http://example.test/proxy.pac"), "127.0.0.1", true);
    }

    @Test void nonDefaultListenAddressIsRejectedBeforeBootstrap() {
        assertRejectedBeforeBootstrap(settings(1), "0.0.0.0", true);
    }

    @Test void readFailureIsReportedBeforeBootstrap() {
        WindowsWinInetStore store = mock(WindowsWinInetStore.class);
        IllegalStateException readFailure = new IllegalStateException("read failed");
        when(store.read()).thenThrow(readFailure);
        ProxyService service = new ProxyService(new ProxyProperties(), mock(CertificateService.class),
                mock(CertificateCryptoService.class), new SystemProxyService(store), mock(TrafficCaptureService.class));
        try (MockedStatic<DefaultHttpProxyServer> staticProxy = mockStatic(DefaultHttpProxyServer.class)) {
            ProxyOperationException failure = assertThrows(ProxyOperationException.class, service::start);
            assertEquals(ProxyRuntimeState.STOPPED, failure.getStatus().runtimeState());
            assertTrue(failure.getMessage().contains("读取系统代理失败"));
            assertSame(readFailure, failure.getCause().getCause());
            staticProxy.verifyNoInteractions();
            verify(store, never()).write(any());
        }
    }

    private void assertRejectedBeforeBootstrap(WindowsProxySettings current, String address, boolean enabled) {
        WindowsWinInetStore store = mock(WindowsWinInetStore.class);
        when(store.read()).thenReturn(current);
        ProxyProperties properties = new ProxyProperties();
        properties.setListenAddress(address);
        properties.setSystemProxyEnabled(enabled);
        CertificateService certificates = mock(CertificateService.class);
        ProxyService service = new ProxyService(properties, certificates, mock(CertificateCryptoService.class),
                new SystemProxyService(store), mock(TrafficCaptureService.class));
        try (MockedStatic<DefaultHttpProxyServer> staticProxy = mockStatic(DefaultHttpProxyServer.class)) {
            ProxyOperationException failure = assertThrows(ProxyOperationException.class, service::start);
            assertEquals(ProxyRuntimeState.STOPPED, failure.getStatus().runtimeState());
            assertTrue(failure.getMessage().contains("当前系统代理可能使用本程序或无法确认"));
            assertTrue(failure.getStatus().message().contains("当前系统代理可能使用本程序或无法确认"));
            staticProxy.verifyNoInteractions();
            verify(store).read();
            verify(store, never()).write(any());
            verifyNoInteractions(certificates);
        }
    }

    @Test void changedSettingsAreRecheckedAndUnknownKeepsStartedListener() throws Exception {
        WindowsWinInetStore store = mock(WindowsWinInetStore.class);
        WindowsProxySettings auto = settings(1 | 8);
        when(store.read()).thenReturn(settings(1), auto, auto);
        ProxyProperties properties = new ProxyProperties();
        properties.setSystemProxyEnabled(true);
        CertificateCryptoService crypto = mock(CertificateCryptoService.class);
        X509Certificate certificate = mock(X509Certificate.class);
        when(certificate.getBasicConstraints()).thenReturn(0);
        when(crypto.load()).thenReturn(new CertificateMaterial(mock(PrivateKey.class), certificate));
        ProxyService service = new ProxyService(properties, mock(CertificateService.class), crypto,
                new SystemProxyService(store), mock(TrafficCaptureService.class));
        HttpProxyServerBootstrap bootstrap = mock(HttpProxyServerBootstrap.class, RETURNS_SELF);
        HttpProxyServer server = mock(HttpProxyServer.class);
        when(bootstrap.start()).thenReturn(server);
        try (MockedStatic<DefaultHttpProxyServer> staticProxy = mockStatic(DefaultHttpProxyServer.class)) {
            staticProxy.when(DefaultHttpProxyServer::bootstrap).thenReturn(bootstrap);
            ProxyOperationException failure = assertThrows(ProxyOperationException.class, service::start);
            assertEquals(ProxyRuntimeState.RUNNING, failure.getStatus().runtimeState());
            assertFalse(failure.getStatus().recoveryPending());
            verify(store, times(3)).read();
            verify(store, never()).write(any());
            verify(server, never()).stop();
        }
    }
}
