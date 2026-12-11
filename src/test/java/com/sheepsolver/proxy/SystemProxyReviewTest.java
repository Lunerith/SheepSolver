package com.sheepsolver.proxy;

import com.sheepsolver.common.domain.exception.BusinessException;
import com.sheepsolver.proxy.application.service.SystemProxyService;
import com.sheepsolver.proxy.domain.enums.SystemProxyUsage;
import com.sheepsolver.proxy.domain.model.ProxyEndpoint;
import com.sheepsolver.proxy.domain.model.WindowsProxySettings;
import com.sheepsolver.proxy.infrastructure.system.SystemProxyUsageDetector;
import com.sheepsolver.proxy.infrastructure.system.WindowsWinInetStore;
import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SystemProxyReviewTest {
    private static final ProxyEndpoint ENDPOINT = new ProxyEndpoint("127.0.0.1", 8899);
    private static final WindowsProxySettings DIRECT = new WindowsProxySettings(1, "", "", "");
    private static final WindowsProxySettings OTHER = new WindowsProxySettings(3, "localhost:8888", "", "");
    private static final WindowsProxySettings LOCAL = new WindowsProxySettings(3, "localhost:8899", "", "");

    @Test void externalChangeRequiresMatchingSafeConfirmation() {
        WindowsWinInetStore store = mock(WindowsWinInetStore.class);
        AtomicReference<WindowsProxySettings> actual = new AtomicReference<>(DIRECT);
        when(store.read()).thenAnswer(inv -> actual.get());
        doAnswer(inv -> { actual.set(inv.getArgument(0)); return null; }).when(store).write(any());
        SystemProxyService service = new SystemProxyService(store);
        service.enable(ENDPOINT);
        actual.set(OTHER);
        assertFalse(service.restore());
        assertTrue(service.hasPendingRecovery());
        assertThrows(BusinessException.class, () -> service.keepCurrentSettings(DIRECT, ENDPOINT));
        actual.set(LOCAL);
        assertThrows(BusinessException.class, () -> service.keepCurrentSettings(LOCAL, ENDPOINT));
        assertTrue(service.hasPendingRecovery());
        actual.set(OTHER);
        service.keepCurrentSettings(OTHER, ENDPOINT);
        assertFalse(service.hasPendingRecovery());
        assertEquals(OTHER, actual.get());
    }

    @Test void failedRollbackRetainsOriginalSettings() {
        WindowsWinInetStore store = mock(WindowsWinInetStore.class);
        AtomicReference<WindowsProxySettings> actual = new AtomicReference<>(DIRECT);
        when(store.read()).thenAnswer(inv -> actual.get());
        doAnswer(inv -> { actual.set(inv.getArgument(0)); throw new IllegalStateException("notify failed"); }).when(store).write(any());
        SystemProxyService service = new SystemProxyService(store);
        BusinessException failure = assertThrows(BusinessException.class, () -> service.enable(ENDPOINT));
        assertEquals(1, failure.getSuppressed().length);
        assertTrue(service.hasPendingRecovery());
        doAnswer(inv -> { actual.set(inv.getArgument(0)); return null; }).when(store).write(any());
        assertTrue(service.restore());
        assertEquals(DIRECT, actual.get());
    }

    @Test void detectsProtocolSettingsAndConservativelyRejectsUnknown() {
        assertEquals(SystemProxyUsage.IN_USE, SystemProxyUsageDetector.detect(new WindowsProxySettings(3, "http=localhost:8888;https=127.0.0.1:8899", "", ""), ENDPOINT));
        assertEquals(SystemProxyUsage.NOT_IN_USE, SystemProxyUsageDetector.detect(OTHER, ENDPOINT));
        assertEquals(SystemProxyUsage.UNKNOWN, SystemProxyUsageDetector.detect(new WindowsProxySettings(7, "localhost:8888", "", ""), ENDPOINT));
        assertEquals(SystemProxyUsage.UNKNOWN, SystemProxyUsageDetector.detect(new WindowsProxySettings(3, "unknown.example:8888", "", ""), ENDPOINT));
    }
}
