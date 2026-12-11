package com.framesync.domain;

import com.framesync.domain.Ids.TeamId;
import java.util.Objects;
import java.util.Optional;

/** A required unordered pair and round, optionally fixing which team hosts. */
public record TelevisionPick(
    TeamId firstTeamId, TeamId secondTeamId, int roundNumber, Optional<TeamId> homeTeamId) {
  public TelevisionPick {
    Objects.requireNonNull(firstTeamId, "firstTeamId");
    Objects.requireNonNull(secondTeamId, "secondTeamId");
    Objects.requireNonNull(homeTeamId, "homeTeamId");
    if (firstTeamId.equals(secondTeamId)) {
      throw new IllegalArgumentException("A television pick must contain two different teams");
    }
    if (roundNumber < 1) {
      throw new IllegalArgumentException("Television pick round numbers start at one");
    }
    if (homeTeamId.isPresent()
        && !homeTeamId.get().equals(firstTeamId)
        && !homeTeamId.get().equals(secondTeamId)) {
      throw new IllegalArgumentException("The selected home team must belong to the picked pair");
    }
  }

  public static TelevisionPick unoriented(TeamId first, TeamId second, int roundNumber) {
    return new TelevisionPick(first, second, roundNumber, Optional.empty());
  }

  public static TelevisionPick oriented(
      TeamId first, TeamId second, int roundNumber, TeamId homeTeamId) {
    return new TelevisionPick(first, second, roundNumber, Optional.of(homeTeamId));
  }
}
