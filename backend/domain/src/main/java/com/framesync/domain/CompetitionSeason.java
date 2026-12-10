package com.framesync.domain;

import com.framesync.domain.Ids.CompetitionId;
import com.framesync.domain.Ids.CompetitionSeasonId;
import com.framesync.domain.Ids.SeasonId;
import java.util.Objects;

public record CompetitionSeason(
    CompetitionSeasonId id, CompetitionId competitionId, SeasonId seasonId) {
  public CompetitionSeason {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(competitionId, "competitionId");
    Objects.requireNonNull(seasonId, "seasonId");
  }
}
