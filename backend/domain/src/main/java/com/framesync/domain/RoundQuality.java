package com.framesync.domain;

import java.util.OptionalInt;

/** Requested soft conditions for a round-only competition. */
public record RoundQuality(
    boolean minimizeBreaks,
    boolean avoidBoundaryBreaks,
    OptionalInt teamBreakLimit,
    boolean balanceLegHalves,
    boolean minimizeChanges) {
  public RoundQuality(
      boolean minimizeBreaks,
      boolean avoidBoundaryBreaks,
      OptionalInt teamBreakLimit,
      boolean balanceLegHalves) {
    this(minimizeBreaks, avoidBoundaryBreaks, teamBreakLimit, balanceLegHalves, false);
  }

  public static RoundQuality none() {
    return new RoundQuality(false, false, OptionalInt.empty(), false, false);
  }

  public boolean active() {
    return minimizeBreaks
        || avoidBoundaryBreaks
        || teamBreakLimit.isPresent()
        || balanceLegHalves
        || minimizeChanges;
  }
}
