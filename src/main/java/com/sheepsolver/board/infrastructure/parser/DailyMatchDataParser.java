package com.sheepsolver.board.infrastructure.parser;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sheepsolver.board.domain.enums.MatchMode;
import com.sheepsolver.board.domain.enums.RestoreMethod;
import com.sheepsolver.board.domain.model.CapturedMatch;
import com.sheepsolver.board.domain.model.GameCard;
import com.sheepsolver.board.domain.model.GameLevel;
import com.sheepsolver.board.infrastructure.codec.LzStringCodec;
import com.sheepsolver.board.infrastructure.utils.CapturedMatchIdGenerator;
import com.sheepsolver.common.domain.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 解析普通关卡返回的运行时牌局数据
 *
 * @author Lunerith
 * @since 1.0.0
 */

@Component
@RequiredArgsConstructor
public class DailyMatchDataParser {

    private final ObjectMapper objectMapper;

    /**
     * 解析压缩的 match_data
     *
     * @param compressedMatchData LZ-String UTF-16 压缩正文
     * @param mapMd5              关卡地图标识列表
     * @return 已还原的普通关卡牌局
     */
    public CapturedMatch parse(String compressedMatchData, JsonNode mapMd5) {
        String decoded = LzStringCodec.decompressFromUtf16(compressedMatchData);
        if (decoded == null || decoded.isBlank()) throw new BusinessException("BOARD_MATCH_DATA_DECODE_FAILED", "普通关卡牌局解压失败");

        try {
            JsonNode levelsNode = objectMapper.readTree(decoded);
            if (!levelsNode.isArray() || levelsNode.isEmpty()) throw new BusinessException("BOARD_LEVELS_MISSING", "普通关卡响应中没有关卡数组");

            List<GameLevel> levels = new ArrayList<>();
            for (int levelIndex = 0; levelIndex < levelsNode.size(); levelIndex++) {
                JsonNode levelNode = levelsNode.get(levelIndex);
                JsonNode blockNodes = levelNode.path("gameState").path("allBlockRuntimeData");
                if (!blockNodes.isArray() || blockNodes.isEmpty()) continue;

                List<GameCard> cards = new ArrayList<>(blockNodes.size());
                for (int cardIndex = 0; cardIndex < blockNodes.size(); cardIndex++) {
                    JsonNode block = blockNodes.get(cardIndex);
                    int layer = requiredInt(block, "layerNum");
                    int x = requiredInt(block, "colNum");
                    int y = requiredInt(block, "rowNum");
                    int type = requiredInt(block, "type");
                    cards.add(new GameCard(
                            cardIndex,
                            "%d-%d-%d".formatted(layer, x, y),
                            layer,
                            x,
                            y,
                            type,
                            block.path("moldType").asInt(1),
                            block.path("metaType").asInt(0),
                            block.path("metaData").asInt(0)
                    ));
                }

                String levelMapMd5 = mapMd5 != null && mapMd5.isArray() && levelIndex < mapMd5.size() ? mapMd5.get(levelIndex).asText("") : "";
                levels.add(new GameLevel(
                        levelIndex + 1,
                        levelNode.path("levelKey").asInt(levelIndex + 1),
                        levelMapMd5,
                        RestoreMethod.RUNTIME_MATCH_DATA,
                        cards,
                        null
                ));
            }

            if (levels.isEmpty()) throw new BusinessException("BOARD_CARDS_MISSING", "普通关卡响应中没有可识别的牌面数据");
            String id = CapturedMatchIdGenerator.fromMatchData(decoded);
            return new CapturedMatch(id, Instant.now(), MatchMode.DAILY, levels);
        }
        catch (BusinessException exception) { throw exception; }
        catch (Exception exception) { throw new BusinessException("BOARD_MATCH_DATA_PARSE_FAILED", "解析普通关卡牌局失败", exception); }
    }

    /**
     * 读取牌面节点中的必填整数
     *
     * @param node 牌面节点
     * @param field 字段名称
     * @return 字段整数值
     */
    private int requiredInt(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.canConvertToInt()) throw new BusinessException("BOARD_CARD_FIELD_INVALID", "牌局字段无效：" + field);
        return value.asInt();
    }

}
