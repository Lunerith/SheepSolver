package com.sheepsolver.board.infrastructure.parser;

import com.sheepsolver.board.domain.model.GameCard;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertIterableEquals;

/**
 * 大世界静态地图解码测试
 *
 * @author Lunerith
 * @since 1.0.0
 */
class WorldMapDecoderTest {

    /** 验证每张地图使用相同输入独立还原, 不依赖上一关状态 */
    @Test
    void decodesEachMapIndependently() {
        byte[] map = map();
        int[] seed = {1, 2, 3, 4};

        WorldMapDecoder.DecodedMap first = WorldMapDecoder.decode(map, seed);
        WorldMapDecoder.DecodedMap second = WorldMapDecoder.decode(map, seed);

        assertEquals(first.levelKey(), second.levelKey());
        assertIterableEquals(first.cards(), second.cards());
        assertEquals(List.of(1, 1, 1), first.cards().stream().map(GameCard::type).toList());
    }

    private static byte[] map() {
        var root = new ByteArrayOutputStream();
        root.writeBytes(new byte[]{'.', 'm', 'a', 'p', 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
        field(root, 3, 1);

        var group = new ByteArrayOutputStream();
        bytes(group, 1, "1".getBytes(StandardCharsets.UTF_8));
        field(group, 2, 1);
        bytes(root, 4, group.toByteArray());

        var holder = new ByteArrayOutputStream();
        for (int i = 0; i < 3; i++) {
            var card = new ByteArrayOutputStream();
            bytes(card, 1, ("1-" + (i * 8) + "-0").getBytes(StandardCharsets.UTF_8));
            field(card, 3, i * 8);
            field(card, 4, 0);
            field(card, 5, 1);
            field(card, 6, 1);
            bytes(holder, 1, card.toByteArray());
        }

        var layer = new ByteArrayOutputStream();
        bytes(layer, 1, "1".getBytes(StandardCharsets.UTF_8));
        bytes(layer, 2, holder.toByteArray());
        bytes(root, 5, layer.toByteArray());
        return root.toByteArray();
    }

    private static void field(ByteArrayOutputStream output, int tag, int value) {
        varint(output, tag << 3);
        varint(output, value);
    }

    private static void bytes(ByteArrayOutputStream output, int tag, byte[] value) {
        varint(output, (tag << 3) | 2);
        varint(output, value.length);
        output.writeBytes(value);
    }

    private static void varint(ByteArrayOutputStream output, int value) {
        while (value >= 128) {
            output.write((value & 127) | 128);
            value >>>= 7;
        }
        output.write(value);
    }
}
