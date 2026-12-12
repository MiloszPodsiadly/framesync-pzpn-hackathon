package com.framesync.domain;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Previous season assignments and the completed prefix that a repair must preserve. */
public record RoundRepairContext(int playedRounds, List<RoundMatchAssignment> previousAssignments) {
  public RoundRepairContext {
    if (playedRounds < 1) {
      throw new IllegalArgumentException("A repair must preserve at least one played round");
    }
    Objects.requireNonNull(previousAssignments, "previousAssignments");
    previousAssignments = List.copyOf(previousAssignments);
    if (previousAssignments.isEmpty()) {
      throw new IllegalArgumentException("A repair needs the previous schedule");
    }
    if (new HashSet<>(previousAssignments).size() != previousAssignments.size()) {
      throw new IllegalArgumentException("Previous assignments must be unique");
    }
  }
}
