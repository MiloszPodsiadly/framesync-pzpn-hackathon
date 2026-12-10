package com.framesync.domain;

import com.framesync.domain.Ids.TeamId;
import java.util.Objects;

public record TeamMatchCount(TeamId teamId, int homeMatches, int awayMatches) {
  public TeamMatchCount {
    Objects.requireNonNull(teamId, "teamId");
    if (homeMatches < 0 || awayMatches < 0) {
      throw new IllegalArgumentException("Match counts cannot be negative");
    }
  }
}
