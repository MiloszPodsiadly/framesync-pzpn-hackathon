package com.framesync.application.validation;

import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundRepairContext;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Independently counts previous match assignments that are absent from a repaired season. */
public final class RoundRepairEvaluator {
  private RoundRepairEvaluator() {}

  public static int changedMatches(
      RoundRepairContext context, List<RoundMatchAssignment> assignments) {
    Set<RoundMatchAssignment> repaired = new HashSet<>(assignments);
    return (int)
        context.previousAssignments().stream()
            .filter(previous -> !repaired.contains(previous))
            .count();
  }

  public static int changedMatches(
      RoundOnlyProblem problem, List<RoundMatchAssignment> assignments) {
    return problem
        .repairContext()
        .map(context -> changedMatches(context, assignments))
        .orElseThrow(() -> new IllegalArgumentException("The problem has no repair context"));
  }
}
