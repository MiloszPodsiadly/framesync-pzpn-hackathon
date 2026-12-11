package com.framesync.domain;

import com.framesync.domain.Ids.CompetitionSeasonId;
import com.framesync.domain.Ids.RoundId;
import java.util.Objects;

public record Round(RoundId id, CompetitionSeasonId competitionSeasonId, int number) {
  public Round {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(competitionSeasonId, "competitionSeasonId");
    if (number < 1) {
      throw new IllegalArgumentException("Round number must be positive");
    }
  }
}
