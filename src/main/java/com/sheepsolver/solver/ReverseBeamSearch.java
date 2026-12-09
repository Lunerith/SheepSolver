package com.sheepsolver.solver;

import com.sheepsolver.board.GameCard;
import java.util.*;

/** Bounded reverse beam search for an ordinary board with an initially empty tray.
 * Adapted from sheep-game-solver's solve_map_native.cpp; see THIRD_PARTY_NOTICES. */
final class ReverseBeamSearch {
    private static final int WIDTH = Math.max(1, Integer.getInteger("sheepsolver.reverse.width", 1000));
    private static final int MAX_CARDS = 500;
    record Result(boolean solved, List<Integer> order, long visited) {}
    private record Path(Path previous, int card) {}
    private record State(BitSet remaining, byte[] tray, int occupied, double score, Path path) {}

    static Result solve(List<GameCard> cards, long deadline) {
        long visited = 0;
        for (int attempt = 0; attempt < 8 && System.nanoTime() < deadline && !Thread.currentThread().isInterrupted(); attempt++) {
            Result result = search(cards, deadline, attempt);
            visited += result.visited();
            if (result.solved()) return new Result(true, result.order(), visited);
            if (result.visited() == 0) break;
        }
        return new Result(false, List.of(), visited);
    }

    private static Result search(List<GameCard> cards, long deadline, int attempt) {
        int n = cards.size();
        if (n == 0 || n > MAX_CARDS) return new Result(false, List.of(), 0);
        int[] counts = new int[512];
        for (GameCard c : cards) counts[c.type()]++;
        for (int count : counts) if (count % 3 != 0) return new Result(false, List.of(), 0);
        BitSet[] below = new BitSet[n];
        BitSet[] ancestors = new BitSet[n];
        Integer[] byLayer = new Integer[n];
        for (int i = 0; i < n; i++) {
            byLayer[i] = i;
            below[i] = new BitSet(n);
            GameCard a = cards.get(i);
            for (int j = 0; j < n; j++) {
                GameCard b = cards.get(j);
                if (b.layer() < a.layer() && Math.abs((long)b.x() - a.x()) < 8
                        && Math.abs((long)b.y() - a.y()) < 8) below[i].set(j);
            }
        }
        Arrays.sort(byLayer, Comparator.comparingInt(i -> cards.get(i).layer()));
        for (int i : byLayer) {
            ancestors[i] = (BitSet) below[i].clone();
            for (int j = below[i].nextSetBit(0); j >= 0; j = below[i].nextSetBit(j + 1))
                ancestors[i].or(ancestors[j]);
        }
        long[][] ancestorWords = new long[n][];
        for (int i = 0; i < n; i++) ancestorWords[i] = ancestors[i].toLongArray();
        BitSet all = new BitSet(n);
        all.set(0, n);
        List<State> beam = List.of(new State(all, new byte[512], 0, 0, null));
        Random random = new Random(attempt);
        long visited = 0;
        for (int depth = 0; depth < n; depth++) {
            PriorityQueue<State> best = new PriorityQueue<>(Comparator.comparingDouble(State::score));
            Set<BitSet> seen = new HashSet<>();
            for (State state : beam) {
                if (System.nanoTime() >= deadline || Thread.currentThread().isInterrupted())
                    return new Result(false, List.of(), visited);
                for (int i = state.remaining.nextSetBit(0); i >= 0; i = state.remaining.nextSetBit(i + 1)) {
                    if (below[i].intersects(state.remaining)) continue;
                    int type = cards.get(i).type();
                    int delta = state.tray[type] == 0 ? 2 : -1;
                    if (state.occupied + delta > 6) continue;
                    BitSet remaining = (BitSet) state.remaining.clone();
                    remaining.clear(i);
                    if (!seen.add(remaining)) continue;
                    byte[] tray = state.tray.clone();
                    tray[type] = (byte) ((tray[type] + 2) % 3);
                    double score = score(cards, remaining, tray, state.occupied + delta, ancestorWords);
                    if (attempt != 0) score += random.nextDouble() * 3 - 1.5;
                    visited++;
                    if (best.size() < WIDTH || score > best.peek().score) {
                        best.add(new State(remaining, tray, state.occupied + delta, score, new Path(state.path, i)));
                        if (best.size() > WIDTH) best.poll();
                    }
                }
            }
            if (best.isEmpty()) return new Result(false, List.of(), visited);
            beam = new ArrayList<>(best);
        }
        List<Integer> order = new ArrayList<>(n);
        for (Path p = beam.get(0).path; p != null; p = p.previous) order.add(p.card);
        return new Result(true, order, visited);
    }

    private static double score(List<GameCard> cards, BitSet remaining, byte[] tray, int occupied, long[][] ancestors) {
        int[] costs = new int[512 * 3];
        Arrays.fill(costs, MAX_CARDS + 1);
        long[] words = remaining.toLongArray();
        double obstruction = 0;
        for (int i = remaining.nextSetBit(0); i >= 0; i = remaining.nextSetBit(i + 1)) {
            int cost = 0;
            for (int j = 0; j < Math.min(words.length, ancestors[i].length); j++)
                cost += Long.bitCount(words[j] & ancestors[i][j]);
            obstruction += Math.log1p(cost);
            int a = cards.get(i).type() * 3;
            if (cost < costs[a]) { costs[a+2] = costs[a+1]; costs[a+1] = costs[a]; costs[a] = cost; }
            else if (cost < costs[a+1]) { costs[a+2] = costs[a+1]; costs[a+1] = cost; }
            else if (cost < costs[a+2]) costs[a+2] = cost;
        }
        int held = 0, ready = 0;
        for (int i = 0; i < 512; i++) {
            for (int j = 0; j < tray[i]; j++) held += costs[i*3+j];
            if (costs[i*3+Math.max(0, tray[i] - 1)] == 0) ready++;
        }
        return -obstruction - 2.0 * held - 4.0 * occupied + .5 * ready;
    }
}
