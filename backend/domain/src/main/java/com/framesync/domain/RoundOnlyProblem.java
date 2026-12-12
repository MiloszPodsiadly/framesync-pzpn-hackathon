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
    OptionalInt firstHalfRoundCount,
    boolean allowByes,
    boolean mirrored,
    List<RoundRestriction> restrictions,
    java.util.Optional<RoundRepairContext> repairContext) {
  public RoundOnlyProblem(
      List<TeamId> teamIds,
      List<Integer> roundNumbers,
      RoundRobinFormat format,
      List<TelevisionPick> televisionPicks,
      List<SameRoundHomeConflict> sameRoundHomeConflicts,
      int maximumHomeAwayStreak,
      OptionalInt firstHalfRoundCount,
      boolean allowByes,
      boolean mirrored,
      List<RoundRestriction> restrictions) {
    this(
        teamIds,
        roundNumbers,
        format,
        televisionPicks,
        sameRoundHomeConflicts,
        maximumHomeAwayStreak,
        firstHalfRoundCount,
        allowByes,
        mirrored,
        restrictions,
        java.util.Optional.empty());
  }

  public RoundOnlyProblem(
      List<TeamId> teamIds,
      List<Integer> roundNumbers,
      RoundRobinFormat format,
      List<TelevisionPick> televisionPicks,
      List<SameRoundHomeConflict> sameRoundHomeConflicts,
      int maximumHomeAwayStreak,
      OptionalInt firstHalfRoundCount) {
    this(
        teamIds,
        roundNumbers,
        format,
        televisionPicks,
        sameRoundHomeConflicts,
        maximumHomeAwayStreak,
        firstHalfRoundCount,
        false,
        false,
        List.of(),
        java.util.Optional.empty());
  }

  public int roundsPerLeg() {
    return teamIds.size() - (teamIds.size() % 2 == 0 ? 1 : 0);
  }

  public RoundOnlyProblem {
    Objects.requireNonNull(teamIds, "teamIds");
    Objects.requireNonNull(roundNumbers, "roundNumbers");
    Objects.requireNonNull(format, "format");
    Objects.requireNonNull(televisionPicks, "televisionPicks");
    Objects.requireNonNull(sameRoundHomeConflicts, "sameRoundHomeConflicts");
    Objects.requireNonNull(firstHalfRoundCount, "firstHalfRoundCount");
    Objects.requireNonNull(repairContext, "repairContext");
    teamIds = List.copyOf(teamIds);
    roundNumbers = List.copyOf(roundNumbers);
    televisionPicks = List.copyOf(televisionPicks);
    sameRoundHomeConflicts = List.copyOf(sameRoundHomeConflicts);
    restrictions = List.copyOf(restrictions);

    if (teamIds.size() < 2 || (teamIds.size() % 2 != 0 && !allowByes)) {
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

    int roundsPerLeg = teamIds.size() - (teamIds.size() % 2 == 0 ? 1 : 0);
    int expectedRounds = (format == RoundRobinFormat.SINGLE ? 1 : 2) * roundsPerLeg;
    if (mirrored && format != RoundRobinFormat.DOUBLE) {
      throw new IllegalArgumentException("Mirroring requires two legs");
    }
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
    Set<String> restrictionIds = new HashSet<>();
    for (RoundRestriction restriction : restrictions) {
      if (restriction.id() == null
          || restriction.id().isEmpty()
          || !restrictionIds.add(restriction.id())) {
        throw new IllegalArgumentException("Round restriction IDs must be unique and nonempty");
      }
      List<TeamId> references;
      List<Integer> restrictedRounds = List.of();
      switch (restriction) {
        case RoundRestriction.Tv tv -> {
          references = List.of(tv.pick().firstTeamId(), tv.pick().secondTeamId());
          restrictedRounds = List.of(tv.pick().roundNumber());
        }
        case RoundRestriction.SecurityPair pair ->
            references = List.of(pair.pair().firstTeamId(), pair.pair().secondTeamId());
        case RoundRestriction.HomeWindow window -> {
          references = List.of(window.team());
          restrictedRounds = window.rounds();
        }
        case RoundRestriction.ForbiddenMatch forbidden -> {
          references = List.of(forbidden.pair().first(), forbidden.pair().second());
          restrictedRounds = forbidden.rounds();
        }
        case RoundRestriction.Separation separation -> {
          references =
              List.of(
                  separation.first().first(),
                  separation.first().second(),
                  separation.second().first(),
                  separation.second().second());
          if (separation.minimumGap() < 1) {
            throw new IllegalArgumentException("Minimum separation must be positive");
          }
        }
        case RoundRestriction.SecurityGroup group -> {
          references = group.teams();
          if (references.size() < 3
              || new HashSet<>(references).size() != references.size()
              || group.maximumHome() < 0) {
            throw new IllegalArgumentException("Invalid security group");
          }
        }
      }
      if (!knownTeams.containsAll(references) || !uniqueRounds.containsAll(restrictedRounds)) {
        throw new IllegalArgumentException("Round restriction references an unknown team or round");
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
    repairContext.ifPresent(
        context -> {
          if (context.playedRounds() >= expectedRounds) {
            throw new IllegalArgumentException("A repair must leave at least one unplayed round");
          }
          for (RoundMatchAssignment assignment : context.previousAssignments()) {
            if (!knownTeams.contains(assignment.homeTeamId())
                || !knownTeams.contains(assignment.awayTeamId())
                || !uniqueRounds.contains(assignment.roundNumber())) {
              throw new IllegalArgumentException(
                  "Previous assignments reference an unknown team or round");
            }
          }
        });
  }
}
