package com.sheepsolver.board.infrastructure.codec;

import lombok.experimental.UtilityClass;

/**
 * 提供 LZ-String UTF-16 解压能力
 *
 * @author Lunerith
 * @since 1.0.0
 */
@UtilityClass
public class LzStringCodec {

    private static final int BYTE_BITS = 8;
    private static final int UTF16_BITS = 16;
    private static final int END_OF_STREAM_CODE = 2;
    private static final int INITIAL_ENLARGE_IN = 4;
    private static final int INITIAL_NUMBER_OF_BITS = 3;
    private static final int INITIAL_DICTIONARY_SIZE = 4;
    private static final int UTF16_RESET_VALUE = 1 << 14;
    private static final int INITIAL_DICTIONARY_CAPACITY = 16;

    /**
     * 解压 LZ-String UTF-16 正文
     *
     * @param compressed 压缩正文
     * @return 解压后的文本, 输入为空时返回空文本, 输入无效时返回 null
     */
    public String decompressFromUtf16(String compressed) {
        if (compressed == null) return null;
        if (compressed.isEmpty()) return "";
        return decompress(compressed.length(), index -> compressed.charAt(index) - 32);
    }

    /**
     * 按 LZ-String 字典规则解压字符序列
     *
     * @param length        压缩字符数量
     * @param getNextValue 读取指定位置的压缩字符
     * @return 解压后的文本
     */
    private String decompress(int length, IntAt getNextValue) {
        int[] data = {getNextValue.get(0), LzStringCodec.UTF16_RESET_VALUE, 1};
        int dictionarySize = INITIAL_DICTIONARY_SIZE;
        int enlargeIn = INITIAL_ENLARGE_IN;
        int numberOfBits = INITIAL_NUMBER_OF_BITS;
        StringBuilder result = new StringBuilder();
        String c;
        String w;
        String entry;
        String[] dictionary = new String[INITIAL_DICTIONARY_CAPACITY];
        for (int i = 0; i < 3; i++) dictionary[i] = "";

        int bits = readBits(2, data, length, getNextValue);
        switch (bits) {
            case 0 -> c = String.valueOf((char) readBits(BYTE_BITS, data, length, getNextValue));
            case 1 -> c = String.valueOf((char) readBits(UTF16_BITS, data, length, getNextValue));
            case END_OF_STREAM_CODE -> { return ""; }
            default -> throw new IllegalArgumentException("无效的 LZ-String 数据");
        }

        dictionary[3] = c;
        w = c;
        result.append(c);

        while (true) {
            if (data[2] > length) return "";
            int code = readBits(numberOfBits, data, length, getNextValue);
            switch (code) {
                case 0 -> {
                    dictionary = ensureCapacity(dictionary, dictionarySize);
                    dictionary[dictionarySize++] = String.valueOf((char) readBits(BYTE_BITS, data, length, getNextValue));
                    code = dictionarySize - 1;
                    enlargeIn--;
                }
                case 1 -> {
                    dictionary = ensureCapacity(dictionary, dictionarySize);
                    dictionary[dictionarySize++] = String.valueOf((char) readBits(UTF16_BITS, data, length, getNextValue));
                    code = dictionarySize - 1;
                    enlargeIn--;
                }
                case END_OF_STREAM_CODE -> { return result.toString(); }
                default -> { }
            }

            if (enlargeIn == 0) {
                enlargeIn = 1 << numberOfBits;
                numberOfBits++;
            }

            if (code < dictionarySize && dictionary[code] != null) {
                entry = dictionary[code];
            } else if (code == dictionarySize) {
                entry = w + w.charAt(0);
            } else {
                return null;
            }

            result.append(entry);
            dictionary = ensureCapacity(dictionary, dictionarySize);
            dictionary[dictionarySize++] = w + entry.charAt(0);
            enlargeIn--;
            w = entry;

            if (enlargeIn == 0) {
                enlargeIn = 1 << numberOfBits;
                numberOfBits++;
            }
        }
    }

    /**
     * 从压缩字符序列中读取指定数量的低位比特
     *
     * @param count         需要读取的比特数量
     * @param data          当前比特读取状态
     * @param length        压缩字符数量
     * @param getNextValue 读取指定位置的压缩字符
     * @return 读取出的整数值
     */
    private int readBits(int count, int[] data, int length, IntAt getNextValue) {
        int bits = 0;
        int power = 1;
        int maxPower = 1 << count;
        while (power != maxPower) {
            int resb = data[0] & data[1];
            data[1] >>= 1;
            if (data[1] == 0) {
                data[1] = LzStringCodec.UTF16_RESET_VALUE;
                data[0] = data[2] < length ? getNextValue.get(data[2]++) : 0;
            }
            if (resb > 0) bits |= power;
            power <<= 1;
        }
        return bits;
    }

    /**
     * 确保字典能够容纳指定索引
     *
     * @param dictionary 当前字典
     * @param index       需要容纳的索引
     * @return 原字典或扩容后的字典
     */
    private String[] ensureCapacity(String[] dictionary, int index) {
        if (index < dictionary.length) return dictionary;
        return java.util.Arrays.copyOf(dictionary, Math.max(dictionary.length * 2, index + 1));
    }

    /**
     * 读取压缩字符的函数
     */
    @FunctionalInterface
    private interface IntAt {

        /**
         * 读取指定位置的字符值
         *
         * @param index 字符位置
         * @return 字符值
         */
        int get(int index);
    }
}
