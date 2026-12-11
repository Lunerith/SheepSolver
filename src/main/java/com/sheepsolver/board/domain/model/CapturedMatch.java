package com.sheepsolver.board.domain.model;

import com.sheepsolver.board.domain.enums.MatchMode;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 表示一次完整还原成功的牌局
 *
 * @param id          牌局唯一标识
 * @param capturedAt  牌局捕获时间
 * @param mode        牌局模式
 * @param levels      牌局包含的全部关卡
 *
 * @author Lunerith
 * @since 1.0.0
 */
public record CapturedMatch(String id, Instant capturedAt, MatchMode mode, List<GameLevel> levels) {

    /** 创建并校验完整牌局对象 */
    public CapturedMatch {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("牌局 ID 不能为空");
        if (capturedAt == null) throw new IllegalArgumentException("牌局捕获时间不能为空");
        if (mode == null) throw new IllegalArgumentException("牌局模式不能为空");
        if (levels == null || levels.isEmpty()) throw new IllegalArgumentException("牌局至少需要一个关卡");

        Set<Integer> levelIndexes = new HashSet<>();

        for (GameLevel level : levels) {
            if (level == null) throw new IllegalArgumentException("牌局不能包含空关卡");
            if (!levelIndexes.add(level.levelIndex())) throw new IllegalArgumentException("牌局中存在重复的关卡索引：" + level.levelIndex());
        }
        levels = List.copyOf(levels);
    }
}
