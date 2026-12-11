package com.sheepsolver.board.domain.enums;

/**
 * 表示牌面还原会话的处理状态
 *
 * @author Lunerith
 * @since 1.0.0
 */
public enum RestoreState {

    WAITING_SEED,    // 等待地图种子
    WAITING_MAPS,    // 等待静态地图
    RESTORING,       // 正在还原牌面
    READY,           // 牌面还原完成
    FAILED,          // 牌面还原失败
    STALE            // 牌局已经失效
}
