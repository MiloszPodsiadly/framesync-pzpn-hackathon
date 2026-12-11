package com.framesync.offline;

import java.time.Duration;
import java.util.Objects;

public record OfflineRunSettings(
    Duration totalBudget, Duration maxSearchTime, Duration responseReserve) {
  private static final Duration MAX_RUN_BUDGET = Duration.ofHours(1);

  public OfflineRunSettings {
    Objects.requireNonNull(totalBudget, "totalBudget");
    Objects.requireNonNull(maxSearchTime, "maxSearchTime");
    Objects.requireNonNull(responseReserve, "responseReserve");
    if (totalBudget.isNegative()
        || totalBudget.isZero()
        || maxSearchTime.isNegative()
        || maxSearchTime.isZero()
        || totalBudget.compareTo(MAX_RUN_BUDGET) > 0
        || maxSearchTime.compareTo(MAX_RUN_BUDGET) > 0
        || responseReserve.isNegative()
        || responseReserve.compareTo(totalBudget) >= 0) {
      throw new IllegalArgumentException("Offline run budget values are invalid");
    }
  }
}
