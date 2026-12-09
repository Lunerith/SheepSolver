package com.sheepsolver.solver;

import com.sheepsolver.board.GameCard;
import java.util.List;

/** 求解路线中的一次手动点击。 */
public record SolutionStep(
        int number,
        GameCard card,
        int trayCountAfterClick,
        boolean clearedTriple,
        List<GameCard> autoClearedCards,
        boolean lightningTriggered,
        int sourceMoveOutSlot,
        int moveOutUsesAfterClick) {

    public SolutionStep {
        autoClearedCards = List.copyOf(autoClearedCards);
        if (sourceMoveOutSlot < 0 || sourceMoveOutSlot > 3) {
            throw new IllegalArgumentException("移出区列号必须在 0 到 3 之间");
        }
        if (moveOutUsesAfterClick < 0 || moveOutUsesAfterClick > 3) {
            throw new IllegalArgumentException("单次点击后移出次数必须在 0 到 3 之间");
        }
    }

    public SolutionStep(int number, GameCard card, int trayCountAfterClick, boolean clearedTriple,
                        List<GameCard> autoClearedCards, boolean lightningTriggered,
                        int sourceMoveOutSlot, boolean moveOutActivatedAfterClick) {
        this(number, card, trayCountAfterClick, clearedTriple, autoClearedCards, lightningTriggered,
                sourceMoveOutSlot, moveOutActivatedAfterClick ? 1 : 0);
    }

    public SolutionStep(int number, GameCard card, int trayCountAfterClick, boolean clearedTriple,
                        List<GameCard> autoClearedCards, boolean lightningTriggered) {
        this(number, card, trayCountAfterClick, clearedTriple, autoClearedCards, lightningTriggered, 0, 0);
    }

    public SolutionStep(int number, GameCard card, int trayCountAfterClick, boolean clearedTriple) {
        this(number, card, trayCountAfterClick, clearedTriple, List.of(), false, 0, 0);
    }

    public boolean moveOutActivatedAfterClick() {
        return moveOutUsesAfterClick > 0;
    }
}
