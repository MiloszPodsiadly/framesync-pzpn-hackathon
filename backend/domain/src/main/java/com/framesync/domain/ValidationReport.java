package com.framesync.domain;

import com.framesync.domain.Ids.TeamId;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

public record ValidationReport(
    List<ValidationViolation> violations,
    int scheduledMatchCount,
    Map<TeamId, TeamMatchCount> teamMatchCounts) {
  public ValidationReport {
    Objects.requireNonNull(violations, "violations");
    Objects.requireNonNull(teamMatchCounts, "teamMatchCounts");
    violations = List.copyOf(violations);
    if (scheduledMatchCount < 0) {
      throw new IllegalArgumentException("Scheduled match count cannot be negative");
    }
    TreeMap<TeamId, TeamMatchCount> sortedCounts =
        new TreeMap<>(Comparator.comparing(TeamId::value));
    sortedCounts.putAll(teamMatchCounts);
    teamMatchCounts = Collections.unmodifiableMap(sortedCounts);
  }

  public int violationCount() {
    return violations.size();
  }

  public boolean isValid() {
    return violations.isEmpty();
  }
}
