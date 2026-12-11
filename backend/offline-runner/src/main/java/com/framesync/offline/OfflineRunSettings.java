package com.framesync.offline;

import java.time.Duration;
import java.util.Objects;

public record OfflineRunSettings(
    Duration totalBudget, Duration maxSearchTime, Duration responseReserve) {
  private static final Duration DEFAULT_TOTAL_BUDGET = Duration.ofSeconds(60);
  private static final Duration DEFAULT_MAX_SEARCH_TIME = Duration.ofSeconds(45);
  private static final Duration DEFAULT_RESPONSE_RESERVE = Duration.ofSeconds(10);
  private static final Duration MAX_RUN_BUDGET = Duration.ofHours(1);
  private static final Duration MAX_COMPETITION_BUDGET = Duration.ofSeconds(60);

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

  public static OfflineRunSettings localDefaults() {
    return new OfflineRunSettings(
        DEFAULT_TOTAL_BUDGET, DEFAULT_MAX_SEARCH_TIME, DEFAULT_RESPONSE_RESERVE);
  }

  public static OfflineRunSettings competitionCallerBudget(Duration trustedTotalBudget) {
    Objects.requireNonNull(trustedTotalBudget, "trustedTotalBudget");
    if (trustedTotalBudget.isNegative()
        || trustedTotalBudget.isZero()
        || trustedTotalBudget.compareTo(MAX_COMPETITION_BUDGET) > 0) {
      throw new IllegalArgumentException("Competition budget must be between 1ns and 60000ms");
    }
    Duration reserve = min(DEFAULT_RESPONSE_RESERVE, trustedTotalBudget.dividedBy(5));
    Duration searchCap = min(DEFAULT_MAX_SEARCH_TIME, trustedTotalBudget.minus(reserve));
    return new OfflineRunSettings(trustedTotalBudget, searchCap, reserve);
  }

  /** Applies a trusted competition ceiling; request settings can only reduce time available. */
  public OfflineRunSettings restrictedBy(OfflineRunSettings trustedCeiling) {
    Objects.requireNonNull(trustedCeiling, "trustedCeiling");
    Duration effectiveTotal = min(totalBudget, trustedCeiling.totalBudget);
    Duration effectiveReserve = min(trustedCeiling.responseReserve, effectiveTotal.dividedBy(5));
    Duration availableSearch = effectiveTotal.minus(effectiveReserve);
    Duration effectiveSearch =
        min(maxSearchTime, min(trustedCeiling.maxSearchTime, availableSearch));
    return new OfflineRunSettings(effectiveTotal, effectiveSearch, effectiveReserve);
  }

  private static Duration min(Duration left, Duration right) {
    return left.compareTo(right) <= 0 ? left : right;
  }
}
