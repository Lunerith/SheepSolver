package com.sheepsolver.proxy.infrastructure.system;

import com.sheepsolver.proxy.domain.model.WindowsProxySettings;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.Union;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinBase.FILETIME;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;
import org.springframework.stereotype.Component;

import static com.sheepsolver.proxy.infrastructure.constants.WindowsProxyConstants.AUTO_CONFIG;
import static com.sheepsolver.proxy.infrastructure.constants.WindowsProxyConstants.BYPASS;
import static com.sheepsolver.proxy.infrastructure.constants.WindowsProxyConstants.FLAGS;
import static com.sheepsolver.proxy.infrastructure.constants.WindowsProxyConstants.FLAGS_UI;
import static com.sheepsolver.proxy.infrastructure.constants.WindowsProxyConstants.PER_CONNECTION;
import static com.sheepsolver.proxy.infrastructure.constants.WindowsProxyConstants.REFRESH;
import static com.sheepsolver.proxy.infrastructure.constants.WindowsProxyConstants.SERVER;
import static com.sheepsolver.proxy.infrastructure.constants.WindowsProxyConstants.SETTINGS_CHANGED;

/**
 * Windows WinINet 当前用户代理设置存储适配器
 *
 * @author Lunerith
 * @since 1.0.0
 */
@Component
public class WindowsWinInetStore {

    /**
     * 读取当前用户的 WinINet 代理设置
     *
     * @return 当前系统代理设置
     */
    public WindowsProxySettings read() {
        try { return query(FLAGS_UI); }
        catch (RuntimeException exception) { return query(FLAGS); }
    }

    /**
     * 写入当前用户的 WinINet 代理设置
     *
     * @param settings 待写入的代理设置
     */
    public void write(WindowsProxySettings settings) {
        Option[] options = createOptions(FLAGS, SERVER, BYPASS, AUTO_CONFIG);
        options[0].value.setType(int.class);
        options[0].value.number = settings.flags();

        Memory server = createWideString(settings.server());
        Memory bypass = createWideString(settings.bypass());
        Memory autoConfig = createWideString(settings.autoConfigUrl());

        options[1].value.setType(Pointer.class);
        options[1].value.pointer = server;
        options[2].value.setType(Pointer.class);
        options[2].value.pointer = bypass;
        options[3].value.setType(Pointer.class);
        options[3].value.pointer = autoConfig;

        for (Option option : options) option.write();

        OptionList list = createOptionList(options);

        setOptionOrThrow(PER_CONNECTION, list.getPointer(), list.size(), "无法修改 Windows 系统代理设置");
        setOptionOrThrow(SETTINGS_CHANGED, null, 0, "Windows 未能通知系统代理设置变更");
        setOptionOrThrow(REFRESH, null, 0, "Windows 未能刷新系统代理设置");
    }

    /**
     * 设置 WinINet 连接选项并检查调用结果
     *
     * @param option      选项编号
     * @param buffer      选项数据
     * @param length      数据长度
     * @param errorMessage 失败提示
     */
    private static void setOptionOrThrow(int option, Pointer buffer, int length, String errorMessage) {
        if (!Internet.INSTANCE.InternetSetOptionW(null, option, buffer, length)) {
            throw new IllegalStateException(errorMessage + ", 错误码：" + Native.getLastError());
        }
    }

    /**
     * 查询指定 WinINet 连接选项
     *
     * @param flagsOption 代理标志选项编号
     * @return 当前系统代理设置
     */
    private WindowsProxySettings query(int flagsOption) {
        Option[] options = createOptions(flagsOption, SERVER, BYPASS, AUTO_CONFIG);

        OptionList list = createOptionList(options);
        IntByReference length = new IntByReference(list.size());

        if (!Internet.INSTANCE.InternetQueryOptionW(null, PER_CONNECTION, list.getPointer(), length)) {
            throw new IllegalStateException("无法读取 Windows 系统代理设置, 错误码：" + Native.getLastError());
        }

        try {
            for (Option option : options) option.read();
            return new WindowsProxySettings(
                    options[0].value.number,
                    readWideString(options[1].value.pointer),
                    readWideString(options[2].value.pointer),
                    readWideString(options[3].value.pointer)
            );
        } finally { freeNativeStrings(options); }
    }

    /**
     * 创建 WinINet 连接选项数组
     *
     * @param ids 选项编号
     * @return 连接选项数组
     */
    private static Option[] createOptions(int... ids) {
        Option[] options = (Option[]) new Option().toArray(ids.length);

        for (int i = 0; i < ids.length; i++) {
            options[i].option = ids[i];
            options[i].value.setType(i == 0 ? int.class : Pointer.class);
            options[i].write();
        }

        return options;
    }

    /**
     * 创建 WinINet 连接选项列表
     *
     * @param options 连接选项数组
     * @return 连接选项列表
     */
    private static OptionList createOptionList(Option[] options) {
        OptionList list = new OptionList();
        list.size = list.size();
        list.count = options.length;
        list.options = options[0].getPointer();
        list.write();
        return list;
    }

    /**
     * 释放 WinINet 返回的字符串内存
     *
     * @param options 连接选项数组
     */
    private static void freeNativeStrings(Option[] options) {
        for (int i = 1; i < options.length; i++) {
            Pointer pointer = options[i].value.pointer;
            if (pointer != null) Kernel32.INSTANCE.GlobalFree(pointer);
        }
    }

    /**
     * 读取宽字符串指针内容
     *
     * @param pointer 宽字符串指针
     * @return 字符串内容
     */
    private static String readWideString(Pointer pointer) { return pointer == null ? "" : pointer.getWideString(0); }

    /**
     * 创建宽字符串内存
     *
     * @param value 字符串内容
     * @return 宽字符串内存
     */
    private static Memory createWideString(String value) {
        String text = value == null ? "" : value;
        Memory memory = new Memory((long) (text.length() + 1) * Native.WCHAR_SIZE);
        memory.setWideString(0, text);
        return memory;
    }

    /** WinINet 连接选项结构 */
    @Structure.FieldOrder({"option", "value"})
    public static class Option extends Structure {
        public int option;
        public OptionValue value = new OptionValue();
    }

    /** WinINet 连接选项值结构 */
    public static class OptionValue extends Union {
        public int number;
        public Pointer pointer;
        public FILETIME time;
    }

    /** WinINet 连接选项列表结构 */
    @Structure.FieldOrder({"size", "connection", "count", "error", "options"})
    public static class OptionList extends Structure {
        public int size;
        public Pointer connection;
        public int count;
        public int error;
        public Pointer options;
    }

    /** WinINet 原生函数映射 */
    private interface Internet extends StdCallLibrary {
        Internet INSTANCE = Native.load("wininet", Internet.class, W32APIOptions.UNICODE_OPTIONS);
        boolean InternetQueryOptionW(Pointer internet, int option, Pointer buffer, IntByReference length);
        boolean InternetSetOptionW(Pointer internet, int option, Pointer buffer, int length);
    }
}
