package com.sheepsolver.desktop;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;
import static org.junit.jupiter.api.Assertions.*;

class WindowsProxyControllerTest {
    static class FakeStore implements WindowsProxyController.Store {
        WindowsProxyController.ProxySettings value;
        boolean fail;
        FakeStore(WindowsProxyController.ProxySettings value) { this.value = value; }
        @Override public WindowsProxyController.ProxySettings read() { return value; }
        @Override public void write(WindowsProxyController.ProxySettings settings) {
            value = settings;
            if (fail) { fail = false; throw new IllegalStateException("simulated failure"); }
        }
    }
    @Test void enablesAndRestoresManualAndAutomaticSettings() {
        var before = new WindowsProxyController.ProxySettings(2|4|8, "other:8080", "localhost", "http://example.invalid/proxy.pac");
        var store = new FakeStore(before); var controller = new WindowsProxyController(store);
        controller.enable();
        assertEquals(3, store.value.flags()); assertEquals(WindowsProxyController.ADDRESS, store.value.server());
        assertTrue(controller.restore()); assertEquals(before, store.value);
    }
    @Test void preservesExternalChangesOnStop() {
        var store = new FakeStore(new WindowsProxyController.ProxySettings(1, "", "", ""));
        var controller = new WindowsProxyController(store); controller.enable();
        store.value = new WindowsProxyController.ProxySettings(3, "different:9000", "", "");
        assertFalse(controller.restore()); assertEquals("different:9000", store.value.server());
    }
    @Test void restoresOnPartialFailure() {
        var before = new WindowsProxyController.ProxySettings(2, "original:8080", null, null);
        var store = new FakeStore(before); store.fail = true;
        var controller = new WindowsProxyController(store);
        assertThrows(IllegalStateException.class, controller::enable); assertEquals(before, store.value);
    }
    @Test void previouslyManualLocalProxyIsDisabledAtStop() {
        var store = new FakeStore(new WindowsProxyController.ProxySettings(3, WindowsProxyController.ADDRESS, "", ""));
        var controller = new WindowsProxyController(store); controller.enable();
        assertTrue(controller.restore()); assertEquals(1, store.value.flags());
    }
    @Test void readsActualWindowsProxyWithoutChangingIt() {
        var store = new WindowsProxyController.WinInetStore();
        var actual = store.read();
        var independent = new IeProxyConfig();
        assertTrue(Http.INSTANCE.WinHttpGetIEProxyConfigForCurrentUser(independent));
        independent.read();
        try {
            assertEquals(independent.autoDetect != 0, (actual.flags() & 8) != 0);
            if (independent.autoUrl != null) assertEquals(independent.autoUrl.getWideString(0), actual.autoUrl());
        } finally {
            if (independent.autoUrl != null) Kernel32.INSTANCE.GlobalFree(independent.autoUrl);
            if (independent.proxy != null) Kernel32.INSTANCE.GlobalFree(independent.proxy);
            if (independent.bypass != null) Kernel32.INSTANCE.GlobalFree(independent.bypass);
        }
    }
    @Test
    @EnabledIfSystemProperty(named = "sheepsolver.test.realProxy", matches = "true")
    void temporarilySetsAndRestoresActualWindowsProxy() {
        var store = new WindowsProxyController.WinInetStore();
        var before = store.read();
        org.junit.jupiter.api.Assumptions.assumeFalse((before.flags() & 2) != 0
                && WindowsProxyController.ADDRESS.equalsIgnoreCase(before.server()), "已有同地址代理，跳过实际修改测试");
        var controller = new WindowsProxyController(store);
        try {
            controller.enable();
            var during = store.read();
            assertEquals(WindowsProxyController.ADDRESS, during.server());
            assertTrue((during.flags() & 2) != 0);
            assertEquals(0, during.flags() & (4 | 8));
        } finally {
            if (!controller.restore()) store.write(before);
        }
        var after = store.read();
        assertEquals(before.flags(), after.flags());
        assertEquals(normalize(before.server()), normalize(after.server()));
        assertEquals(normalize(before.bypass()), normalize(after.bypass()));
        assertEquals(normalize(before.autoUrl()), normalize(after.autoUrl()));
    }
    private static String normalize(String value) { return value == null ? "" : value; }
    @Structure.FieldOrder({"autoDetect", "autoUrl", "proxy", "bypass"})
    public static class IeProxyConfig extends Structure { public int autoDetect; public Pointer autoUrl, proxy, bypass; }
    private interface Http extends StdCallLibrary {
        Http INSTANCE = Native.load("winhttp", Http.class, W32APIOptions.UNICODE_OPTIONS);
        boolean WinHttpGetIEProxyConfigForCurrentUser(IeProxyConfig config);
    }
}
