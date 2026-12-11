package com.framesync.domain;

import com.framesync.domain.Ids.TeamId;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;

/** Round-only round-robin input; it deliberately has no venue, club, or kickoff dependencies. */
public record RoundOnlyProblem(
    List<TeamId> teamIds,
    List<Integer> roundNumbers,
    RoundRobinFormat format,
    List<TelevisionPick> televisionPicks,
    List<SameRoundHomeConflict> sameRoundHomeConflicts,
    int maximumHomeAwayStreak,
    OptionalInt firstHalfRoundCount) {
  public RoundOnlyProblem {
    Objects.requireNonNull(teamIds, "teamIds");
    Objects.requireNonNull(roundNumbers, "roundNumbers");
    Objects.requireNonNull(format, "format");
    Objects.requireNonNull(televisionPicks, "televisionPicks");
    Objects.requireNonNull(sameRoundHomeConflicts, "sameRoundHomeConflicts");
    Objects.requireNonNull(firstHalfRoundCount, "firstHalfRoundCount");
    teamIds = List.copyOf(teamIds);
    roundNumbers = List.copyOf(roundNumbers);
    televisionPicks = List.copyOf(televisionPicks);
    sameRoundHomeConflicts = List.copyOf(sameRoundHomeConflicts);

    if (teamIds.size() < 2 || teamIds.size() % 2 != 0) {
      throw new IllegalArgumentException(
          "Round-robin planning requires an even team count of at least two");
    }
    if (new HashSet<>(teamIds).size() != teamIds.size()) {
      throw new IllegalArgumentException("Team IDs must be unique");
    }
    if (teamIds.stream().anyMatch(Objects::isNull)) {
      throw new IllegalArgumentException("Team IDs cannot contain null");
    }
    if (maximumHomeAwayStreak < 1) {
      throw new IllegalArgumentException("Maximum home/away streak must be positive");
    }

    int expectedRounds = (format == RoundRobinFormat.SINGLE ? 1 : 2) * (teamIds.size() - 1);
    if (roundNumbers.size() != expectedRounds) {
      throw new IllegalArgumentException(
          "Expected " + expectedRounds + " rounds for " + teamIds.size() + " teams in " + format);
    }
    Set<Integer> uniqueRounds = new HashSet<>(roundNumbers);
    if (uniqueRounds.size() != roundNumbers.size()
        || uniqueRounds.stream().anyMatch(number -> number == null || number < 1)) {
      throw new IllegalArgumentException("Round numbers must be unique positive integers");
    }
    for (int number = 1; number <= expectedRounds; number++) {
      if (!uniqueRounds.contains(number)) {
        throw new IllegalArgumentException(
            "Round numbers must be contiguous from one to " + expectedRounds);
      }
    }

    Set<TeamId> knownTeams = Set.copyOf(teamIds);
    for (TelevisionPick pick : televisionPicks) {
      if (!knownTeams.contains(pick.firstTeamId()) || !knownTeams.contains(pick.secondTeamId())) {
        throw new IllegalArgumentException("Television pick references an unknown team");
      }
      if (!uniqueRounds.contains(pick.roundNumber())) {
        throw new IllegalArgumentException("Television pick references an unknown round");
      }
    }
    for (SameRoundHomeConflict conflict : sameRoundHomeConflicts) {
      if (!knownTeams.contains(conflict.firstTeamId())
          || !knownTeams.contains(conflict.secondTeamId())) {
        throw new IllegalArgumentException("Home conflict references an unknown team");
      }
    }
    if (firstHalfRoundCount.isPresent()) {
      int boundary = firstHalfRoundCount.getAsInt();
      if (format != RoundRobinFormat.DOUBLE) {
        throw new IllegalArgumentException(
            "A first/second-half split applies only to double round robin");
      }
      if (boundary < 1 || boundary >= expectedRounds) {
        throw new IllegalArgumentException("First-half round count must split the round list");
      }
    }
  }
}
