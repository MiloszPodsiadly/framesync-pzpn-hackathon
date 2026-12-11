package com.framesync.domain;

import com.framesync.domain.Ids.CompetitionSeasonId;
import com.framesync.domain.Ids.FixtureId;
import com.framesync.domain.Ids.ScheduleId;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public record Schedule(
    ScheduleId id,
    CompetitionSeasonId competitionSeasonId,
    Instant createdAt,
    List<MatchAssignment> assignments,
    SolverStatus solverStatus,
    int candidateCount,
    Duration solverDuration) {
  public Schedule {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(competitionSeasonId, "competitionSeasonId");
    Objects.requireNonNull(createdAt, "createdAt");
    Objects.requireNonNull(assignments, "assignments");
    Objects.requireNonNull(solverStatus, "solverStatus");
    Objects.requireNonNull(solverDuration, "solverDuration");
    assignments = List.copyOf(assignments);
    if (!solverStatus.hasSolution() || candidateCount < 0 || solverDuration.isNegative()) {
      throw new IllegalArgumentException("A saved schedule must contain valid solver metrics");
    }
    if (assignments.isEmpty()) {
      throw new IllegalArgumentException("A saved schedule must contain at least one assignment");
    }
    Set<FixtureId> fixtureIds = new HashSet<>();
    for (MatchAssignment assignment : assignments) {
      Objects.requireNonNull(assignment, "assignment");
      if (!fixtureIds.add(assignment.fixtureId())) {
        throw new IllegalArgumentException("A schedule cannot assign a fixture more than once");
      }
    }
  }
}
