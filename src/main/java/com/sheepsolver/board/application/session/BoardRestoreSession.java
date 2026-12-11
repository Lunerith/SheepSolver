package com.sheepsolver.board.application.session;

import com.sheepsolver.board.domain.enums.MatchMode;
import com.sheepsolver.board.domain.enums.RestoreState;
import com.sheepsolver.board.domain.utils.MapIdUtils;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.experimental.Accessors;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.sheepsolver.board.domain.constants.BoardConstants.MAP_SEED_COMPONENT_COUNT;

/**
 * 管理一次牌局的异步牌面还原状态
 *
 * @author Lunerith
 * @since 1.0.0
 */
@Getter
@Accessors(fluent = true)
public final class BoardRestoreSession {

    private final MatchMode mode;
    private final long generation;
    private volatile int[] mapSeed;
    private final List<String> mapMd5;
    private volatile RestoreState state;

    @Getter(AccessLevel.NONE) private final Set<String> readyMaps = new HashSet<>();

    /**
     * 创建牌面还原会话
     *
     * @param generation 会话代际
     * @param mode        牌局模式
     * @param mapMd5      地图标识列表
     * @param mapSeed     地图种子
     * @param state       初始状态
     */
    public BoardRestoreSession(long generation, MatchMode mode, List<String> mapMd5, int[] mapSeed, RestoreState state) {
        if (generation < 0) throw new IllegalArgumentException("牌局代际不能小于 0");
        if (mode == null) throw new IllegalArgumentException("牌局模式不能为空");
        if (mapMd5 == null || mapMd5.isEmpty() || mapMd5.stream().anyMatch(value -> value == null || value.isBlank())) {
            throw new IllegalArgumentException("地图标识不能为空");
        }
        List<String> normalizedMapMd5 = mapMd5.stream().map(MapIdUtils::normalize).toList();
        if (new HashSet<>(normalizedMapMd5).size() != normalizedMapMd5.size()) throw new IllegalArgumentException("地图标识不能重复");
        if (state == null) throw new IllegalArgumentException("还原状态不能为空");
        if (state == RestoreState.WAITING_MAPS && !validSeed(mapSeed)) throw new IllegalArgumentException("等待地图时必须提供有效种子");
        if (state == RestoreState.WAITING_SEED && mapSeed != null) throw new IllegalArgumentException("等待种子时不能提前设置种子");

        this.generation = generation;
        this.mode = mode;
        this.mapMd5 = List.copyOf(normalizedMapMd5);
        this.mapSeed = mapSeed == null ? null : mapSeed.clone();
        this.state = state;
    }

    /**
     * 接收额外地图种子并进入等待地图状态
     *
     * @param seed 地图种子
     */
    public synchronized void acceptSeed(int[] seed) {
        if (state != RestoreState.WAITING_SEED) return;
        if (!validSeed(seed)) throw new IllegalArgumentException("地图种子必须包含 4 个有效整数");

        mapSeed = seed.clone();
        state = RestoreState.WAITING_MAPS;
    }

    /**
     * 标记一张地图已经准备完成
     *
     * @param md5 地图标识
     * @return 是否已经准备好全部地图
     */
    public synchronized boolean markMapReady(String md5) {
        if (state != RestoreState.WAITING_MAPS || !mapMd5.contains(md5)) return false;
        readyMaps.add(md5);
        return readyMaps.size() == mapMd5.size();
    }

    /**
     * 尝试进入地图还原状态
     *
     * @return 是否成功进入还原状态
     */
    public synchronized boolean beginRestoring() {
        if (state != RestoreState.WAITING_MAPS || !validSeed(mapSeed) || readyMaps.size() != mapMd5.size()) return false;
        state = RestoreState.RESTORING;
        return true;
    }

    /** 标记牌局已经完整还原 */
    public synchronized void markReady() {
        if (state == RestoreState.RESTORING) state = RestoreState.READY;
    }

    /** 标记牌局还原失败 */
    public synchronized void markFailed() {
        if (state != RestoreState.STALE) state = RestoreState.FAILED;
    }

    /** 标记牌局已经被新会话取代 */
    public synchronized void markStale() {
        state = RestoreState.STALE;
    }

    /**
     * 返回地图种子副本
     *
     * @return 地图种子副本
     */
    public int[] mapSeed() {
        return mapSeed == null ? null : mapSeed.clone();
    }

    /**
     * 判断地图种子是否具有可用的基础结构
     *
     * @param seed 地图种子
     * @return 是否为非全零的四段种子
     */
    private static boolean validSeed(int[] seed) {
        if (seed == null || seed.length != MAP_SEED_COMPONENT_COUNT) return false;
        for (int value : seed) if (value != 0) return true;
        return false;
    }
}
