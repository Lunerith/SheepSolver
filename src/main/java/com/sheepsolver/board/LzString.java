package com.sheepsolver.board;

/** LZ-String decompressFromUTF16 的 Java 实现。 */
final class LzString {

    private LzString() {
    }

    static String decompressFromUtf16(String compressed) {
        if (compressed == null) return null;
        if (compressed.isEmpty()) return "";
        return decompress(compressed.length(), 16384, index -> compressed.charAt(index) - 32);
    }

    private static String decompress(int length, int resetValue, IntAt getNextValue) {
        int[] data = {getNextValue.get(0), resetValue, 1};
        int dictionarySize = 4;
        int enlargeIn = 4;
        int numberOfBits = 3;
        StringBuilder result = new StringBuilder();
        String c;
        String w;
        String entry;
        String[] dictionary = new String[16];
        for (int i = 0; i < 3; i++) dictionary[i] = "";

        int bits = readBits(2, data, length, resetValue, getNextValue);
        switch (bits) {
            case 0 -> {
                c = String.valueOf((char) readBits(8, data, length, resetValue, getNextValue));
            }
            case 1 -> {
                c = String.valueOf((char) readBits(16, data, length, resetValue, getNextValue));
            }
            case 2 -> {
                return "";
            }
            default -> throw new IllegalArgumentException("无效的 LZ-String 数据");
        }
        dictionary[3] = c;
        w = c;
        result.append(c);

        while (true) {
            if (data[2] > length) return "";
            int code = readBits(numberOfBits, data, length, resetValue, getNextValue);
            switch (code) {
                case 0 -> {
                    dictionary = ensureCapacity(dictionary, dictionarySize);
                    dictionary[dictionarySize++] = String.valueOf(
                            (char) readBits(8, data, length, resetValue, getNextValue));
                    code = dictionarySize - 1;
                    enlargeIn--;
                }
                case 1 -> {
                    dictionary = ensureCapacity(dictionary, dictionarySize);
                    dictionary[dictionarySize++] = String.valueOf(
                            (char) readBits(16, data, length, resetValue, getNextValue));
                    code = dictionarySize - 1;
                    enlargeIn--;
                }
                case 2 -> {
                    return result.toString();
                }
                default -> {
                }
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

    private static int readBits(int count, int[] data, int length, int resetValue, IntAt getNextValue) {
        int bits = 0;
        int power = 1;
        int maxPower = 1 << count;
        while (power != maxPower) {
            int resb = data[0] & data[1];
            data[1] >>= 1;
            if (data[1] == 0) {
                data[1] = resetValue;
                data[0] = data[2] < length ? getNextValue.get(data[2]++) : 0;
            }
            if (resb > 0) bits |= power;
            power <<= 1;
        }
        return bits;
    }

    private static String[] ensureCapacity(String[] dictionary, int index) {
        if (index < dictionary.length) return dictionary;
        return java.util.Arrays.copyOf(dictionary, Math.max(dictionary.length * 2, index + 1));
    }

    @FunctionalInterface
    private interface IntAt {
        int get(int index);
    }
}
