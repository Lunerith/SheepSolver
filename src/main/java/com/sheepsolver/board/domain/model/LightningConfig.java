package com.sheepsolver.board.domain.model;

import java.util.Set;

import static com.sheepsolver.board.domain.constants.BoardConstants.MAP_SEED_COMPONENT_COUNT;

/**
 * 表示牌局中的闪电牌规则及其还原状态
 *
 * @param type                          闪电牌型编号
 * @param collectCount                  触发闪电效果所需的收集数量
 * @param seed                          还原牌面所使用的随机种子
 * @param poolSize                      牌型池中的牌数量
 * @param initiallyDecayedCardIndices   初始状态已经掉电的牌索引
 *
 * @author Lunerith
 * @since 1.0.0
 */
public record LightningConfig(
        int type,
        int collectCount,
        int[] seed,
        int poolSize,
        Set<Integer> initiallyDecayedCardIndices) {

    /**
     * 创建没有初始掉电牌的闪电牌配置
     *
     * @param type         闪电牌型编号
     * @param collectCount 触发闪电效果所需的收集数量
     * @param seed         还原牌面所使用的随机种子
     * @param poolSize     牌型池中的牌数量
     */
    public LightningConfig(int type, int collectCount, int[] seed, int poolSize) {
        this(type, collectCount, seed, poolSize, Set.of());
    }

    /** 创建并校验闪电牌配置 */
    public LightningConfig {
        if (type < 0) throw new IllegalArgumentException("闪电牌型不能小于 0");
        if (collectCount <= 0) throw new IllegalArgumentException("闪电收集数量必须大于 0");
        if (seed == null || seed.length != MAP_SEED_COMPONENT_COUNT) throw new IllegalArgumentException("随机种子必须包含 4 个整数");
        if (poolSize < 0) throw new IllegalArgumentException("牌型池大小不能小于 0");

        seed = seed.clone();

        if (initiallyDecayedCardIndices == null) initiallyDecayedCardIndices = Set.of();
        else {
            if (initiallyDecayedCardIndices.stream().anyMatch(index -> index == null || index < 0)) throw new IllegalArgumentException("初始掉电牌索引不能小于 0");
            initiallyDecayedCardIndices = Set.copyOf(initiallyDecayedCardIndices);
        }
    }

    /**
     * 返回随机种子的副本
     *
     * @return 随机种子副本
     */
    @Override
    public int[] seed() { return seed.clone(); }

    /**
     * 创建带有初始掉电牌的新配置
     *
     * @param cardIndices 初始掉电牌索引
     * @return 更新后的闪电牌配置
     */
    public LightningConfig withInitiallyDecayedCards(Set<Integer> cardIndices) {
        return new LightningConfig(
                type,
                collectCount,
                seed,
                poolSize,
                cardIndices
        );
    }
}
