package com.sheepsolver.board;

import java.time.Instant;
import java.util.List;

/** 一次完整 match_data 捕获结果，通常包含连续的两关。 */
public record CapturedMatch(
        String id,
        Instant capturedAt,
        List<GameLevel> levels,
        MatchMode mode,
        long generation) {

    public enum MatchMode {
        DAILY("普通关卡"), WORLD("羊羊大世界"), UNKNOWN("未知模式");
        private final String label;
        MatchMode(String label) { this.label = label; }
        public String label() { return label; }
    }

    public CapturedMatch(String id, Instant capturedAt, List<GameLevel> levels) {
        this(id, capturedAt, levels, MatchMode.UNKNOWN, 0);
    }

    public CapturedMatch {
        levels = List.copyOf(levels);
    }
}
