package com.sheepsolver.desktop;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Memory;
import com.sun.jna.Structure;
import com.sun.jna.Union;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinBase.FILETIME;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;
import java.util.Objects;

/** Temporarily switches the current user's LAN proxy, restoring its prior WinINet settings. */
final class WindowsProxyController {
    static final String ADDRESS = "127.0.0.1:8899";
    private static final int DIRECT = 1, PROXY = 2, AUTO_URL = 4, AUTO_DETECT = 8;
    record ProxySettings(int flags, String server, String bypass, String autoUrl) {}
    interface Store {
        ProxySettings read();
        void write(ProxySettings settings);
    }
    private final Store store;
    private ProxySettings previous, applied;
    WindowsProxyController() { this(new WinInetStore()); }
    WindowsProxyController(Store store) { this.store = store; }

    synchronized String status() {
        ProxySettings current = store.read();
        if ((current.flags & PROXY) != 0) return ADDRESS.equalsIgnoreCase(current.server)
                ? "系统代理已指向本程序，监听尚未启动" : "系统已配置其他代理，启动时会临时切换";
        if ((current.flags & (AUTO_URL | AUTO_DETECT)) != 0) return "系统使用自动代理，启动时会临时切换";
        return "系统代理未启用";
    }

    synchronized void enable() {
        if (previous != null) return;
        ProxySettings saved = store.read();
        // A stale manual setting pointing at our stopped listener should be disabled on exit.
        if ((saved.flags & PROXY) != 0 && ADDRESS.equalsIgnoreCase(saved.server)) {
            int restoredFlags = saved.flags & ~PROXY;
            saved = new ProxySettings(restoredFlags == 0 ? DIRECT : restoredFlags, saved.server, saved.bypass, saved.autoUrl);
        }
        ProxySettings target = new ProxySettings(DIRECT | PROXY, ADDRESS, "", saved.autoUrl);
        previous = saved;
        try {
            store.write(target);
            ProxySettings actual = store.read();
            if (!matchesApplied(actual, target)) throw new IllegalStateException("Windows 未应用预期代理设置");
            applied = actual;
        } catch (RuntimeException error) {
            try { store.write(saved); previous = null; } catch (RuntimeException restoreError) { error.addSuppressed(restoreError); }
            throw error;
        }
    }

    synchronized boolean restore() {
        if (previous == null) return true;
        ProxySettings actual = store.read();
        if (applied != null && !matchesApplied(actual, applied)) {
            previous = null; applied = null;
            return false;
        }
        store.write(previous);
        previous = null; applied = null;
        return true;
    }

    private static boolean matchesApplied(ProxySettings a, ProxySettings b) {
        return a.flags == b.flags && Objects.equals(normalize(a.server), normalize(b.server))
                && Objects.equals(normalize(a.bypass), normalize(b.bypass))
                && Objects.equals(normalize(a.autoUrl), normalize(b.autoUrl));
    }
    private static String normalize(String value) { return value == null ? "" : value; }

    /** WinINet is used instead of editing registry values so automatic detection is preserved. */
    static final class WinInetStore implements Store {
        private static final int PER_CONNECTION = 75, FLAGS = 1, SERVER = 2, BYPASS = 3, AUTO_CONFIG = 4, FLAGS_UI = 10;
        @Override public ProxySettings read() {
            try { return query(FLAGS_UI); }
            catch (IllegalStateException unsupported) { return query(FLAGS); }
        }
        private ProxySettings query(int flagsOption) {
            Option[] options = options(flagsOption, SERVER, BYPASS, AUTO_CONFIG);
            OptionList list = list(options);
            IntByReference length = new IntByReference(list.size());
            if (!Internet.INSTANCE.InternetQueryOptionW(null, PER_CONNECTION, list.getPointer(), length))
                throw new IllegalStateException("无法读取 Windows 系统代理设置（错误码 " + Native.getLastError() + "）");
            try {
                for (Option option : options) option.read();
                return new ProxySettings(options[0].value.number, wide(options[1].value.pointer),
                        wide(options[2].value.pointer), wide(options[3].value.pointer));
            } finally {
                for (int i = 1; i < options.length; i++) if (options[i].value.pointer != null) Kernel32.INSTANCE.GlobalFree(options[i].value.pointer);
            }
        }
        @Override public void write(ProxySettings settings) {
            // The auto-config URL is left intact; the flags decide whether it is used.
            Option[] options = options(FLAGS, SERVER, BYPASS);
            options[0].value.setType(int.class); options[0].value.number = settings.flags;
            Memory server = wideMemory(settings.server), bypass = wideMemory(settings.bypass);
            options[1].value.setType(Pointer.class); options[1].value.pointer = server;
            options[2].value.setType(Pointer.class); options[2].value.pointer = bypass;
            for (Option option : options) option.write();
            OptionList list = list(options);
            if (!Internet.INSTANCE.InternetSetOptionW(null, PER_CONNECTION, list.getPointer(), list.size()))
                throw new IllegalStateException("无法修改 Windows 系统代理设置（错误码 " + Native.getLastError() + "）");
            if (!Internet.INSTANCE.InternetSetOptionW(null, 39, null, 0) || !Internet.INSTANCE.InternetSetOptionW(null, 37, null, 0))
                throw new IllegalStateException("Windows 未能刷新代理设置（错误码 " + Native.getLastError() + "）");
        }
        private static String wide(Pointer p) { return p == null ? null : p.getWideString(0); }
        private static Memory wideMemory(String value) {
            String text = value == null ? "" : value;
            Memory memory = new Memory((long) (text.length() + 1) * Native.WCHAR_SIZE);
            memory.setWideString(0, text); return memory;
        }
        private static Option[] options(int... ids) {
            Option[] options = (Option[]) new Option().toArray(ids.length);
            for (int i = 0; i < ids.length; i++) {
                options[i].option = ids[i];
                options[i].value.setType(i == 0 ? int.class : Pointer.class);
                options[i].write();
            }
            return options;
        }
        private static OptionList list(Option[] options) {
            OptionList list = new OptionList();
            list.size = list.size(); list.count = options.length; list.options = options[0].getPointer(); list.write();
            return list;
        }
    }
    @Structure.FieldOrder({"option", "value"})
    public static class Option extends Structure { public int option; public OptionValue value = new OptionValue(); }
    public static class OptionValue extends Union { public int number; public Pointer pointer; public FILETIME time; }
    @Structure.FieldOrder({"size", "connection", "count", "error", "options"})
    public static class OptionList extends Structure {
        public int size; public Pointer connection; public int count; public int error; public Pointer options;
    }
    private interface Internet extends StdCallLibrary {
        Internet INSTANCE = Native.load("wininet", Internet.class, W32APIOptions.UNICODE_OPTIONS);
        boolean InternetQueryOptionW(Pointer internet, int option, Pointer buffer, IntByReference length);
        boolean InternetSetOptionW(Pointer internet, int option, Pointer buffer, int length);
    }
}
