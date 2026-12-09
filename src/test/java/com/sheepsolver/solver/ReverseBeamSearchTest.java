package com.sheepsolver.solver;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sheepsolver.board.GameCard;
import com.sheepsolver.board.GameLevel;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReverseBeamSearchTest {
    @Test void reverseOrderIsValidForForcedSeventhCardTriple() {
        int[] types = {1,2,3,4,5,1,1,2,2,3,3,4,4,5,5};
        List<GameCard> cards = new ArrayList<>();
        for (int i = 0; i < types.length; i++) cards.add(new GameCard(i, "" + i, 15-i, 0, 0, types[i], 0, 0, 0));
        var result = ReverseBeamSearch.solve(cards, System.nanoTime() + Duration.ofSeconds(5).toNanos());
        assertTrue(result.solved());
        assertEquals(java.util.stream.IntStream.range(0, 15).boxed().toList(), result.order());
        assertTrue(new GameSolver().solve(new GameLevel(2, 0, "", cards)).solved());
    }

    @Test void rejectsIncompleteTypeCounts() {
        var cards = List.of(new GameCard(0, "0", 1, 0, 0, 1, 0, 0, 0));
        assertFalse(ReverseBeamSearch.solve(cards, System.nanoTime() + Duration.ofSeconds(1).toNanos()).solved());
    }

    @Test void solvesWorldFixtureAndReplays() throws Exception {
        int[][] rows = new ObjectMapper().readValue(getClass().getResourceAsStream("/world_255.json"), int[][].class);
        List<GameCard> cards = new ArrayList<>();
        for (int[] row : rows) cards.add(new GameCard(cards.size(), "" + cards.size(), row[3], row[1], row[2], row[0], 0, 0, 0));
        var result = ReverseBeamSearch.solve(cards, System.nanoTime() + Duration.ofSeconds(60).toNanos());
        assertTrue(result.solved(), "reverse search did not find the fixture route");
        var remaining = new java.util.HashSet<Integer>();
        for (int i = 0; i < cards.size(); i++) remaining.add(i);
        int[] tray = new int[512]; int occupied = 0;
        for (int i : result.order()) {
            GameCard c = cards.get(i);
            assertTrue(remaining.remove(i));
            assertTrue(remaining.stream().map(cards::get).noneMatch(u -> u.layer() > c.layer()
                    && Math.abs(u.x()-c.x()) < 8 && Math.abs(u.y()-c.y()) < 8));
            if (++tray[c.type()] == 3) { tray[c.type()] = 0; occupied -= 2; } else occupied++;
            assertTrue(occupied < 7);
        }
        assertTrue(remaining.isEmpty()); assertEquals(0, occupied);
        var integrated = new GameSolver().solve(new GameLevel(2, 0, "", cards));
        assertTrue(integrated.solved(), integrated.message());
        assertEquals(cards.size(), integrated.steps().size());
    }
}
