package com.sheepsolver.board.infrastructure.parser;

import com.sheepsolver.board.domain.model.GameCard;
import com.sheepsolver.board.domain.model.LightningConfig;
import com.sheepsolver.board.infrastructure.utils.StaticMapUtils;
import lombok.experimental.UtilityClass;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static com.sheepsolver.board.infrastructure.constants.StaticMapConstants.MAP_HEADER_SIZE;
import static com.sheepsolver.board.domain.constants.BoardConstants.MAP_SEED_COMPONENT_COUNT;

/**
 * 独立解析一张大世界静态地图并根据种子还原牌型
 *
 * @author Lunerith
 * @since 1.0.0
 */

@UtilityClass
public final class WorldMapDecoder {

    private static final int ROOT_LEVEL_KEY_FIELD = 3;
    private static final int ROOT_TYPE_GROUP_FIELD = 4;
    private static final int ROOT_LAYER_FIELD = 5;
    private static final int ROOT_LIGHTNING_FIELD = 6;
    private static final int TYPE_GROUP_TYPE_FIELD = 1;
    private static final int TYPE_GROUP_COUNT_FIELD = 2;
    private static final int LAYER_NUMBER_FIELD = 1;
    private static final int LAYER_HOLDER_FIELD = 2;
    private static final int CARD_ID_FIELD = 1;
    private static final int CARD_TYPE_FIELD = 2;
    private static final int CARD_X_FIELD = 3;
    private static final int CARD_Y_FIELD = 4;
    private static final int CARD_LAYER_FIELD = 5;
    private static final int CARD_MOLD_TYPE_FIELD = 6;
    private static final int CARD_META_TYPE_FIELD = 7;
    private static final int CARD_META_DATA_FIELD = 8;
    private static final long UNSIGNED_INT_MASK = 0xffff_ffffL;

    /**
     * 解析一张独立的大世界静态地图
     *
     * @param bytes 地图正文
     * @param seed  地图种子
     * @return 还原后的地图
     */
    public static DecodedMap decode(byte[] bytes, int[] seed) {
        StaticMapUtils.validateMap(bytes);
        if (seed == null || seed.length != MAP_SEED_COMPONENT_COUNT) throw new IllegalArgumentException("大世界种子必须包含 4 个数");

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
        if (pool.size() != untypedCount) throw new IllegalArgumentException("牌型池数量与待分配牌数量不一致");

        XorShift random = new XorShift(seed);
        for (int i = pool.size() - 1; i >= 0; i--) {
            int swapIndex = (int) Math.floor(random.nextDouble() * (i + 1));
            Collections.swap(pool, i, swapIndex);
        }
        for (List<MapCard> layerCards : layers.values()) {
            for (MapCard card : layerCards) if (card.type == 0) card.type = pool.removeLast();
        }

        List<GameCard> result = new ArrayList<>(cards.size());
        for (MapCard card : cards) {
            result.add(new GameCard(result.size(), card.id, card.layer, card.x, card.y, card.type,
                    card.moldType, card.metaType, card.metaData));
        }

        int levelKey = (int) firstNumber(root, ROOT_LEVEL_KEY_FIELD, 0);
        int poolSize = typeGroups.values().stream().mapToInt(groups -> groups * 3).sum();
        return new DecodedMap(levelKey, result, parseLightningConfig(root, seed, poolSize));
    }

    /**
     * 解析地图中的闪电牌配置
     *
     * @param root     地图根节点字段
     * @param seed     地图种子
     * @param poolSize 牌型池大小
     * @return 闪电牌配置, 没有有效配置时返回 null
     */
    private static LightningConfig parseLightningConfig(Map<Integer, List<Object>> root, int[] seed, int poolSize) {
        List<Object> configValues = values(root, ROOT_LIGHTNING_FIELD);
        if (configValues.isEmpty()) return null;

        byte[] goldBlockBytes = (byte[]) configValues.getFirst();
        Map<Integer, List<Object>> goldBlockData = parse(goldBlockBytes, 0, goldBlockBytes.length);
        int collectCount = (int) firstNumber(goldBlockData, 1, 0);
        List<Object> blockValues = values(goldBlockData, 2);
        if (collectCount <= 0 || blockValues.isEmpty()) return null;

        byte[] blockBytes = (byte[]) blockValues.getFirst();
        Map<Integer, List<Object>> block = parse(blockBytes, 0, blockBytes.length);
        int type = (int) firstNumber(block, 1, -1);
        return type < 0 ? null : new LightningConfig(type, collectCount, seed, poolSize);
    }

    /**
     * 解析地图中的牌型分组
     *
     * @param root 地图根节点字段
     * @return 牌型编号与牌组数量的映射
     */
    private static Map<Integer, Integer> parseTypeGroups(Map<Integer, List<Object>> root) {
        Map<Integer, Integer> result = new HashMap<>();
        for (Object value : values(root, ROOT_TYPE_GROUP_FIELD)) {
            byte[] entryBytes = (byte[]) value;
            Map<Integer, List<Object>> entry = parse(entryBytes, 0, entryBytes.length);
            int type = Integer.parseInt(firstString(entry, TYPE_GROUP_TYPE_FIELD, "0"));
            int groups = (int) firstNumber(entry, TYPE_GROUP_COUNT_FIELD, 0);
            if (type < 0 || groups < 0) throw new IllegalArgumentException("地图牌型分组无效");
            result.put(type, groups);
        }
        return result;
    }

    /**
     * 解析地图中的图层和牌面坐标
     *
     * @param root 地图根节点字段
     * @return 按图层编号排列的中间牌面数据
     */
    private static TreeMap<Integer, List<MapCard>> parseLayers(Map<Integer, List<Object>> root) {
        TreeMap<Integer, List<MapCard>> result = new TreeMap<>();
        for (Object value : values(root, ROOT_LAYER_FIELD)) {
            byte[] layerBytes = (byte[]) value;
            Map<Integer, List<Object>> layerEntry = parse(layerBytes, 0, layerBytes.length);
            int layerNumber = Integer.parseInt(firstString(layerEntry, LAYER_NUMBER_FIELD, "0"));
            List<Object> holderValues = values(layerEntry, LAYER_HOLDER_FIELD);
            if (holderValues.isEmpty()) throw new IllegalArgumentException("地图缺少 protobuf 字段 " + LAYER_HOLDER_FIELD);
            byte[] holderBytes = (byte[]) holderValues.getFirst();
            Map<Integer, List<Object>> holder = parse(holderBytes, 0, holderBytes.length);
            List<MapCard> cards = result.computeIfAbsent(layerNumber, ignored -> new ArrayList<>());
            for (Object cardValue : values(holder, 1)) {
                byte[] cardBytes = (byte[]) cardValue;
                Map<Integer, List<Object>> card = parse(cardBytes, 0, cardBytes.length);
                cards.add(new MapCard(
                        firstString(card, CARD_ID_FIELD, ""),
                        (int) firstNumber(card, CARD_LAYER_FIELD, layerNumber),
                        (int) firstNumber(card, CARD_X_FIELD, 0),
                        (int) firstNumber(card, CARD_Y_FIELD, 0),
                        (int) firstNumber(card, CARD_TYPE_FIELD, 0),
                        (int) firstNumber(card, CARD_MOLD_TYPE_FIELD, 1),
                        (int) firstNumber(card, CARD_META_TYPE_FIELD, 0),
                        (int) firstNumber(card, CARD_META_DATA_FIELD, 0)
                ));
            }
        }
        return result;
    }

    /**
     * 解析指定范围内的 protobuf-like 字段
     *
     * @param bytes 原始地图正文
     * @param start 起始位置
     * @param end   结束位置
     * @return 字段编号与字段值的映射
     */
    private static Map<Integer, List<Object>> parse(byte[] bytes, int start, int end) {
        Map<Integer, List<Object>> fields = new HashMap<>();
        int[] position = {start};
        while (position[0] < end) {
            long tag = readVarInt(bytes, position, end);
            int field = (int) (tag >>> 3);
            int wire = (int) (tag & 7);
            Object value;
            switch (wire) {
                case 0 -> value = readVarInt(bytes, position, end);
                case 1 -> {
                    require(position[0] + 8 <= end, "protobuf fixed64 越界");
                    value = 0L;
                    position[0] += 8;
                }
                case 2 -> {
                    long length = readVarInt(bytes, position, end);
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

    /**
     * 读取 protobuf VarInt 数值
     *
     * @param bytes    原始字段数据
     * @param position 当前读取位置
     * @param end      可读取范围的结束位置
     * @return VarInt 数值
     */
    private static long readVarInt(byte[] bytes, int[] position, int end) {
        long value = 0;
        int shift = 0;
        while (position[0] < end && shift < 64) {
            int current = bytes[position[0]++] & 0xff;
            value |= (long) (current & 0x7f) << shift;
            if ((current & 0x80) == 0) return value;
            shift += 7;
        }
        throw new IllegalArgumentException("protobuf VarInt 越界或过长");
    }

    /**
     * 读取指定字段的全部值
     *
     * @param fields 字段映射
     * @param number 字段编号
     * @return 字段值列表, 字段不存在时返回空列表
     */
    private static List<Object> values(Map<Integer, List<Object>> fields, int number) {
        return fields.getOrDefault(number, List.of());
    }

    /**
     * 读取指定字段的第一个数值
     *
     * @param fields   字段映射
     * @param number   字段编号
     * @param fallback 字段不存在时的默认值
     * @return 字段数值或默认值
     */
    private static long firstNumber(Map<Integer, List<Object>> fields, int number, long fallback) {
        List<Object> values = values(fields, number);
        return values.isEmpty() ? fallback : (long) values.getFirst();
    }

    /**
     * 读取指定字段的第一个 UTF-8 字符串
     *
     * @param fields   字段映射
     * @param number   字段编号
     * @param fallback 字段不存在时的默认值
     * @return 字段字符串或默认值
     */
    private static String firstString(Map<Integer, List<Object>> fields, int number, String fallback) {
        List<Object> values = values(fields, number);
        return values.isEmpty() ? fallback : new String((byte[]) values.getFirst(), StandardCharsets.UTF_8);
    }

    /**
     * 校验地图二进制解析条件
     *
     * @param condition 待校验条件
     * @param message    条件不满足时的错误信息
     */
    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }

    /**
     * 已还原的一张独立地图
     *
     * @param levelKey        关卡标识
     * @param cards           牌面数据
     * @param lightningConfig 闪电牌配置
     */
    public record DecodedMap(int levelKey, List<GameCard> cards, LightningConfig lightningConfig) {

        /**
         * 创建不可变的地图解析结果
         */
        public DecodedMap {
            cards = List.copyOf(cards);
        }
    }

    /**
     * 表示地图协议中的可变中间牌数据
     */
    private static final class MapCard {
        private final String id;
        private final int layer;
        private final int x;
        private final int y;
        private int type;
        private final int moldType;
        private final int metaType;
        private final int metaData;

        /**
         * 创建地图中间牌数据
         *
         * @param id       牌标识
         * @param layer    图层编号
         * @param x        横坐标
         * @param y        纵坐标
         * @param type     牌型编号
         * @param moldType 模具类型
         * @param metaType 特殊类型
         * @param metaData 特殊数据
         */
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

    /**
     * 复现游戏客户端使用的 XorShift 随机数状态
     */
    private static final class XorShift {
        private int s0u;
        private int s0l;
        private int s1u;
        private int s1l;

        /**
         * 使用地图种子初始化随机数状态
         *
         * @param seed 地图种子
         */
        private XorShift(int[] seed) {
            s0u = seed[0];
            s0l = seed[1];
            s1u = seed[2];
            s1l = seed[3];
            // 与客户端保持一致, 洗牌前先推进一次随机状态
            nextDouble();
        }

        /**
         * 推进随机数状态并生成随机小数
         *
         * @return 取值范围为 0 到 1 的随机小数
         */
        private double nextDouble() {
            long lowSum = Integer.toUnsignedLong(s1l) + Integer.toUnsignedLong(s0l);
            long carry = lowSum >>> 32;
            long high = (Integer.toUnsignedLong(s1u) + Integer.toUnsignedLong(s0u) + carry) & UNSIGNED_INT_MASK;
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
