package com.framesync.domain;

import java.time.Duration;
import java.util.Objects;

public record RoundSolverTiming(
    Duration nativeInitialization, Duration modelBuild, Duration search, Duration total) {
  public RoundSolverTiming {
    Objects.requireNonNull(nativeInitialization, "nativeInitialization");
    Objects.requireNonNull(modelBuild, "modelBuild");
    Objects.requireNonNull(search, "search");
    Objects.requireNonNull(total, "total");
    if (nativeInitialization.isNegative()
        || modelBuild.isNegative()
        || search.isNegative()
        || total.isNegative()) {
      throw new IllegalArgumentException("Solver timings cannot be negative");
    }
  }

  public static RoundSolverTiming zero() {
    return new RoundSolverTiming(Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ZERO);
  }
}
