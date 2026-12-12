package com.framesync.scheduling;

import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundRestriction;
import com.framesync.domain.SameRoundHomeConflict;
import com.framesync.domain.TelevisionPick;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Constraint-directed groups of previous matches that a repair model may move. */
final class RepairNeighborhoods {
  private RepairNeighborhoods() {}

  static List<Set<RoundMatchAssignment>> candidates(RoundOnlyProblem problem) {
    var context =
        problem
            .repairContext()
            .orElseThrow(() -> new IllegalArgumentException("Repair neighborhoods need a context"));
    List<RoundMatchAssignment> previous = context.previousAssignments();
    Set<RoundMatchAssignment> direct = new LinkedHashSet<>();
    Set<Integer> eventRounds = new LinkedHashSet<>();
    Set<TeamId> incidentTeams = new LinkedHashSet<>();

    problem
        .televisionPicks()
        .forEach(pick -> addTelevisionEvent(pick, previous, direct, eventRounds, incidentTeams));
    problem
        .sameRoundHomeConflicts()
        .forEach(
            conflict ->
                addSecurityPairEvent(conflict, previous, direct, eventRounds, incidentTeams));
    for (RoundRestriction restriction : problem.restrictions()) {
      switch (restriction) {
        case RoundRestriction.Tv tv ->
            addTelevisionEvent(tv.pick(), previous, direct, eventRounds, incidentTeams);
        case RoundRestriction.SecurityPair pair ->
            addSecurityPairEvent(pair.pair(), previous, direct, eventRounds, incidentTeams);
        case RoundRestriction.HomeWindow window ->
            addHomeWindowEvent(window, previous, direct, eventRounds, incidentTeams);
        case RoundRestriction.ForbiddenMatch forbidden -> {
          for (RoundMatchAssignment match : previous) {
            if (forbidden.rounds().contains(match.roundNumber())
                && matchesPair(match, forbidden.pair().first(), forbidden.pair().second())) {
              mark(match, direct, eventRounds, incidentTeams);
            }
          }
        }
        case RoundRestriction.Separation separation -> {
          for (RoundMatchAssignment first : previous) {
            if (!matchesPair(first, separation.first().first(), separation.first().second())) {
              continue;
            }
            for (RoundMatchAssignment second : previous) {
              if (matchesPair(second, separation.second().first(), separation.second().second())
                  && Math.abs(first.roundNumber() - second.roundNumber())
                      < separation.minimumGap()) {
                mark(first, direct, eventRounds, incidentTeams);
                mark(second, direct, eventRounds, incidentTeams);
              }
            }
          }
        }
        case RoundRestriction.SecurityGroup group -> {
          for (int round : problem.roundNumbers()) {
            List<RoundMatchAssignment> hosts =
                previous.stream()
                    .filter(
                        match ->
                            match.roundNumber() == round
                                && group.teams().contains(match.homeTeamId()))
                    .toList();
            if (hosts.size() > group.maximumHome()) {
              hosts.forEach(match -> mark(match, direct, eventRounds, incidentTeams));
            }
          }
        }
      }
    }

    if (direct.isEmpty()) {
      return List.of();
    }

    Set<RoundMatchAssignment> eventMatches = new LinkedHashSet<>();
    Set<RoundMatchAssignment> adjacentMatches = new LinkedHashSet<>();
    Set<RoundMatchAssignment> expandedRoundMatches = new LinkedHashSet<>();
    Set<RoundMatchAssignment> broadRoundMatches = new LinkedHashSet<>();
    Set<RoundMatchAssignment> teamMatches = new LinkedHashSet<>(direct);
    for (RoundMatchAssignment match : previous) {
      if (eventRounds.contains(match.roundNumber())) {
        eventMatches.add(match);
        teamMatches.add(match);
      }
      if (eventRounds.stream().anyMatch(round -> Math.abs(round - match.roundNumber()) <= 1)) {
        adjacentMatches.add(match);
      }
      if (eventRounds.stream().anyMatch(round -> Math.abs(round - match.roundNumber()) <= 2)) {
        expandedRoundMatches.add(match);
      }
      if (eventRounds.stream().anyMatch(round -> Math.abs(round - match.roundNumber()) <= 3)) {
        broadRoundMatches.add(match);
      }
      if (incidentTeams.contains(match.homeTeamId())
          || incidentTeams.contains(match.awayTeamId())) {
        teamMatches.add(match);
      }
    }
    adjacentMatches.addAll(eventMatches);
    expandedRoundMatches.addAll(adjacentMatches);
    broadRoundMatches.addAll(expandedRoundMatches);

    List<Set<RoundMatchAssignment>> candidates = new ArrayList<>();
    Set<Set<RoundMatchAssignment>> seen = new HashSet<>();
    add(candidates, seen, direct);
    add(candidates, seen, eventMatches);
    add(candidates, seen, adjacentMatches);
    add(candidates, seen, expandedRoundMatches);
    add(candidates, seen, broadRoundMatches);
    add(candidates, seen, teamMatches);
    return List.copyOf(candidates);
  }

  private static void addTelevisionEvent(
      TelevisionPick pick,
      List<RoundMatchAssignment> previous,
      Set<RoundMatchAssignment> direct,
      Set<Integer> eventRounds,
      Set<TeamId> incidentTeams) {
    boolean satisfied =
        previous.stream()
            .anyMatch(
                match ->
                    match.roundNumber() == pick.roundNumber()
                        && matchesPair(match, pick.firstTeamId(), pick.secondTeamId())
                        && pick.homeTeamId().map(match.homeTeamId()::equals).orElse(true));
    if (satisfied) {
      return;
    }
    eventRounds.add(pick.roundNumber());
    incidentTeams.add(pick.firstTeamId());
    incidentTeams.add(pick.secondTeamId());
    for (RoundMatchAssignment match : previous) {
      if (matchesPair(match, pick.firstTeamId(), pick.secondTeamId())) {
        mark(match, direct, eventRounds, incidentTeams);
      }
      if (match.roundNumber() == pick.roundNumber()
          && (pick.firstTeamId().equals(match.homeTeamId())
              || pick.firstTeamId().equals(match.awayTeamId())
              || pick.secondTeamId().equals(match.homeTeamId())
              || pick.secondTeamId().equals(match.awayTeamId()))) {
        mark(match, direct, eventRounds, incidentTeams);
      }
    }
  }

  private static void addHomeWindowEvent(
      RoundRestriction.HomeWindow window,
      List<RoundMatchAssignment> previous,
      Set<RoundMatchAssignment> direct,
      Set<Integer> eventRounds,
      Set<TeamId> incidentTeams) {
    for (int round : window.rounds()) {
      boolean currentlyHome =
          previous.stream()
              .anyMatch(
                  match ->
                      match.roundNumber() == round && match.homeTeamId().equals(window.team()));
      if (currentlyHome == window.required()) {
        continue;
      }
      eventRounds.add(round);
      incidentTeams.add(window.team());
      for (RoundMatchAssignment match : previous) {
        if (match.roundNumber() == round
            && (window.team().equals(match.homeTeamId())
                || window.team().equals(match.awayTeamId()))) {
          mark(match, direct, eventRounds, incidentTeams);
        }
      }
    }
  }

  private static void addSecurityPairEvent(
      SameRoundHomeConflict conflict,
      List<RoundMatchAssignment> previous,
      Set<RoundMatchAssignment> direct,
      Set<Integer> eventRounds,
      Set<TeamId> incidentTeams) {
    for (int round : previous.stream().map(RoundMatchAssignment::roundNumber).distinct().toList()) {
      boolean firstHome =
          previous.stream()
              .anyMatch(
                  match ->
                      match.roundNumber() == round
                          && conflict.firstTeamId().equals(match.homeTeamId()));
      boolean secondHome =
          previous.stream()
              .anyMatch(
                  match ->
                      match.roundNumber() == round
                          && conflict.secondTeamId().equals(match.homeTeamId()));
      if (firstHome && secondHome) {
        for (RoundMatchAssignment match : previous) {
          if (match.roundNumber() == round
              && (conflict.firstTeamId().equals(match.homeTeamId())
                  || conflict.secondTeamId().equals(match.homeTeamId()))) {
            mark(match, direct, eventRounds, incidentTeams);
          }
        }
      }
    }
  }

  private static boolean matchesPair(RoundMatchAssignment match, TeamId first, TeamId second) {
    return (match.homeTeamId().equals(first) && match.awayTeamId().equals(second))
        || (match.homeTeamId().equals(second) && match.awayTeamId().equals(first));
  }

  private static void mark(
      RoundMatchAssignment match,
      Set<RoundMatchAssignment> direct,
      Set<Integer> eventRounds,
      Set<TeamId> incidentTeams) {
    direct.add(match);
    eventRounds.add(match.roundNumber());
    incidentTeams.add(match.homeTeamId());
    incidentTeams.add(match.awayTeamId());
  }

  private static void add(
      List<Set<RoundMatchAssignment>> candidates,
      Set<Set<RoundMatchAssignment>> seen,
      Set<RoundMatchAssignment> candidate) {
    if (!candidate.isEmpty()) {
      Set<RoundMatchAssignment> snapshot = Set.copyOf(candidate);
      if (seen.add(snapshot)) {
        candidates.add(snapshot);
      }
    }
  }
}
