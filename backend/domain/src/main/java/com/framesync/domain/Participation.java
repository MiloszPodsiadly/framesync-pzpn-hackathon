package com.framesync.domain;

import com.framesync.domain.Ids.CompetitionSeasonId;
import com.framesync.domain.Ids.ParticipationId;
import com.framesync.domain.Ids.TeamId;
import java.util.Objects;

public record Participation(
    ParticipationId id, CompetitionSeasonId competitionSeasonId, TeamId teamId) {
  public Participation {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(competitionSeasonId, "competitionSeasonId");
    Objects.requireNonNull(teamId, "teamId");
  }
}
