package com.framesync.domain;

import java.util.OptionalInt;

/** Requested soft conditions for a round-only competition. */
public record RoundQuality(
    boolean minimizeBreaks,
    boolean avoidBoundaryBreaks,
    OptionalInt teamBreakLimit,
    boolean balanceLegHalves) {
  public static RoundQuality none() {
    return new RoundQuality(false, false, OptionalInt.empty(), false);
  }

  public boolean active() {
    return minimizeBreaks || avoidBoundaryBreaks || teamBreakLimit.isPresent() || balanceLegHalves;
  }
}
