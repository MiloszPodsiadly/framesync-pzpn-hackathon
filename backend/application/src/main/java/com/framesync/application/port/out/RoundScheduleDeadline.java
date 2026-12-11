package com.framesync.application.port.out;

import java.time.Duration;
import java.util.Objects;

/** Monotonic end-to-end deadline shared by adapters, validation, and the solver. */
public record RoundScheduleDeadline(
    long invocationStartedAtNanos, Duration totalBudget, Duration responseReserve) {
  public RoundScheduleDeadline {
    Objects.requireNonNull(totalBudget, "totalBudget");
    Objects.requireNonNull(responseReserve, "responseReserve");
    if (totalBudget.isZero()
        || totalBudget.isNegative()
        || responseReserve.isNegative()
        || responseReserve.compareTo(totalBudget) >= 0) {
      throw new IllegalArgumentException(
          "Total budget must be positive and response reserve must be smaller than the budget");
    }
  }

  public static RoundScheduleDeadline start(Duration totalBudget, Duration responseReserve) {
    return new RoundScheduleDeadline(System.nanoTime(), totalBudget, responseReserve);
  }

  public Duration elapsed() {
    return Duration.ofNanos(Math.max(0, System.nanoTime() - invocationStartedAtNanos));
  }

  public Duration remaining() {
    long remainingNanos = totalBudget.toNanos() - elapsed().toNanos();
    return Duration.ofNanos(Math.max(0, remainingNanos));
  }

  public Duration searchBudget(Duration maximumSearchTime) {
    Objects.requireNonNull(maximumSearchTime, "maximumSearchTime");
    if (maximumSearchTime.isNegative() || maximumSearchTime.isZero()) {
      throw new IllegalArgumentException("Maximum search time must be positive");
    }
    Duration available = remaining().minus(responseReserve);
    if (available.isNegative() || available.isZero()) {
      return Duration.ZERO;
    }
    return available.compareTo(maximumSearchTime) < 0 ? available : maximumSearchTime;
  }

  public boolean isExpired() {
    return remaining().isZero();
  }
}
