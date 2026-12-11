package com.sheepsolver.board.domain.model;

import com.sheepsolver.board.domain.enums.MatchMode;
import com.sheepsolver.board.domain.enums.RestoreMethod;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 牌面领域模型约束测试
 *
 * @author Lunerith
 * @since 1.0.0
 */
class BoardModelTest {

    /** 验证运行时牌面路径允许缺少地图标识 */
    @Test
    void runtimeMatchDataAllowsBlankMapMd5() {
        assertDoesNotThrow(() -> new GameLevel(
                1,
                100,
                "",
                RestoreMethod.RUNTIME_MATCH_DATA,
                List.of(card()),
                null
        ));
    }

    /** 验证静态地图路径必须提供合法地图标识 */
    @Test
    void staticMapAndSeedRequiresValidMapMd5() {
        assertThrows(IllegalArgumentException.class, () -> new GameLevel(
                1,
                100,
                "",
                RestoreMethod.STATIC_MAP_AND_SEED,
                List.of(card()),
                null
        ));

        assertThrows(IllegalArgumentException.class, () -> new GameLevel(
                1,
                100,
                "invalid",
                RestoreMethod.STATIC_MAP_AND_SEED,
                List.of(card()),
                null
        ));
    }

    /** 验证完整牌局模型不携带捕获代际字段 */
    @Test
    void capturedMatchContainsOnlyRestoredBoardData() {
        GameLevel level = new GameLevel(
                1,
                100,
                "",
                RestoreMethod.RUNTIME_MATCH_DATA,
                List.of(card()),
                null
        );

        assertDoesNotThrow(() -> new CapturedMatch(
                "match-1",
                Instant.parse("2026-12-11T08:00:00Z"),
                MatchMode.DAILY,
                List.of(level)
        ));
    }

    private static GameCard card() {
        return new GameCard(0, "card-0", 1, 0, 0, 1, 1, 0, 0);
    }
}
