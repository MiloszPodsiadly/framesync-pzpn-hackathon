package com.framesync.scheduling;

import java.time.Duration;

/** Limits local repair while preserving an unrestricted continuation of the full search. */
final class BreakRepairProgress {
  private static final Duration MIN_SLICE = Duration.ofMillis(180);
  private static final Duration MAX_REPAIR_TIME = Duration.ofMillis(3200);
  private static final int MAX_ATTEMPTS = 14;
  private static final int MAX_MISSES = 3;

  private int attempts;
  private int misses;

  static Duration localBudget(Duration searchBudget, Duration remaining, boolean hasIncumbent) {
    Duration restart = searchBudget.multipliedBy(2).dividedBy(5);
    Duration repair = remaining.minus(restart);
    if (!hasIncumbent || repair.compareTo(MIN_SLICE) < 0) {
      return Duration.ZERO;
    }
    return min(MAX_REPAIR_TIME, repair);
  }

  Duration nextSlice(Duration remaining) {
    if (attempts >= MAX_ATTEMPTS || misses >= MAX_MISSES || remaining.compareTo(MIN_SLICE) < 0) {
      return Duration.ZERO;
    }
    return min(remaining, Duration.ofMillis(400 + 170L * misses));
  }

  int width() {
    return 4 + 2 * misses;
  }

  boolean firstAttempt() {
    return attempts == 0;
  }

  boolean teamFocused() {
    return attempts % 2 == 1;
  }

  void record(boolean improved) {
    attempts++;
    misses = improved ? 0 : misses + 1;
  }

  private static Duration min(Duration first, Duration second) {
    return first.compareTo(second) <= 0 ? first : second;
  }
}
