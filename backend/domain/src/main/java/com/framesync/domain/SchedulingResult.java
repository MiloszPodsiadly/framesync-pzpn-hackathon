package com.framesync.domain;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

public record SchedulingResult(
    SolverStatus status,
    List<MatchAssignment> assignments,
    int candidateCount,
    Duration solverDuration,
    List<String> diagnostics) {
  public SchedulingResult {
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(assignments, "assignments");
    Objects.requireNonNull(solverDuration, "solverDuration");
    Objects.requireNonNull(diagnostics, "diagnostics");
    assignments = List.copyOf(assignments);
    diagnostics =
        diagnostics.stream().map(value -> DomainRules.requireText(value, "diagnostic")).toList();
    if (candidateCount < 0 || solverDuration.isNegative()) {
      throw new IllegalArgumentException("Candidate count and solver duration cannot be negative");
    }
    if (status.hasSolution() != !assignments.isEmpty()) {
      throw new IllegalArgumentException(
          "Assignments must be present only for a solver status with a solution");
    }
  }
}
