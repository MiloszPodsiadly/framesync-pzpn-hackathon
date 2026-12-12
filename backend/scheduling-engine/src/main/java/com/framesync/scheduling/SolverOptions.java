package com.framesync.scheduling;

import java.time.Duration;
import java.util.Objects;

public record SolverOptions(
    Duration maxSolveTime, int workerCount, int randomSeed, boolean shortBreakPortfolio) {
  public SolverOptions(Duration maxSolveTime, int workerCount, int randomSeed) {
    this(maxSolveTime, workerCount, randomSeed, false);
  }

  public SolverOptions {
    Objects.requireNonNull(maxSolveTime, "maxSolveTime");
    if (maxSolveTime.isZero() || maxSolveTime.isNegative()) {
      throw new IllegalArgumentException("Solver time limit must be positive");
    }
    if (workerCount < 1) {
      throw new IllegalArgumentException("Solver worker count must be positive");
    }
    if (randomSeed < 0) {
      throw new IllegalArgumentException("Solver random seed must be non-negative");
    }
  }

  public static SolverOptions demoDefaults() {
    return new SolverOptions(Duration.ofSeconds(10), 4, 2027);
  }
}
