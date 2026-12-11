package com.framesync.domain;

import com.framesync.domain.Ids.TeamId;
import java.util.Objects;

/** Two teams in this pair cannot both be assigned as the home team in one round. */
public record SameRoundHomeConflict(TeamId firstTeamId, TeamId secondTeamId) {
  public SameRoundHomeConflict {
    Objects.requireNonNull(firstTeamId, "firstTeamId");
    Objects.requireNonNull(secondTeamId, "secondTeamId");
    if (firstTeamId.equals(secondTeamId)) {
      throw new IllegalArgumentException("A home-conflict pair must contain different teams");
    }
  }
}
