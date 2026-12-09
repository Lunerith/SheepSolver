package com.sheepsolver.desktop;

import com.sheepsolver.SheepProxyService;

/** Serializes proxy start/stop and system-settings restoration, including window close. */
final class DesktopProxyController {
    private final SheepProxyService proxy;
    private final WindowsProxyController settings;
    private boolean closed;
    DesktopProxyController(SheepProxyService proxy, WindowsProxyController settings) { this.proxy = proxy; this.settings = settings; }
    synchronized String status() { return settings.status(); }
    synchronized void start(char[] password) {
        if (closed) throw new IllegalStateException("程序正在退出");
        proxy.startProxy(password);
        try { settings.enable(); }
        catch (RuntimeException error) { proxy.stopProxy(); throw error; }
    }
    synchronized boolean stop() {
        boolean restored = settings.restore();
        proxy.stopProxy();
        return restored;
    }
    synchronized void close() { closed = true; stop(); }
}
