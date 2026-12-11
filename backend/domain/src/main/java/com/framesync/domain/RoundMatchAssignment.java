package com.framesync.domain;

import com.framesync.domain.Ids.TeamId;
import java.util.Objects;

public record RoundMatchAssignment(TeamId homeTeamId, TeamId awayTeamId, int roundNumber) {
  public RoundMatchAssignment {
    Objects.requireNonNull(homeTeamId, "homeTeamId");
    Objects.requireNonNull(awayTeamId, "awayTeamId");
    if (homeTeamId.equals(awayTeamId)) {
      throw new IllegalArgumentException("A match must have different home and away teams");
    }
    if (roundNumber < 1) {
      throw new IllegalArgumentException("Round numbers start at one");
    }
  }
}
