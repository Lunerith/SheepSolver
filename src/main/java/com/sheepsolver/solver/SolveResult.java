package com.sheepsolver.solver;

import java.time.Duration;
import java.util.List;

public record SolveResult(
        boolean solved,
        List<SolutionStep> steps,
        long exploredStates,
        Duration elapsed,
        String message) {

    public SolveResult {
        steps = List.copyOf(steps);
    }
}
