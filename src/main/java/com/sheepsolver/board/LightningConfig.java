package com.sheepsolver.board;

import java.util.Set;

/** 大世界地图中的闪电规则及复现自动消除随机序列所需的状态。 */
public record LightningConfig(int type, int collectCount, int[] seed, int poolSize,
                             Set<Integer> initiallyDecayedCardIndices) {

    public LightningConfig(int type, int collectCount, int[] seed, int poolSize) {
        this(type, collectCount, seed, poolSize, Set.of());
    }

    public LightningConfig {
        if (type < 0 || collectCount <= 0 || seed == null || seed.length != 4 || poolSize < 0) {
            throw new IllegalArgumentException("无效的大世界闪电配置");
        }
        seed = seed.clone();
        initiallyDecayedCardIndices = Set.copyOf(initiallyDecayedCardIndices);
    }

    @Override
    public int[] seed() {
        return seed.clone();
    }

    public LightningConfig withInitiallyDecayedCards(Set<Integer> cardIndices) {
        return new LightningConfig(type, collectCount, seed, poolSize, cardIndices);
    }
}
