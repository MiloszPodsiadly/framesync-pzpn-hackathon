package com.framesync.domain;

import com.framesync.domain.Ids.CompetitionSeasonId;
import com.framesync.domain.Ids.FixtureId;
import com.framesync.domain.Ids.TeamId;
import java.util.Objects;

public record Fixture(
    FixtureId id, CompetitionSeasonId competitionSeasonId, TeamId homeTeamId, TeamId awayTeamId) {
  public Fixture {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(competitionSeasonId, "competitionSeasonId");
    Objects.requireNonNull(homeTeamId, "homeTeamId");
    Objects.requireNonNull(awayTeamId, "awayTeamId");
    if (homeTeamId.equals(awayTeamId)) {
      throw new IllegalArgumentException("A fixture must have different home and away teams");
    }
    String expectedId = stableIdValue(competitionSeasonId, homeTeamId, awayTeamId);
    if (!id.value().equals(expectedId)) {
      throw new IllegalArgumentException(
          "Fixture ID must be stable for its edition and directed team pair");
    }
  }

  public static Fixture withStableId(
      CompetitionSeasonId competitionSeasonId, TeamId homeTeamId, TeamId awayTeamId) {
    Objects.requireNonNull(competitionSeasonId, "competitionSeasonId");
    Objects.requireNonNull(homeTeamId, "homeTeamId");
    Objects.requireNonNull(awayTeamId, "awayTeamId");
    return new Fixture(
        new FixtureId(stableIdValue(competitionSeasonId, homeTeamId, awayTeamId)),
        competitionSeasonId,
        homeTeamId,
        awayTeamId);
  }

  private static String stableIdValue(
      CompetitionSeasonId competitionSeasonId, TeamId homeTeamId, TeamId awayTeamId) {
    return "fixture:"
        + competitionSeasonId.value()
        + ":"
        + homeTeamId.value()
        + ":"
        + awayTeamId.value();
  }
}
