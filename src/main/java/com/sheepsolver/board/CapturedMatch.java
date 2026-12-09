package com.sheepsolver.board;

import java.time.Instant;
import java.util.List;

/** 一次完整 match_data 捕获结果，通常包含连续的两关。 */
public record CapturedMatch(
        String id,
        Instant capturedAt,
        List<GameLevel> levels) {

    public CapturedMatch {
        levels = List.copyOf(levels);
    }
}
