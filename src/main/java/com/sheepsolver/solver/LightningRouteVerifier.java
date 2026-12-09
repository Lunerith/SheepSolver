package com.sheepsolver.solver;

import com.sheepsolver.board.GameCard;
import com.sheepsolver.board.LightningConfig;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;

/** 独立重放闪电路线，校验每次点击、自动三消选择和最终牌面。 */
public final class LightningRouteVerifier {

    private static final int CARD_SIZE = 8;
    private static final int MOVE_OUT_USES = Math.max(0,
            Integer.getInteger("sheepsolver.lightning.moveOutUses", 3));

    private LightningRouteVerifier() {}

    public static Result verify(List<GameCard> cards, LightningConfig config, List<SolutionStep> steps) {
        BitSet remaining = new BitSet(cards.size());
        remaining.set(0, cards.size());
        List<List<Integer>> blocks = buildBlocks(cards);
        int[] blockCount = new int[cards.size()];
        for (List<Integer> below : blocks) for (int index : below) blockCount[index]++;
        int[] charge = new int[cards.size()];
        for (int i = 0; i < cards.size(); i++) {
            if (cards.get(i).type() == config.type()) {
                charge[i] = config.initiallyDecayedCardIndices().contains(i) ? 3 : 4;
            }
        }
        int[] seed = config.seed();
        Rng rng = new Rng(seed, 1 + config.poolSize());
        List<Integer> tray = new ArrayList<>();
        List<List<Integer>> moveOut = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        int moveOutUsesRemaining = MOVE_OUT_USES;
        int collected = 0;
        boolean triggered = false;

        for (int stepIndex = 0; stepIndex < steps.size(); stepIndex++) {
            SolutionStep step = steps.get(stepIndex);
            int picked = step.card().index();
            int sourceSlot = step.sourceMoveOutSlot();
            if (picked < 0 || picked >= cards.size()) return fail(stepIndex, "点击牌索引无效");
            if (sourceSlot == 0) {
                if (!remaining.get(picked) || blockCount[picked] > 0) return fail(stepIndex, "点击的牌不在可操作位置");
            } else {
                List<Integer> stack = moveOut.get(sourceSlot - 1);
                if (stack.isEmpty() || stack.get(stack.size() - 1) != picked) {
                    return fail(stepIndex, "移出区点击的牌不是该列最上方牌");
                }
            }
            List<Integer> visible = freeCards(cards, remaining, blockCount);
            if (charge[picked] > 0) {
                collected++;
                charge[picked] = 0;
            }
            for (int index : visible) if (index != picked && charge[index] > 0) charge[index]--;

            if (sourceSlot == 0) remove(picked, remaining, blockCount, blocks);
            else moveOut.get(sourceSlot - 1).remove(moveOut.get(sourceSlot - 1).size() - 1);
            int type = cards.get(picked).type();
            int insertAt = tray.size();
            for (int i = tray.size() - 1; i >= 0; i--) {
                if (cards.get(tray.get(i)).type() == type) {
                    insertAt = i + 1;
                    break;
                }
            }
            tray.add(insertAt, picked);
            long sameType = tray.stream().filter(i -> cards.get(i).type() == type).count();
            boolean clearedTriple = sameType == 3;
            if (clearedTriple) tray.removeIf(i -> cards.get(i).type() == type);
            if (clearedTriple != step.clearedTriple()) return fail(stepIndex, "三消标记与托盘重放不一致");
            boolean triggerNow = !triggered && collected >= config.collectCount();
            int moveOutUses = step.moveOutUsesAfterClick();
            if (triggerNow && moveOutUses > 0) return fail(stepIndex, "闪电触发期间不能使用移出道具");
            if (moveOutUses > moveOutUsesRemaining) return fail(stepIndex, "移出道具使用次数超出剩余次数");
            for (int use = 0; use < moveOutUses; use++) {
                if (tray.isEmpty()) return fail(stepIndex, "托盘已空，不能继续使用移出道具");
                int count = Math.min(3, tray.size());
                for (int i = 0; i < count; i++) moveOut.get(i % 3).add(tray.get(i));
                tray.subList(0, count).clear();
                moveOutUsesRemaining--;
            }
            if (moveOutUses == 0 && !triggerNow && tray.size() >= 7) {
                return fail(stepIndex, "托盘达到失败上限且路线未使用移出道具");
            }

            List<Integer> autoCleared = List.of();
            if (triggerNow) {
                triggered = true;
                collected -= config.collectCount();
                Arrays.fill(charge, 0);
                List<Integer> selected = new ArrayList<>();
                if (tray.isEmpty()) {
                    List<Integer> pool = eligibleCards(cards, remaining);
                    if (!pool.isEmpty()) {
                        int typeIndex = (int) Math.floor(rng.nextDouble() * pool.size());
                        List<Integer> pickedCards = select(cards, remaining, blockCount,
                                cards.get(pool.get(typeIndex)).type(), 3, selected, moveOut, rng);
                        if (pickedCards == null) return fail(stepIndex, "闪电自动三消缺少牌面同类牌（未建模移出区）");
                        selected.addAll(pickedCards);
                    }
                } else {
                    for (int i = 0; i < tray.size();) {
                        int groupType = cards.get(tray.get(i)).type();
                        int end = i + 1;
                        while (end < tray.size() && cards.get(tray.get(end)).type() == groupType) end++;
                        List<Integer> pickedCards = select(cards, remaining, blockCount,
                                groupType, 3 - (end - i), selected, moveOut, rng);
                        if (pickedCards == null) return fail(stepIndex, "闪电自动三消缺少牌面同类牌（未建模移出区）");
                        selected.addAll(pickedCards);
                        i = end;
                    }
                }
                for (int index : selected) {
                    if (remaining.get(index)) remove(index, remaining, blockCount, blocks);
                    else removeFromMoveOut(index, moveOut);
                }
                autoCleared = List.copyOf(selected);
                tray.clear();
            }
            if (triggerNow != step.lightningTriggered()) return fail(stepIndex, "闪电触发标记不一致");
            if (!autoCleared.equals(step.autoClearedCards().stream().map(GameCard::index).toList())) {
                return fail(stepIndex, "自动消除牌与随机重放结果不一致");
            }
            if (step.trayCountAfterClick() != tray.size()) return fail(stepIndex, "托盘数量与步骤记录不一致");
        }

        int moveOutCount = moveOut.stream().mapToInt(List::size).sum();
        if (!remaining.isEmpty() || !tray.isEmpty() || moveOutCount > 0) {
            return new Result(false, "路线结束时仍有牌面 " + remaining.cardinality() + " 张、托盘 "
                    + tray.size() + " 张、移出区 " + moveOutCount + " 张");
        }
        return new Result(true, "独立重放通过；闪电触发=" + triggered);
    }

    private static List<Integer> select(List<GameCard> cards, BitSet remaining, int[] blockCount,
                                        int type, int count, List<Integer> alreadySelected,
                                        List<List<Integer>> moveOut, Rng rng) {
        List<Integer> candidates = eligibleCards(cards, remaining).stream()
                .filter(index -> cards.get(index).type() == type && !alreadySelected.contains(index)).toList();
        if (candidates.size() >= count) {
            List<Integer> shuffled = new ArrayList<>(candidates);
            for (int i = shuffled.size() - 1, n = 0; i >= 0 && n < count; i--, n++) {
                int j = (int) Math.floor(rng.nextDouble() * (i + 1));
                int tmp = shuffled.get(i);
                shuffled.set(i, shuffled.get(j));
                shuffled.set(j, tmp);
            }
            return List.copyOf(shuffled.subList(shuffled.size() - count, shuffled.size()));
        }
        List<Integer> selected = new ArrayList<>(candidates);
        int needed = count - selected.size();
        for (List<Integer> stack : moveOut) {
            for (int index : stack) {
                if (needed == 0) break;
                if (cards.get(index).type() == type && !alreadySelected.contains(index)) {
                    selected.add(index);
                    needed--;
                }
            }
            if (needed == 0) break;
        }
        return needed == 0 ? List.copyOf(selected) : null;
    }

    private static List<Integer> eligibleCards(List<GameCard> cards, BitSet remaining) {
        List<Integer> result = new ArrayList<>();
        for (int i = remaining.nextSetBit(0); i >= 0; i = remaining.nextSetBit(i + 1)) {
            int metaType = cards.get(i).metaType();
            if (metaType == 0 || metaType == 1 || metaType == 3) result.add(i);
        }
        result.sort(Comparator.comparingInt((Integer i) -> cards.get(i).layer())
                .thenComparingInt(i -> cards.get(i).y()).thenComparingInt(i -> cards.get(i).x()));
        return result;
    }

    private static List<Integer> freeCards(List<GameCard> cards, BitSet remaining, int[] blockCount) {
        List<Integer> free = new ArrayList<>();
        for (int i = remaining.nextSetBit(0); i >= 0; i = remaining.nextSetBit(i + 1)) {
            if (blockCount[i] == 0) free.add(i);
        }
        free.sort(Comparator.comparingInt((Integer i) -> cards.get(i).layer())
                .thenComparingInt(i -> cards.get(i).y()).thenComparingInt(i -> cards.get(i).x()));
        return free;
    }

    private static List<List<Integer>> buildBlocks(List<GameCard> cards) {
        List<List<Integer>> blocks = new ArrayList<>(cards.size());
        for (int i = 0; i < cards.size(); i++) blocks.add(new ArrayList<>());
        for (int top = 0; top < cards.size(); top++) {
            GameCard upper = cards.get(top);
            for (int below = 0; below < cards.size(); below++) {
                GameCard lower = cards.get(below);
                if (upper.layer() > lower.layer()
                        && Math.abs(upper.x() - lower.x()) < CARD_SIZE
                        && Math.abs(upper.y() - lower.y()) < CARD_SIZE) blocks.get(top).add(below);
            }
        }
        return blocks;
    }

    private static void remove(int index, BitSet remaining, int[] blockCount, List<List<Integer>> blocks) {
        if (!remaining.get(index)) return;
        remaining.clear(index);
        for (int below : blocks.get(index)) blockCount[below]--;
    }

    private static void removeFromMoveOut(int index, List<List<Integer>> moveOut) {
        for (List<Integer> stack : moveOut) {
            if (stack.remove(Integer.valueOf(index))) return;
        }
    }

    private static Result fail(int stepIndex, String message) {
        return new Result(false, "第 " + (stepIndex + 1) + " 步：" + message);
    }

    public record Result(boolean valid, String message) {}

    private static final class Rng {
        private int s0u, s0l, s1u, s1l;

        private Rng(int[] seed, int skip) {
            s0u = seed[0]; s0l = seed[1]; s1u = seed[2]; s1l = seed[3];
            for (int i = 0; i < skip; i++) nextDouble();
        }

        private double nextDouble() {
            long lowSum = Integer.toUnsignedLong(s1l) + Integer.toUnsignedLong(s0l);
            long high = (Integer.toUnsignedLong(s1u) + Integer.toUnsignedLong(s0u) + (lowSum >>> 32)) & 0xffff_ffffL;
            long low = lowSum & 0xffff_ffffL;
            int old0u = s0u, old0l = s0l, old1u = s1u, old1l = s1l;
            s0u = old1u; s0l = old1l;
            int e = ((old0u << 23) | ((old0l & 0xffff_fe00) >>> 9)) ^ old0u;
            int t = (old0l << 23) ^ old0l;
            int r = (e ^ old1u) ^ (e >>> 18) ^ (old1u >>> 5);
            int c = (t ^ old1l) ^ ((t >>> 18) | ((0x3ffff & e) << 14))
                    ^ ((old1l >>> 5) | ((0x1f & old1u) << 27));
            s1u = r; s1l = c;
            return 2.3283064365386963e-10 * high + 2.220446049250313e-16 * (low >>> 12);
        }
    }
}
