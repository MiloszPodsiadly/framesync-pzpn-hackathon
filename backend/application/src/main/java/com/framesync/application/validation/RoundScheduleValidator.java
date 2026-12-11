package com.framesync.application.validation;

import com.framesync.application.port.out.RoundScheduleDeadline;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundRobinFormat;
import com.framesync.domain.SameRoundHomeConflict;
import com.framesync.domain.TelevisionPick;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Recomputes round-robin rules from the input and returned assignments, without solver state. */
public final class RoundScheduleValidator {
  public RoundScheduleValidationReport validate(
      RoundOnlyProblem problem, List<RoundMatchAssignment> assignments) {
    return validate(problem, assignments, null);
  }

  public RoundScheduleValidationReport validate(
      RoundOnlyProblem problem,
      List<RoundMatchAssignment> assignments,
      RoundScheduleDeadline deadline) {
    checkDeadline(deadline);
    List<String> violations = new ArrayList<>();
    Set<TeamId> teams = Set.copyOf(problem.teamIds());
    Set<Integer> rounds = Set.copyOf(problem.roundNumbers());
    Map<Pair, Integer> pairCounts = new HashMap<>();
    Map<DirectedPair, Integer> directedPairCounts = new HashMap<>();
    Map<TeamRound, Integer> teamRoundCounts = new HashMap<>();
    Map<TeamRound, Integer> homeCounts = new HashMap<>();
    Set<AssignmentKey> uniqueAssignments = new HashSet<>();
    int expectedMatches =
        problem.format() == RoundRobinFormat.SINGLE
            ? problem.teamIds().size() * (problem.teamIds().size() - 1) / 2
            : problem.teamIds().size() * (problem.teamIds().size() - 1);
    if (assignments.size() != expectedMatches) {
      violations.add(
          "MATCH_COUNT: expected " + expectedMatches + " matches, found " + assignments.size());
    }

    for (RoundMatchAssignment assignment : assignments) {
      checkDeadline(deadline);
      if (assignment == null) {
        violations.add("ASSIGNMENT_NULL: match assignment is null");
        continue;
      }
      if (!teams.contains(assignment.homeTeamId()) || !teams.contains(assignment.awayTeamId())) {
        violations.add("TEAM_UNKNOWN: assignment references an unknown team");
      }
      if (!rounds.contains(assignment.roundNumber())) {
        violations.add("ROUND_UNKNOWN: assignment references round " + assignment.roundNumber());
        continue;
      }
      AssignmentKey assignmentKey =
          new AssignmentKey(
              assignment.homeTeamId(), assignment.awayTeamId(), assignment.roundNumber());
      if (!uniqueAssignments.add(assignmentKey)) {
        violations.add("ASSIGNMENT_DUPLICATE: directed match is repeated in the same round");
      }
      Pair pair = Pair.of(assignment.homeTeamId(), assignment.awayTeamId());
      int pairCount = pairCounts.merge(pair, 1, Integer::sum);
      if (pairCount > (problem.format() == RoundRobinFormat.SINGLE ? 1 : 2)) {
        violations.add("PAIR_OCCURRENCE: an unordered pair appears too many times");
      }
      DirectedPair directedPair =
          new DirectedPair(assignment.homeTeamId(), assignment.awayTeamId());
      if (directedPairCounts.merge(directedPair, 1, Integer::sum) > 1) {
        violations.add("DIRECTED_PAIR_DUPLICATE: a directed pair appears more than once");
      }
      teamRoundCounts.merge(
          new TeamRound(assignment.homeTeamId(), assignment.roundNumber()), 1, Integer::sum);
      teamRoundCounts.merge(
          new TeamRound(assignment.awayTeamId(), assignment.roundNumber()), 1, Integer::sum);
      homeCounts.merge(
          new TeamRound(assignment.homeTeamId(), assignment.roundNumber()), 1, Integer::sum);
    }

    int pairOccurrences = problem.format() == RoundRobinFormat.SINGLE ? 1 : 2;
    int roundCount = problem.roundNumbers().size();
    for (int first = 0; first < problem.teamIds().size(); first++) {
      checkDeadline(deadline);
      TeamId a = problem.teamIds().get(first);
      for (int second = first + 1; second < problem.teamIds().size(); second++) {
        checkDeadline(deadline);
        TeamId b = problem.teamIds().get(second);
        Pair pair = Pair.of(a, b);
        if (pairCounts.getOrDefault(pair, 0) != pairOccurrences) {
          violations.add(
              "PAIR_SET: pair "
                  + pair.first().value()
                  + "/"
                  + pair.second().value()
                  + " must occur "
                  + pairOccurrences
                  + " times");
        }
        if (problem.format() == RoundRobinFormat.DOUBLE
            && (directedPairCounts.getOrDefault(new DirectedPair(a, b), 0) != 1
                || directedPairCounts.getOrDefault(new DirectedPair(b, a), 0) != 1)) {
          violations.add("DOUBLE_ORIENTATION: each pair must occur once in each home orientation");
        }
        if (problem.firstHalfRoundCount().isPresent()) {
          int boundary = problem.firstHalfRoundCount().getAsInt();
          long firstHalf = 0;
          for (RoundMatchAssignment assignment : assignments) {
            checkDeadline(deadline);
            if (assignment != null
                && rounds.contains(assignment.roundNumber())
                && Pair.of(assignment.homeTeamId(), assignment.awayTeamId()).equals(pair)
                && assignment.roundNumber() <= boundary) {
              firstHalf++;
            }
          }
          if (firstHalf != 1 || pairOccurrences - firstHalf != 1) {
            violations.add(
                "HALF_SEASON: pair must occur once on each side of the configured boundary");
          }
        }
      }
    }
    for (TeamId team : problem.teamIds()) {
      checkDeadline(deadline);
      for (int round = 1; round <= roundCount; round++) {
        checkDeadline(deadline);
        int count = teamRoundCounts.getOrDefault(new TeamRound(team, round), 0);
        if (count != 1) {
          violations.add(
              "TEAM_ROUND: " + team.value() + " must play exactly once in round " + round);
        }
      }
    }

    validateTelevisionPicks(problem.televisionPicks(), assignments, violations, deadline);
    validateHomeConflicts(
        problem.sameRoundHomeConflicts(), problem.roundNumbers(), homeCounts, violations, deadline);
    validateStreaks(problem, assignments, violations, deadline);
    return new RoundScheduleValidationReport(violations);
  }

  private static void validateTelevisionPicks(
      List<TelevisionPick> picks,
      List<RoundMatchAssignment> assignments,
      List<String> violations,
      RoundScheduleDeadline deadline) {
    for (TelevisionPick pick : picks) {
      checkDeadline(deadline);
      boolean satisfied = false;
      for (RoundMatchAssignment assignment : assignments) {
        checkDeadline(deadline);
        if (assignment == null || assignment.roundNumber() != pick.roundNumber()) {
          continue;
        }
        boolean pairMatches =
            Pair.of(assignment.homeTeamId(), assignment.awayTeamId())
                .equals(Pair.of(pick.firstTeamId(), pick.secondTeamId()));
        if (pairMatches && pick.homeTeamId().map(assignment.homeTeamId()::equals).orElse(true)) {
          satisfied = true;
          break;
        }
      }
      if (!satisfied) {
        violations.add("TELEVISION_PICK: required pair/round/orientation is missing");
      }
    }
  }

  private static void validateHomeConflicts(
      List<SameRoundHomeConflict> conflicts,
      List<Integer> roundNumbers,
      Map<TeamRound, Integer> homeCounts,
      List<String> violations,
      RoundScheduleDeadline deadline) {
    for (SameRoundHomeConflict conflict : conflicts) {
      checkDeadline(deadline);
      for (int round : roundNumbers) {
        checkDeadline(deadline);
        if (homeCounts.getOrDefault(new TeamRound(conflict.firstTeamId(), round), 0) > 0
            && homeCounts.getOrDefault(new TeamRound(conflict.secondTeamId(), round), 0) > 0) {
          violations.add("SAME_ROUND_HOME_CONFLICT: both protected teams host in round " + round);
        }
      }
    }
  }

  private static void validateStreaks(
      RoundOnlyProblem problem,
      List<RoundMatchAssignment> assignments,
      List<String> violations,
      RoundScheduleDeadline deadline) {
    int windowLength = problem.maximumHomeAwayStreak() + 1;
    if (windowLength > problem.roundNumbers().size()) {
      return;
    }
    Map<TeamRound, Boolean> homeByTeamRound = new HashMap<>();
    for (RoundMatchAssignment assignment : assignments) {
      checkDeadline(deadline);
      if (assignment != null && problem.roundNumbers().contains(assignment.roundNumber())) {
        homeByTeamRound.put(new TeamRound(assignment.homeTeamId(), assignment.roundNumber()), true);
        homeByTeamRound.putIfAbsent(
            new TeamRound(assignment.awayTeamId(), assignment.roundNumber()), false);
      }
    }
    List<Integer> orderedRounds = problem.roundNumbers().stream().sorted().toList();
    for (TeamId team : problem.teamIds()) {
      checkDeadline(deadline);
      for (int start = 0; start + windowLength <= orderedRounds.size(); start++) {
        checkDeadline(deadline);
        int homeCount = 0;
        boolean completeWindow = true;
        for (int offset = 0; offset < windowLength; offset++) {
          checkDeadline(deadline);
          Boolean home =
              homeByTeamRound.get(new TeamRound(team, orderedRounds.get(start + offset)));
          if (home == null) {
            completeWindow = false;
            break;
          }
          if (home) {
            homeCount++;
          }
        }
        if (completeWindow && (homeCount == 0 || homeCount == windowLength)) {
          violations.add(
              "HOME_AWAY_STREAK: "
                  + team.value()
                  + " exceeds maximum streak "
                  + problem.maximumHomeAwayStreak());
        }
      }
    }
  }

  private static void checkDeadline(RoundScheduleDeadline deadline) {
    if (deadline != null && deadline.isExpired()) {
      throw new RoundScheduleValidationDeadlineExceededException();
    }
  }

  private record Pair(TeamId first, TeamId second) {
    private static Pair of(TeamId left, TeamId right) {
      return left.value().compareTo(right.value()) <= 0
          ? new Pair(left, right)
          : new Pair(right, left);
    }
  }

  private record DirectedPair(TeamId home, TeamId away) {}

  private record TeamRound(TeamId team, int round) {}

  private record AssignmentKey(TeamId home, TeamId away, int round) {}
}
