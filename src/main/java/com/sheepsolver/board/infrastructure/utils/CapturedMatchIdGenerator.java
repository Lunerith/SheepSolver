package com.sheepsolver.board.infrastructure.utils;

import com.sheepsolver.board.domain.enums.MatchMode;
import lombok.experimental.UtilityClass;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

/**
 * 生成还原牌局的稳定标识
 *
 * @author Lunerith
 * @since 1.0.0
 */
@UtilityClass
public class CapturedMatchIdGenerator {

    private static final int ID_LENGTH = 12;
    private static final String DIGEST_ALGORITHM = "SHA-256";

    /**
     * 根据普通关卡解压后的正文生成牌局标识
     *
     * @param decodedMatchData 解压后的牌局正文
     * @return 牌局标识
     */
    public String fromMatchData(String decodedMatchData) {
        return digest(decodedMatchData);
    }

    /**
     * 根据地图和种子生成牌局标识
     *
     * @param mode    牌局模式
     * @param mapMd5  地图标识列表
     * @param mapSeed 地图种子
     * @return 牌局标识
     */
    public String fromSeededMatch(MatchMode mode, List<String> mapMd5, int[] mapSeed) {
        String source = mode.name() + ":" + String.join(",", mapMd5) + ":" + Arrays.toString(mapSeed);
        return digest(source);
    }

    /**
     * 对规范化的牌局来源文本生成短标识
     *
     * @param source 牌局来源文本
     * @return 牌局短标识
     */
    private String digest(String source) {
        try {
            byte[] bytes = source.getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance(DIGEST_ALGORITHM).digest(bytes), 0, ID_LENGTH / 2);
        } catch (NoSuchAlgorithmException exception) { throw new IllegalStateException("当前运行环境不支持 SHA-256", exception); }
    }
}
