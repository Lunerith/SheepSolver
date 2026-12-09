package com.sheepsolver.board;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** 解码大世界静态 .map 布局，并按 game_start 下发的种子还原牌型。 */
public final class WorldMapDecoder {

    private static final int MAP_HEADER_SIZE = 21;
    private static final long UNSIGNED_INT_MASK = 0xffff_ffffL;

    private WorldMapDecoder() {}

    public static DecodedMap decode(byte[] bytes, int[] seed) {
        return decode(bytes, seed, false);
    }

    /**
     * Decodes a level, optionally applying the previous level's final click callback.
     * The client synchronously initializes the next map before that callback decays
     * currently visible Gold tiles, so only visible Gold tiles start one charge lower.
     */
    public static DecodedMap decode(byte[] bytes, int[] seed, boolean previousLevelFinalClick) {
        if (bytes.length < MAP_HEADER_SIZE + 1) {
            throw new IllegalArgumentException(".map 文件过短：" + bytes.length + " 字节");
        }
        if (bytes[0] != '.' || bytes[1] != 'm' || bytes[2] != 'a' || bytes[3] != 'p') {
            throw new IllegalArgumentException(".map 文件头不匹配");
        }
        if (seed == null || seed.length != 4) {
            throw new IllegalArgumentException("大世界种子必须包含 4 个数");
        }

        Map<Integer, List<Object>> root = parse(bytes, MAP_HEADER_SIZE, bytes.length);
        Map<Integer, Integer> typeGroups = parseTypeGroups(root);
        TreeMap<Integer, List<MapCard>> layers = parseLayers(root);
        List<MapCard> cards = layers.values().stream().flatMap(List::stream).toList();
        if (cards.isEmpty()) throw new IllegalArgumentException(".map 中没有牌面布局");

        List<Integer> pool = new ArrayList<>();
        typeGroups.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            for (int i = 0; i < entry.getValue() * 3; i++) pool.add(entry.getKey());
        });
        long untypedCount = cards.stream().filter(card -> card.type == 0).count();
        if (pool.size() != untypedCount) {
            throw new IllegalArgumentException("牌型池有 " + pool.size() + " 张，布局中待分配牌有 "
                    + untypedCount + " 张");
        }

        XorShift random = new XorShift(seed);
        for (int i = pool.size() - 1; i >= 0; i--) {
            int swapIndex = (int) Math.floor(random.nextDouble() * (i + 1));
            Collections.swap(pool, i, swapIndex);
        }
        for (List<MapCard> layerCards : layers.values()) {
            for (MapCard card : layerCards) {
                if (card.type == 0) card.type = pool.remove(pool.size() - 1);
            }
        }

        List<GameCard> result = new ArrayList<>(cards.size());
        for (MapCard card : cards) {
            result.add(new GameCard(result.size(), card.id, card.layer, card.x, card.y, card.type,
                    card.moldType, card.metaType, card.metaData));
        }
        int levelKey = (int) firstNumber(root, 3, 0);
        int poolSize = typeGroups.values().stream().mapToInt(groups -> groups * 3).sum();
        LightningConfig lightningConfig = parseLightningConfig(root, seed, poolSize);
        if (lightningConfig != null && previousLevelFinalClick) {
            lightningConfig = lightningConfig.withInitiallyDecayedCards(
                    visibleGoldCards(result, lightningConfig.type()));
        }
        return new DecodedMap(levelKey, result, lightningConfig);
    }

    private static Set<Integer> visibleGoldCards(List<GameCard> cards, int goldType) {
        Set<Integer> visible = new java.util.HashSet<>();
        for (GameCard lower : cards) {
            if (lower.type() != goldType) continue;
            boolean covered = cards.stream().anyMatch(upper -> upper.layer() > lower.layer()
                    && Math.abs(upper.x() - lower.x()) < 8
                    && Math.abs(upper.y() - lower.y()) < 8);
            if (!covered) visible.add(lower.index());
        }
        return Set.copyOf(visible);
    }

    private static LightningConfig parseLightningConfig(Map<Integer, List<Object>> root, int[] seed, int poolSize) {
        List<Object> configValues = values(root, 6);
        if (configValues.isEmpty()) return null;
        byte[] bytes = (byte[]) configValues.get(0);
        Map<Integer, List<Object>> goldBlockData = parse(bytes, 0, bytes.length);
        int collectCount = (int) firstNumber(goldBlockData, 1, 0);
        List<Object> blockValues = values(goldBlockData, 2);
        if (collectCount <= 0 || blockValues.isEmpty()) return null;
        byte[] blockBytes = (byte[]) blockValues.get(0);
        Map<Integer, List<Object>> block = parse(blockBytes, 0, blockBytes.length);
        int type = (int) firstNumber(block, 1, -1);
        if (type < 0) return null;
        return new LightningConfig(type, collectCount, seed, poolSize);
    }

    private static Map<Integer, Integer> parseTypeGroups(Map<Integer, List<Object>> root) {
        Map<Integer, Integer> result = new HashMap<>();
        for (Object value : values(root, 4)) {
            Map<Integer, List<Object>> entry = parse((byte[]) value, 0, ((byte[]) value).length);
            int type = Integer.parseInt(firstString(entry, 1, "0"));
            int groups = (int) firstNumber(entry, 2, 0);
            result.put(type, groups);
        }
        return result;
    }

    private static TreeMap<Integer, List<MapCard>> parseLayers(Map<Integer, List<Object>> root) {
        TreeMap<Integer, List<MapCard>> result = new TreeMap<>();
        for (Object value : values(root, 5)) {
            byte[] layerBytes = (byte[]) value;
            Map<Integer, List<Object>> layerEntry = parse(layerBytes, 0, layerBytes.length);
            int layerNumber = Integer.parseInt(firstString(layerEntry, 1, "0"));
            byte[] holderBytes = firstBytes(layerEntry, 2);
            Map<Integer, List<Object>> holder = parse(holderBytes, 0, holderBytes.length);
            List<MapCard> cards = result.computeIfAbsent(layerNumber, ignored -> new ArrayList<>());
            for (Object cardValue : values(holder, 1)) {
                byte[] cardBytes = (byte[]) cardValue;
                Map<Integer, List<Object>> card = parse(cardBytes, 0, cardBytes.length);
                cards.add(new MapCard(
                        firstString(card, 1, ""),
                        (int) firstNumber(card, 5, layerNumber),
                        (int) firstNumber(card, 3, 0),
                        (int) firstNumber(card, 4, 0),
                        (int) firstNumber(card, 2, 0),
                        (int) firstNumber(card, 6, 1),
                        (int) firstNumber(card, 7, 0),
                        (int) firstNumber(card, 8, 0)));
            }
        }
        return result;
    }

    private static Map<Integer, List<Object>> parse(byte[] bytes, int start, int end) {
        Map<Integer, List<Object>> fields = new HashMap<>();
        int[] position = {start};
        while (position[0] < end) {
            long tag = readVarint(bytes, position, end);
            int field = (int) (tag >>> 3);
            int wire = (int) (tag & 7);
            Object value;
            switch (wire) {
                case 0 -> value = readVarint(bytes, position, end);
                case 1 -> {
                    require(position[0] + 8 <= end, "protobuf fixed64 越界");
                    value = 0L;
                    position[0] += 8;
                }
                case 2 -> {
                    long length = readVarint(bytes, position, end);
                    require(length <= Integer.MAX_VALUE && position[0] + length <= end, "protobuf 长度越界");
                    int count = (int) length;
                    byte[] nested = new byte[count];
                    System.arraycopy(bytes, position[0], nested, 0, count);
                    position[0] += count;
                    value = nested;
                }
                case 5 -> {
                    require(position[0] + 4 <= end, "protobuf fixed32 越界");
                    value = 0L;
                    position[0] += 4;
                }
                default -> throw new IllegalArgumentException("不支持的 protobuf wire type：" + wire);
            }
            fields.computeIfAbsent(field, ignored -> new ArrayList<>()).add(value);
        }
        return fields;
    }

    private static long readVarint(byte[] bytes, int[] position, int end) {
        long value = 0;
        int shift = 0;
        while (position[0] < end && shift < 64) {
            int current = bytes[position[0]++] & 0xff;
            value |= (long) (current & 0x7f) << shift;
            if ((current & 0x80) == 0) return value;
            shift += 7;
        }
        throw new IllegalArgumentException("protobuf varint 越界或过长");
    }

    private static List<Object> values(Map<Integer, List<Object>> fields, int number) {
        return fields.getOrDefault(number, List.of());
    }

    private static long firstNumber(Map<Integer, List<Object>> fields, int number, long fallback) {
        List<Object> values = values(fields, number);
        return values.isEmpty() ? fallback : (long) values.get(0);
    }

    private static String firstString(Map<Integer, List<Object>> fields, int number, String fallback) {
        List<Object> values = values(fields, number);
        return values.isEmpty() ? fallback : new String((byte[]) values.get(0), StandardCharsets.UTF_8);
    }

    private static byte[] firstBytes(Map<Integer, List<Object>> fields, int number) {
        List<Object> values = values(fields, number);
        if (values.isEmpty()) throw new IllegalArgumentException("地图缺少 protobuf 字段 " + number);
        return (byte[]) values.get(0);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }

    public record DecodedMap(int levelKey, List<GameCard> cards, LightningConfig lightningConfig) {
        public DecodedMap {
            cards = List.copyOf(cards);
        }
    }

    private static final class MapCard {
        private final String id;
        private final int layer;
        private final int x;
        private final int y;
        private int type;
        private final int moldType;
        private final int metaType;
        private final int metaData;

        private MapCard(String id, int layer, int x, int y, int type, int moldType, int metaType, int metaData) {
            this.id = id;
            this.layer = layer;
            this.x = x;
            this.y = y;
            this.type = type;
            this.moldType = moldType;
            this.metaType = metaType;
            this.metaData = metaData;
        }
    }

    private static final class XorShift {
        private int s0u;
        private int s0l;
        private int s1u;
        private int s1l;

        private XorShift(int[] seed) {
            s0u = seed[0];
            s0l = seed[1];
            s1u = seed[2];
            s1l = seed[3];
            nextDouble(); // 与游戏构造器保持一致：洗牌前先推进一次状态。
        }

        private double nextDouble() {
            long lowSum = Integer.toUnsignedLong(s1l) + Integer.toUnsignedLong(s0l);
            long carry = lowSum >>> 32;
            long high = (Integer.toUnsignedLong(s1u) + Integer.toUnsignedLong(s0u) + carry)
                    & UNSIGNED_INT_MASK;
            long low = lowSum & UNSIGNED_INT_MASK;

            int old0u = s0u;
            int old0l = s0l;
            int old1u = s1u;
            int old1l = s1l;
            s0u = old1u;
            s0l = old1l;
            int e = ((old0u << 23) | ((old0l & 0xffff_fe00) >>> 9)) ^ old0u;
            int t = (old0l << 23) ^ old0l;
            int r = (e ^ old1u) ^ (e >>> 18) ^ (old1u >>> 5);
            int c = (t ^ old1l)
                    ^ ((t >>> 18) | ((0x3ffff & e) << 14))
                    ^ ((old1l >>> 5) | ((0x1f & old1u) << 27));
            s1u = r;
            s1l = c;
            return 2.3283064365386963e-10 * high + 2.220446049250313e-16 * (low >>> 12);
        }
    }
}
