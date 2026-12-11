package com.framesync.domain;

import java.util.List;
import java.util.Objects;

public record RoundSchedulingResult(
    SolverStatus status,
    RoundSchedulingReason reason,
    List<RoundMatchAssignment> assignments,
    RoundSolverTiming timing,
    List<String> diagnostics) {
  public RoundSchedulingResult {
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(reason, "reason");
    Objects.requireNonNull(assignments, "assignments");
    Objects.requireNonNull(timing, "timing");
    Objects.requireNonNull(diagnostics, "diagnostics");
    assignments = List.copyOf(assignments);
    diagnostics =
        diagnostics.stream().map(value -> DomainRules.requireText(value, "diagnostic")).toList();
    if (status.hasSolution() != !assignments.isEmpty()) {
      throw new IllegalArgumentException("Assignments must be present only for a solution status");
    }
    RoundSchedulingReason expectedReason =
        switch (status) {
          case OPTIMAL, FEASIBLE -> RoundSchedulingReason.SOLUTION_FOUND;
          case INFEASIBLE -> RoundSchedulingReason.COMPLETE_MODEL_INFEASIBLE;
          case UNKNOWN -> RoundSchedulingReason.SEARCH_UNRESOLVED;
          case MODEL_INVALID -> reason;
        };
    if (status != SolverStatus.MODEL_INVALID && reason != expectedReason) {
      throw new IllegalArgumentException("Solver status and structured reason do not match");
    }
    if (status == SolverStatus.MODEL_INVALID
        && reason != RoundSchedulingReason.MODEL_INVALID
        && reason != RoundSchedulingReason.VALIDATION_REJECTED) {
      throw new IllegalArgumentException(
          "MODEL_INVALID needs an implementation or validation reason");
    }
  }
}
