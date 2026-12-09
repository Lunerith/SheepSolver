package com.sheepsolver.solver;

import com.sheepsolver.board.GameCard;
import com.sheepsolver.board.GameLevel;
import com.sheepsolver.board.LightningConfig;
import java.time.Duration;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 按三消、7 格托盘和层间遮挡规则搜索点击路线。 */
@Service
@Slf4j
public class GameSolver {

    private static final int TRAY_CAPACITY = 7;
    private static final int MOVE_OUT_BATCH_SIZE = 3;
    /** Default to the three move-out uses confirmed for this play; override when inventory differs. */
    private static final int LIGHTNING_MOVE_OUT_USES = Math.max(0,
            Integer.getInteger("sheepsolver.lightning.moveOutUses", 3));
    private static final long DEFAULT_TIME_LIMIT_NANOS = Duration.ofSeconds(Math.max(3,
            Integer.getInteger("sheepsolver.search.seconds", 30))).toNanos();
    private static final long DEFAULT_NODE_LIMIT = 2_000_000;
    private static final long LIGHTNING_TIME_LIMIT_NANOS = Duration.ofMinutes(10).toNanos();
    private static final long LIGHTNING_NODE_LIMIT = 200_000_000;
    private static final int LIGHTNING_MEMO_LIMIT = Math.max(100_000,
            Integer.getInteger("sheepsolver.lightning.memoLimit", 2_000_000));
    private static final long LIGHTNING_TRIGGER_BRANCH_BUDGET = Math.max(1_000L,
            Long.getLong("sheepsolver.lightning.triggerBranchBudget", 250_000L));

    public SolveResult solve(GameLevel level) {
        long start = System.nanoTime();
        List<GameCard> cards = level.cards();
        if (cards.isEmpty()) return failure(start, 0, "牌局为空");
        if (level.lightningConfig() != null) return solveLightning(level, start);
        List<GameCard> unsupported = cards.stream().filter(card -> card.metaType() != 0).toList();
        if (!unsupported.isEmpty()) {
            return failure(start, 0, "包含尚未建模的特殊牌（metaType 非 0），为避免给出错误路线，已停止求解");
        }
        if (cards.stream().anyMatch(card -> card.type() < 0 || card.type() >= 512)) {
            return failure(start, 0, "牌型编号超出当前求解器支持范围");
        }

        Search search = new Search(cards, start + Duration.ofSeconds(2).toNanos(), DEFAULT_NODE_LIMIT);
        boolean solved = search.dfs(cards.size());
        List<Integer> path = search.path;
        long explored = search.explored;
        boolean reverseUsed = false;
        if (!solved && search.timedOut && !Thread.currentThread().isInterrupted() && System.nanoTime() < start + DEFAULT_TIME_LIMIT_NANOS) {
            log.info("正向搜索达到预算，开始逆向搜索");
            ReverseBeamSearch.Result reverse = ReverseBeamSearch.solve(cards, start + DEFAULT_TIME_LIMIT_NANOS);
            explored += reverse.visited();
            solved = reverse.solved();
            path = reverse.order();
            reverseUsed = true;
        }
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
        if (!solved) {
            String reason = search.timedOut ? "求解超时或达到搜索上限，未找到路线（这不等于证明牌局无解）"
                    : "搜索已穷尽当前规则下的状态，未找到完整路线";
            return new SolveResult(false, List.of(), explored, elapsed, reason);
        }

        List<SolutionStep> steps = new ArrayList<>(path.size());
        int[] tray = new int[512];
        int trayCount = 0;
        for (int stepIndex = 0; stepIndex < path.size(); stepIndex++) {
            GameCard card = cards.get(path.get(stepIndex));
            boolean cleared = ++tray[card.type()] == 3;
            if (cleared) {
                tray[card.type()] = 0;
                trayCount -= 2;
            } else {
                trayCount++;
            }
            steps.add(new SolutionStep(stepIndex + 1, card, trayCount, cleared));
        }
        if (!verify(cards, steps)) {
            return failure(start, explored, "内部路线校验失败，未输出该路线");
        }
        return new SolveResult(true, steps, explored, elapsed, (reverseUsed ? "逆向搜索" : "正向搜索") + "找到并通过规则校验");
    }

    private SolveResult solveLightning(GameLevel level, long start) {
        List<GameCard> cards = level.cards();
        LightningConfig config = level.lightningConfig();
        if (cards.stream().anyMatch(card -> card.type() < 0 || card.type() >= 512)) {
            return failure(start, 0, "牌型编号超出当前求解器支持范围");
        }
        if (cards.stream().anyMatch(card -> card.metaType() > 1)) {
            return failure(start, 0, "牌局包含尚未建模的其他特殊牌，已停止以免给出错误路线");
        }
        LightningSearch search = new LightningSearch(cards, config,
                start + LIGHTNING_TIME_LIMIT_NANOS, LIGHTNING_NODE_LIMIT);
        boolean solved = search.dfs(cards.size());
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
        if (search.timedOut && search.activeTriggerBucket != null) {
            search.activeTriggerBucket.globalTimeouts++;
        }
        log.info("闪电搜索诊断：访问={}，记忆命中={}，记忆淘汰={}，最高收集={}，触发尝试={}（成功={}，失败={}），触发时最少剩余牌={}，飞碟后最少剩余牌={}，最大自动消除={}，移出救援分支={}，移出区取牌分支={}，最深路径={}",
                search.explored, search.memoHits, search.memoEvictions, search.maxCollected,
                search.triggerAttempts, search.triggerSuccesses, search.triggerFailures,
                search.minCardsAtTrigger == Integer.MAX_VALUE ? -1 : search.minCardsAtTrigger,
                search.minCardsAfterTrigger == Integer.MAX_VALUE ? -1 : search.minCardsAfterTrigger,
                search.maxAutoCleared,
                search.moveOutRescueBranches, search.moveOutPickBranches,
                search.maxDepth);
        log.info("闪电触发诊断：seed={}，预算/桶={}，桶数={}，尝试={}，成功={}，飞碟失败={}，触发后访问={}，桶截断={}，完整穷尽={}，求解成功={}，全局超时={}",
                Arrays.toString(config.seed()), LIGHTNING_TRIGGER_BRANCH_BUDGET, search.triggerBuckets.size(),
                search.triggerBuckets.values().stream().mapToLong(stats -> stats.attempts).sum(),
                search.triggerBuckets.values().stream().mapToLong(stats -> stats.triggerSuccesses).sum(),
                search.triggerBuckets.values().stream().mapToLong(stats -> stats.triggerFailures).sum(),
                search.triggerBuckets.values().stream().mapToLong(stats -> stats.postTriggerNodes).sum(),
                search.triggerBuckets.values().stream().mapToLong(stats -> stats.budgetCutoffs).sum(),
                search.triggerBuckets.values().stream().mapToLong(stats -> stats.exhaustedBranches).sum(),
                search.triggerBuckets.values().stream().mapToLong(stats -> stats.winningBranches).sum(),
                search.triggerBuckets.values().stream().mapToLong(stats -> stats.globalTimeouts).sum());
        search.triggerBuckets.values().stream()
                .sorted(Comparator.comparingLong((TriggerBucketStats stats) -> stats.postTriggerNodes).reversed())
                .forEach(stats -> log.info("闪电触发桶：{}", stats.summary()));
        if (!solved) {
            String reason = search.timedOut
                    ? "闪电规则搜索达到 10 分钟/状态上限，未找到路线；这不等于证明牌局无解"
                    : "闪电规则下已穷尽可达状态，当前牌局无完整路线";
            return new SolveResult(false, List.of(), search.explored, elapsed, reason);
        }

        List<SolutionStep> steps = new ArrayList<>(search.path.size());
        for (int i = 0; i < search.path.size(); i++) {
            LightningMove move = search.path.get(i);
            steps.add(new SolutionStep(i + 1, cards.get(move.cardIndex), move.trayCount,
                    move.clearedTriple, move.autoClearedCards.stream().map(cards::get).toList(),
                    move.lightningTriggered, move.sourceMoveOutSlot, move.moveOutUsesAfterClick));
        }
        if (!search.remaining.isEmpty() || !search.tray.isEmpty() || !search.moveOutEmpty()) {
            return failure(start, search.explored, "闪电路线终态校验失败，未输出该路线");
        }
        LightningRouteVerifier.Result verification = LightningRouteVerifier.verify(cards, config, steps);
        if (!verification.valid()) {
            return failure(start, search.explored, "独立闪电重放校验失败：" + verification.message());
        }
        long moveOutUses = search.path.stream().mapToInt(LightningMove::moveOutUsesAfterClick).sum();
        String solvedMessage = moveOutUses > 0
                ? "闪电路线搜索完成并通过终态校验（需要使用移出道具 %d 次）".formatted(moveOutUses)
                : "闪电路线搜索完成并通过终态校验";
        return new SolveResult(true, steps, search.explored, elapsed, solvedMessage);
    }

    private record LightningMove(int cardIndex, int trayCount, boolean clearedTriple,
                                 List<Integer> autoClearedCards, boolean lightningTriggered,
                                 int sourceMoveOutSlot, int moveOutUsesAfterClick) {}

    private record PickCandidate(int cardIndex, int moveOutSlot) {}

    private static final class TriggerBucketKey {
        private final byte[] signature;
        private final int hash;

        private TriggerBucketKey(byte[] signature) {
            this.signature = signature;
            this.hash = Arrays.hashCode(signature);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof TriggerBucketKey key && Arrays.equals(signature, key.signature);
        }

        @Override
        public int hashCode() { return hash; }

        private String signatureHex() { return HexFormat.of().formatHex(signature); }
    }

    private static final class TriggerBucketStats {
        private final int signatureHash;
        private final String exactSignature;
        private final int remainingAtTrigger;
        private final String traySignature;
        private final String moveOutSignature;
        private final int collectedAtTrigger;
        private final String rngSnapshot;
        private long attempts;
        private long triggerSuccesses;
        private long triggerFailures;
        private long postTriggerNodes;
        private long budgetCutoffs;
        private long exhaustedBranches;
        private long winningBranches;
        private long globalTimeouts;
        private int minimumCardsAfterTrigger = Integer.MAX_VALUE;

        private TriggerBucketStats(TriggerBucketKey key, RngSnapshot rng,
                                   int remainingAtTrigger, String traySignature,
                                   String moveOutSignature, int collectedAtTrigger) {
            this.signatureHash = key.hashCode();
            this.exactSignature = key.signatureHex();
            this.remainingAtTrigger = remainingAtTrigger;
            this.traySignature = traySignature;
            this.moveOutSignature = moveOutSignature;
            this.collectedAtTrigger = collectedAtTrigger;
            this.rngSnapshot = "calls=%d state=%08x-%08x-%08x-%08x".formatted(
                    rng.calls(), rng.s0u(), rng.s0l(), rng.s1u(), rng.s1l());
        }

        private String summary() {
            return "sig=%08x/%s left=%d tray=[%s] out={%s} collected=%d rng={%s} attempts=%d trigger=%d/%d post=%d cut=%d exhausted=%d win=%d timeout=%d afterMin=%d"
                    .formatted(signatureHash, exactSignature, remainingAtTrigger, traySignature,
                            moveOutSignature, collectedAtTrigger, rngSnapshot, attempts,
                            triggerSuccesses, triggerFailures, postTriggerNodes, budgetCutoffs,
                            exhaustedBranches, winningBranches, globalTimeouts,
                            minimumCardsAfterTrigger == Integer.MAX_VALUE ? -1 : minimumCardsAfterTrigger);
        }
    }

    /** 大世界闪电状态搜索：顺序托盘、闪电能量和收集计数参与去重。 */
    private static final class LightningSearch {
        private final List<GameCard> cards;
        private final LightningConfig config;
        private final List<List<Integer>> blocks;
        private final int[] blockCount;
        private final int[] freeByType = new int[512];
        private final BitSet remaining;
        private final int[] charge;
        private final int[] lightningIndices;
        private final List<Integer> tray = new ArrayList<>(TRAY_CAPACITY);
        private final List<List<Integer>> moveOut = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        private int moveOutUsesRemaining = LIGHTNING_MOVE_OUT_USES;
        private final Map<LightningStateKey, Boolean> deadStates = new LinkedHashMap<>(1 << 16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<LightningStateKey, Boolean> eldest) {
                boolean remove = size() > LIGHTNING_MEMO_LIMIT;
                if (remove) memoEvictions++;
                return remove;
            }
        };
        private final Map<TriggerBucketKey, TriggerBucketStats> triggerBuckets = new HashMap<>();
        private final List<LightningMove> path = new ArrayList<>();
        private final LightningRng rng;
        private final long deadlineNanos;
        private final long nodeLimit;
        private long explored;
        private long memoHits;
        private long memoEvictions;
        private long triggerAttempts;
        private long triggerSuccesses;
        private long triggerFailures;
        private long moveOutRescueBranches;
        private long moveOutPickBranches;
        private long activeTriggerBucketNodes;
        private int maxCollected;
        private int minCardsAtTrigger = Integer.MAX_VALUE;
        private int minCardsAfterTrigger = Integer.MAX_VALUE;
        private int maxAutoCleared;
        private int maxDepth;
        private int collected;
        private boolean triggered;
        private boolean timedOut;
        private boolean incompleteReturn;
        private TriggerBucketStats activeTriggerBucket;

        private LightningSearch(List<GameCard> cards, LightningConfig config, long deadlineNanos, long nodeLimit) {
            this.cards = cards;
            this.config = config;
            this.deadlineNanos = deadlineNanos;
            this.nodeLimit = nodeLimit;
            this.blocks = buildBlocks(cards);
            this.blockCount = new int[cards.size()];
            this.remaining = new BitSet(cards.size());
            this.charge = new int[cards.size()];
            this.lightningIndices = java.util.stream.IntStream.range(0, cards.size())
                    .filter(i -> cards.get(i).type() == config.type()).toArray();
            for (int i = 0; i < cards.size(); i++) {
                remaining.set(i);
                charge[i] = cards.get(i).type() == config.type()
                        ? (config.initiallyDecayedCardIndices().contains(i) ? 3 : 4) : 0;
                for (int below : blocks.get(i)) blockCount[below]++;
            }
            this.rng = new LightningRng(config.seed(), 1 + config.poolSize());
        }

        private boolean dfs(int cardsRemaining) {
            boolean terminal = remaining.isEmpty() && tray.isEmpty() && moveOutEmpty();
            if (activeTriggerBucket != null) {
                if (!terminal && activeTriggerBucketNodes >= LIGHTNING_TRIGGER_BRANCH_BUDGET) {
                    activeTriggerBucket.budgetCutoffs++;
                    incompleteReturn = true;
                    return false;
                }
                activeTriggerBucketNodes++;
                activeTriggerBucket.postTriggerNodes++;
            }
            if (terminal) return true;
            if (++explored > nodeLimit || (explored & 1023) == 0 && (Thread.currentThread().isInterrupted() || System.nanoTime() > deadlineNanos)) {
                timedOut = true;
                return false;
            }
            if (explored % 5_000_000 == 0) {
                log.info("大世界闪电搜索进度：{} 个状态，记忆表 {} 项，已用 {} 秒",
                        explored, deadStates.size(), Duration.ofNanos(System.nanoTime() - (deadlineNanos - LIGHTNING_TIME_LIMIT_NANOS)).toSeconds());
            }

            LightningStateKey key = stateKey();
            if (deadStates.get(key) != null) {
                memoHits++;
                return false;
            }
            List<Integer> boardCandidates = freeCards();
            List<PickCandidate> candidates = new ArrayList<>();
            for (int index : boardCandidates) candidates.add(new PickCandidate(index, 0));
            for (int slot = 0; slot < moveOut.size(); slot++) {
                List<Integer> stack = moveOut.get(slot);
                if (!stack.isEmpty()) candidates.add(new PickCandidate(stack.get(stack.size() - 1), slot + 1));
            }
            if (candidates.isEmpty()) {
                deadStates.put(key, Boolean.TRUE);
                return false;
            }
            Arrays.fill(freeByType, 0);
            for (int index : boardCandidates) freeByType[cards.get(index).type()]++;
            candidates.sort(Comparator
                    .comparingInt((PickCandidate pick) -> triggerUrgency(pick.cardIndex()))
                    // Gold loses charge on every subsequent pick while visible;
                    // favor collecting a live gold tile before ordinary tray matches.
                    .thenComparingInt(pick -> !triggered && charge[pick.cardIndex()] > 0 ? 0 : 1)
                    .thenComparingInt(pick -> lightningTrayPenalty(pick.cardIndex()))
                    .thenComparingInt(pick -> eta(cards.get(pick.cardIndex()).type(), freeByType, tray))
                    .thenComparing(Comparator.comparingInt((PickCandidate pick) -> freeByType[cards.get(pick.cardIndex()).type()]).reversed())
                    .thenComparing(Comparator.comparingInt((PickCandidate pick) -> blocks.get(pick.cardIndex()).size()).reversed())
                    .thenComparing(Comparator.comparingInt((PickCandidate pick) -> cards.get(pick.cardIndex()).layer()).reversed())
                    .thenComparingInt(PickCandidate::moveOutSlot)
                    .thenComparingInt(PickCandidate::cardIndex));

            boolean incompleteChild = false;
            for (PickCandidate pick : candidates) {
                int index = pick.cardIndex();
                if (pick.moveOutSlot() > 0) moveOutPickBranches++;
                int[] oldCharge = charge.clone();
                List<Integer> oldTray = new ArrayList<>(tray);
                List<List<Integer>> oldMoveOut = copyMoveOut();
                int oldMoveOutUsesRemaining = moveOutUsesRemaining;
                int oldCollected = collected;
                boolean oldTriggered = triggered;
                RngSnapshot oldRng = rng.snapshot();
                List<Integer> removedCards = new ArrayList<>();

                List<Integer> visibleBefore = boardCandidates;
                if (charge[index] > 0) {
                    collected++;
                    charge[index] = 0;
                }
                maxCollected = Math.max(maxCollected, collected);
                for (int visible : visibleBefore) {
                    if (visible != index && charge[visible] > 0) charge[visible]--;
                }

                int type = cards.get(index).type();
                if (pick.moveOutSlot() == 0) {
                    removeFromBoard(index);
                    removedCards.add(index);
                } else {
                    List<Integer> stack = moveOut.get(pick.moveOutSlot() - 1);
                    stack.remove(stack.size() - 1);
                }
                int insertAt = tray.size();
                for (int p = tray.size() - 1; p >= 0; p--) {
                    if (cards.get(tray.get(p)).type() == type) {
                        insertAt = p + 1;
                        break;
                    }
                }
                tray.add(insertAt, index);
                List<Integer> matching = tray.stream().filter(i -> cards.get(i).type() == type).toList();
                boolean clearedTriple = matching.size() == 3;
                if (clearedTriple) tray.removeIf(i -> cards.get(i).type() == type);

                List<Integer> autoCleared = List.of();
                boolean triggeredNow = false;
                TriggerBucketStats triggerBucketForMove = null;
                if (!triggered && collected >= config.collectCount()) {
                    triggerAttempts++;
                    minCardsAtTrigger = Math.min(minCardsAtTrigger, remaining.cardinality());
                    RngSnapshot triggerRng = rng.snapshot();
                    TriggerBucketKey bucketKey = triggerBucketKey(triggerRng);
                    triggerBucketForMove = triggerBuckets.computeIfAbsent(bucketKey,
                            ignored -> new TriggerBucketStats(bucketKey, triggerRng, remaining.cardinality(),
                                    traySignature(), moveOutSignature(), collected));
                    triggerBucketForMove.attempts++;
                    List<Integer> automatic = triggerLightning();
                    if (automatic == null) {
                        triggerFailures++;
                        triggerBucketForMove.triggerFailures++;
                        restore(removedCards, oldCharge, oldTray, oldMoveOut, oldMoveOutUsesRemaining,
                                oldCollected, oldTriggered, oldRng);
                        if (timedOut) return false;
                        continue;
                    }
                    autoCleared = automatic;
                    triggerSuccesses++;
                    triggerBucketForMove.triggerSuccesses++;
                    triggerBucketForMove.minimumCardsAfterTrigger = Math.min(
                            triggerBucketForMove.minimumCardsAfterTrigger, remaining.cardinality());
                    minCardsAfterTrigger = Math.min(minCardsAfterTrigger, remaining.cardinality());
                    maxAutoCleared = Math.max(maxAutoCleared, automatic.size());
                    for (int autoIndex : automatic) {
                        if (!containsMoveOut(oldMoveOut, autoIndex)) removedCards.add(autoIndex);
                    }
                    triggeredNow = true;
                    activeTriggerBucket = triggerBucketForMove;
                    activeTriggerBucketNodes = 0;
                }

                List<Integer> moveOutChoices = new ArrayList<>(LIGHTNING_MOVE_OUT_USES + 1);
                if (triggeredNow) {
                    moveOutChoices.add(0);
                } else {
                    int maximumConsecutiveUses = Math.min(moveOutUsesRemaining, (tray.size() + 2) / 3);
                    int minimumConsecutiveUses = tray.size() >= TRAY_CAPACITY ? 1 : 0;
                    for (int uses = minimumConsecutiveUses; uses <= maximumConsecutiveUses; uses++) {
                        moveOutChoices.add(uses);
                    }
                }
                List<Integer> trayAfterPick = new ArrayList<>(tray);
                List<List<Integer>> moveOutAfterPick = copyMoveOut();
                int moveOutUsesAfterPick = moveOutUsesRemaining;
                boolean incompleteMoveOutChoice = false;
                for (int moveOutUsesAfterClick : moveOutChoices) {
                    for (int use = 0; use < moveOutUsesAfterClick; use++) {
                        activateMoveOut();
                        moveOutUsesRemaining--;
                        moveOutRescueBranches++;
                    }
                    path.add(new LightningMove(index, tray.size(), clearedTriple, autoCleared, triggeredNow,
                            pick.moveOutSlot(), moveOutUsesAfterClick));
                    maxDepth = Math.max(maxDepth, path.size());
                    if (dfs(cardsRemaining - 1)) {
                        if (triggerBucketForMove != null && triggeredNow) triggerBucketForMove.winningBranches++;
                        return true;
                    }
                    path.remove(path.size() - 1);
                    tray.clear();
                    tray.addAll(trayAfterPick);
                    for (int slot = 0; slot < moveOut.size(); slot++) {
                        moveOut.get(slot).clear();
                        moveOut.get(slot).addAll(moveOutAfterPick.get(slot));
                    }
                    moveOutUsesRemaining = moveOutUsesAfterPick;
                    if (timedOut) break;
                    if (incompleteReturn) {
                        incompleteReturn = false;
                        incompleteMoveOutChoice = true;
                        if (triggeredNow) {
                            activeTriggerBucket = null;
                            activeTriggerBucketNodes = 0;
                        } else if (activeTriggerBucket != null) {
                            incompleteReturn = true;
                            break;
                        }
                    } else if (triggeredNow && triggerBucketForMove != null) {
                        triggerBucketForMove.exhaustedBranches++;
                        activeTriggerBucket = null;
                        activeTriggerBucketNodes = 0;
                    }
                }
                restore(removedCards, oldCharge, oldTray, oldMoveOut, oldMoveOutUsesRemaining,
                        oldCollected, oldTriggered, oldRng);
                if (timedOut) return false;
                if (incompleteReturn) {
                    incompleteReturn = false;
                    incompleteChild = true;
                    if (activeTriggerBucket != null) {
                        incompleteReturn = true;
                        return false;
                    }
                }
                if (incompleteMoveOutChoice) {
                    incompleteChild = true;
                }
            }

            if (incompleteChild) {
                incompleteReturn = true;
                return false;
            }
            deadStates.put(key, Boolean.TRUE);
            return false;
        }

        private int triggerUrgency(int index) {
            return !triggered && charge[index] > 0 && collected + 1 >= config.collectCount() ? 0 : 1;
        }

        /** Near the trigger, distinct tray types let the auto-clear complete more triples. */
        private int lightningTrayPenalty(int index) {
            if (triggered || collected < config.collectCount() - 3) return 0;
            int type = cards.get(index).type();
            return tray.stream().anyMatch(card -> cards.get(card).type() == type) ? 1 : 0;
        }

        private List<Integer> triggerLightning() {
            triggered = true;
            collected -= config.collectCount();
            Arrays.fill(charge, 0);
            List<Integer> removed = new ArrayList<>();
            if (tray.isEmpty()) {
                List<Integer> pool = eligibleCards();
                // If the last board card just completed a triple, the client still
                // runs the lightning callback, finds no candidate, and ends it as a no-op.
                if (pool.isEmpty()) return remaining.isEmpty() ? List.of() : null;
                int randomCard = pool.get((int) Math.floor(rng.nextDouble() * pool.size()));
                List<Integer> selected = selectType(cards.get(randomCard).type(), 3, removed);
                if (selected == null) return null;
                removed.addAll(selected);
            } else {
                for (int p = 0; p < tray.size();) {
                    int type = cards.get(tray.get(p)).type();
                    int end = p + 1;
                    while (end < tray.size() && cards.get(tray.get(end)).type() == type) end++;
                    List<Integer> selected = selectType(type, 3 - (end - p), removed);
                    if (selected == null) return null;
                    removed.addAll(selected);
                    p = end;
                }
            }
            for (int index : removed) {
                if (remaining.get(index)) removeFromBoard(index);
                else removeFromMoveOut(index);
            }
            tray.clear();
            return List.copyOf(removed);
        }

        private List<Integer> selectType(int type, int count, List<Integer> alreadySelected) {
            List<Integer> candidates = eligibleCards().stream()
                    .filter(i -> cards.get(i).type() == type && !alreadySelected.contains(i)).toList();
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

        private void activateMoveOut() {
            int count = Math.min(MOVE_OUT_BATCH_SIZE, tray.size());
            for (int i = 0; i < count; i++) moveOut.get(i % 3).add(tray.get(i));
            tray.subList(0, count).clear();
        }

        private void removeFromMoveOut(int index) {
            for (List<Integer> stack : moveOut) {
                if (stack.remove(Integer.valueOf(index))) return;
            }
        }

        private List<List<Integer>> copyMoveOut() {
            return copyMoveOut(moveOut);
        }

        private List<List<Integer>> copyMoveOut(List<List<Integer>> source) {
            List<List<Integer>> copy = new ArrayList<>(source.size());
            for (List<Integer> stack : source) copy.add(new ArrayList<>(stack));
            return copy;
        }

        private boolean containsMoveOut(List<List<Integer>> area, int index) {
            return area.stream().anyMatch(stack -> stack.contains(index));
        }

        private boolean moveOutEmpty() {
            return moveOut.stream().allMatch(List::isEmpty);
        }

        private String traySignature() {
            return tray.stream().map(index -> Integer.toString(cards.get(index).type()))
                    .collect(java.util.stream.Collectors.joining(","));
        }

        private String moveOutSignature() {
            return java.util.stream.IntStream.range(0, moveOut.size())
                    .mapToObj(slot -> (slot + 1) + ":" + moveOut.get(slot))
                    .collect(java.util.stream.Collectors.joining("|"));
        }

        private TriggerBucketKey triggerBucketKey(RngSnapshot snapshot) {
            byte[] state = stateKey().state;
            ByteBuffer packed = ByteBuffer.allocate(state.length + 4 * Integer.BYTES + Long.BYTES);
            packed.put(state).putInt(snapshot.s0u()).putInt(snapshot.s0l())
                    .putInt(snapshot.s1u()).putInt(snapshot.s1l()).putLong(snapshot.calls());
            return new TriggerBucketKey(packed.array());
        }

        /** 客户端 findAlienBlockRandomly 扫描棋盘上全部可收集牌，包括被遮挡的牌。 */
        private List<Integer> eligibleCards() {
            List<Integer> result = new ArrayList<>();
            for (int i = remaining.nextSetBit(0); i >= 0; i = remaining.nextSetBit(i + 1)) {
                int metaType = cards.get(i).metaType();
                if (metaType == 0 || metaType == 1 || metaType == 3) result.add(i);
            }
            result.sort(Comparator.comparingInt((Integer i) -> cards.get(i).layer())
                    .thenComparingInt(i -> cards.get(i).y()).thenComparingInt(i -> cards.get(i).x()));
            return result;
        }

        private List<Integer> freeCards() {
            List<Integer> result = new ArrayList<>();
            for (int i = remaining.nextSetBit(0); i >= 0; i = remaining.nextSetBit(i + 1)) {
                if (blockCount[i] == 0) result.add(i);
            }
            result.sort(Comparator.comparingInt((Integer i) -> cards.get(i).layer())
                    .thenComparingInt(i -> cards.get(i).y()).thenComparingInt(i -> cards.get(i).x()));
            return result;
        }

        private void removeFromBoard(int index) {
            if (!remaining.get(index)) return;
            remaining.clear(index);
            for (int below : blocks.get(index)) blockCount[below]--;
        }

        private void restore(List<Integer> removedCards, int[] oldCharge, List<Integer> oldTray,
                             List<List<Integer>> oldMoveOut, int oldMoveOutUsesRemaining,
                             int oldCollected, boolean oldTriggered, RngSnapshot oldRng) {
            for (int i = removedCards.size() - 1; i >= 0; i--) {
                int index = removedCards.get(i);
                remaining.set(index);
                for (int below : blocks.get(index)) blockCount[below]++;
            }
            System.arraycopy(oldCharge, 0, charge, 0, charge.length);
            tray.clear();
            tray.addAll(oldTray);
            for (int slot = 0; slot < moveOut.size(); slot++) {
                moveOut.get(slot).clear();
                moveOut.get(slot).addAll(oldMoveOut.get(slot));
            }
            moveOutUsesRemaining = oldMoveOutUsesRemaining;
            collected = oldCollected;
            triggered = oldTriggered;
            rng.restore(oldRng);
        }

        private int eta(int type, int[] visibleByType, List<Integer> currentTray) {
            long inTray = currentTray.stream().filter(i -> cards.get(i).type() == type).count();
            if (inTray == 2) return 0;
            if (inTray == 1) return visibleByType[type] >= 2 ? 1 : 4;
            if (visibleByType[type] >= 3) return 2;
            if (visibleByType[type] == 2) return 5;
            return 7;
        }

        private LightningStateKey stateKey() {
            // Before the only supported lightning trigger, the RNG cursor is constant.
            // After it, this board has no modeled random events, so the cursor cannot
            // affect future moves; the random result is already represented by remaining.
            long[] words = remaining.toLongArray();
            int moveOutCardCount = moveOut.stream().mapToInt(List::size).sum();
            int size = 1 + words.length * Long.BYTES + 1 + tray.size() * Short.BYTES
                    + 1 + lightningIndices.length + Integer.BYTES + 1
                    + 1 + moveOut.size() + moveOutCardCount * Short.BYTES;
            ByteBuffer packed = ByteBuffer.allocate(size);
            packed.put((byte) words.length);
            for (long word : words) packed.putLong(word);
            packed.put((byte) tray.size());
            for (int index : tray) packed.putShort((short) cards.get(index).type());
            packed.put((byte) lightningIndices.length);
            for (int index : lightningIndices) packed.put((byte) (remaining.get(index) ? charge[index] : 0));
            packed.putInt(collected).put((byte) (triggered ? 1 : 0));
            packed.put((byte) moveOutUsesRemaining);
            for (List<Integer> stack : moveOut) {
                packed.put((byte) stack.size());
                for (int index : stack) packed.putShort((short) index);
            }
            return new LightningStateKey(packed.array());
        }
    }

    private static final class LightningStateKey {
        private final byte[] state;
        private final int hash;

        private LightningStateKey(byte[] state) {
            this.state = state;
            this.hash = Arrays.hashCode(state);
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof LightningStateKey key)) return false;
            return Arrays.equals(state, key.state);
        }

        @Override
        public int hashCode() { return hash; }

    }

    private record RngSnapshot(int s0u, int s0l, int s1u, int s1l, long calls) {}

    private static final class LightningRng {
        private int s0u, s0l, s1u, s1l;
        private long calls;

        private LightningRng(int[] seed, int skip) {
            s0u = seed[0]; s0l = seed[1]; s1u = seed[2]; s1l = seed[3];
            for (int i = 0; i < skip; i++) nextDouble();
        }

        private double nextDouble() {
            calls++;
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

        private RngSnapshot snapshot() { return new RngSnapshot(s0u, s0l, s1u, s1l, calls); }
        private void restore(RngSnapshot state) {
            s0u = state.s0u(); s0l = state.s0l(); s1u = state.s1u(); s1l = state.s1l(); calls = state.calls();
        }
    }

    private static SolveResult failure(long start, long explored, String message) {
        return new SolveResult(false, List.of(), explored, Duration.ofNanos(System.nanoTime() - start), message);
    }

    private static boolean verify(List<GameCard> cards, List<SolutionStep> steps) {
        int[] blockCount = new int[cards.size()];
        List<List<Integer>> blocks = buildBlocks(cards);
        for (List<Integer> belowCards : blocks) {
            for (int below : belowCards) blockCount[below]++;
        }
        BitSet played = new BitSet(cards.size());
        int[] tray = new int[512];
        int trayCount = 0;
        for (SolutionStep step : steps) {
            int index = step.card().index();
            if (index < 0 || index >= cards.size() || played.get(index) || blockCount[index] > 0) return false;
            played.set(index);
            for (int below : blocks.get(index)) blockCount[below]--;
            if (++tray[step.card().type()] == 3) {
                tray[step.card().type()] = 0;
                trayCount -= 2;
            } else {
                trayCount++;
            }
            if (trayCount >= TRAY_CAPACITY) return false;
        }
        return played.cardinality() == cards.size() && trayCount == 0;
    }

    private static List<List<Integer>> buildBlocks(List<GameCard> cards) {
        List<List<Integer>> blocks = new ArrayList<>(cards.size());
        for (int i = 0; i < cards.size(); i++) blocks.add(new ArrayList<>());
        for (int top = 0; top < cards.size(); top++) {
            GameCard upper = cards.get(top);
            for (int below = 0; below < cards.size(); below++) {
                GameCard lower = cards.get(below);
                if (upper.layer() > lower.layer()
                        && Math.abs(upper.x() - lower.x()) < 8
                        && Math.abs(upper.y() - lower.y()) < 8) {
                    blocks.get(top).add(below);
                }
            }
        }
        return blocks;
    }

    private static final class Search {
        private final List<GameCard> cards;
        private final List<List<Integer>> blocks;
        private final int[] blockCount;
        private final int[] typeRemaining = new int[512];
        private final int[] tray = new int[512];
        private final BitSet remaining;
        private final Set<StateKey> deadStates = new HashSet<>();
        private final List<Integer> path = new ArrayList<>();
        private final long deadlineNanos;
        private final long nodeLimit;
        private long explored;
        private int trayCount;
        private boolean timedOut;

        private Search(List<GameCard> cards, long deadlineNanos, long nodeLimit) {
            this.cards = cards;
            this.deadlineNanos = deadlineNanos;
            this.nodeLimit = nodeLimit;
            this.blocks = buildBlocks(cards);
            this.blockCount = new int[cards.size()];
            this.remaining = new BitSet(cards.size());
            for (int i = 0; i < cards.size(); i++) {
                remaining.set(i);
                typeRemaining[cards.get(i).type()]++;
                for (int below : blocks.get(i)) blockCount[below]++;
            }
        }

        private boolean dfs(int cardsRemaining) {
            if (cardsRemaining == 0) return trayCount == 0;
            if (++explored > nodeLimit || (explored & 1023) == 0 && (Thread.currentThread().isInterrupted() || System.nanoTime() > deadlineNanos)) {
                timedOut = true;
                return false;
            }

            StateKey key = new StateKey(remaining.toLongArray(), tray);
            if (deadStates.contains(key)) return false;

            List<Integer> candidates = new ArrayList<>();
            int[] freeByType = new int[512];
            for (int i = remaining.nextSetBit(0); i >= 0; i = remaining.nextSetBit(i + 1)) {
                if (blockCount[i] == 0) {
                    candidates.add(i);
                    freeByType[cards.get(i).type()]++;
                }
            }
            if (candidates.isEmpty()) {
                deadStates.add(key);
                return false;
            }

            candidates.sort(Comparator
                    .comparingInt((Integer i) -> eta(cards.get(i).type(), freeByType))
                    .thenComparing(Comparator.comparingInt((Integer i) -> freeByType[cards.get(i).type()]).reversed())
                    .thenComparing(Comparator.comparingInt((Integer i) -> blocks.get(i).size()).reversed())
                    .thenComparing(Comparator.comparingInt((Integer i) -> cards.get(i).layer()).reversed())
                    .thenComparingInt(Integer::intValue));

            for (int index : candidates) {
                GameCard card = cards.get(index);
                int type = card.type();
                remaining.clear(index);
                typeRemaining[type]--;
                for (int below : blocks.get(index)) blockCount[below]--;
                tray[type]++;
                trayCount++;
                boolean cleared = tray[type] == 3;
                if (cleared) {
                    tray[type] = 0;
                    trayCount -= 3;
                }
                path.add(index);

                if (trayCount < TRAY_CAPACITY && dfs(cardsRemaining - 1)) return true;

                path.remove(path.size() - 1);
                if (cleared) {
                    tray[type] = 3;
                    trayCount += 3;
                }
                tray[type]--;
                trayCount--;
                for (int below : blocks.get(index)) blockCount[below]++;
                typeRemaining[type]++;
                remaining.set(index);
                if (timedOut) return false;
            }

            deadStates.add(key);
            return false;
        }

        private int eta(int type, int[] freeByType) {
            if (tray[type] == 2) return 0;
            if (tray[type] == 1) return freeByType[type] >= 2 ? 1 : 4;
            if (freeByType[type] >= 3) return 2;
            if (freeByType[type] == 2) return 5;
            return 7;
        }
    }

    private static final class StateKey {
        private final long[] remaining;
        private final byte[] trayCounts;
        private final int hash;

        private StateKey(long[] remaining, int[] tray) {
            this.remaining = remaining;
            this.trayCounts = new byte[tray.length];
            for (int i = 0; i < tray.length; i++) trayCounts[i] = (byte) tray[i];
            this.hash = 31 * Arrays.hashCode(remaining) + Arrays.hashCode(trayCounts);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof StateKey key && Arrays.equals(remaining, key.remaining)
                    && Arrays.equals(trayCounts, key.trayCounts);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }
}
