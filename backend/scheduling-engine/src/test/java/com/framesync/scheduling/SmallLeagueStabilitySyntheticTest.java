package com.framesync.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import com.framesync.application.port.out.RoundScheduleDeadline;
import com.framesync.application.validation.RoundScheduleValidator;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundQuality;
import com.framesync.domain.RoundRestriction;
import com.framesync.domain.RoundRobinFormat;
import com.framesync.domain.RoundSchedulingResult;
import com.framesync.domain.SameRoundHomeConflict;
import com.framesync.domain.SolverStatus;
import com.framesync.domain.TelevisionPick;
import com.framesync.domain.testing.RoundOnlyProblemTestFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.OptionalInt;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class SmallLeagueStabilitySyntheticTest {
  private static final Duration SOLVE_BUDGET = Duration.ofSeconds(12);
  private static final Duration EXISTING_PATH_BUDGET = Duration.ofSeconds(20);
  private static final RoundQuality BREAKS_ONLY =
      new RoundQuality(true, false, OptionalInt.empty(), false);

  @BeforeAll
  static void loadNativeLibraries() {
    com.google.ortools.Loader.loadNativeLibraries();
  }

  @Test
  void solvesAndValidatesTwoConstrainedSyntheticSixteenTeamInstances() {
    for (int variant = 0; variant < 2; variant++) {
      List<TeamId> teams =
          new ArrayList<>(RoundOnlyProblemTestFactory.teams("synthetic-" + variant + "-", 16));
      if (variant == 1) {
        Collections.rotate(teams, 5);
      }
      SyntheticCase synthetic = syntheticCase(teams, variant);
      var witnessReport =
          new RoundScheduleValidator().validate(synthetic.problem(), synthetic.witness());
      assertThat(witnessReport.violations()).as("synthetic witness %s", variant).isEmpty();

      SolverOptions options = new SolverOptions(SOLVE_BUDGET, 2, 2027, true);
      RoundSchedulingResult result =
          new CpSatRoundScheduleSolver(options)
              .solveCompetition(
                  synthetic.problem(),
                  new RoundScheduleDeadline(System.nanoTime(), SOLVE_BUDGET, Duration.ZERO),
                  BREAKS_ONLY,
                  false,
                  false,
                  ignored -> {},
                  () -> {},
                  ignored -> {})
              .schedule();

      assertThat(result.status())
          .as("solver result for synthetic instance %s", variant)
          .isIn(SolverStatus.OPTIMAL, SolverStatus.FEASIBLE);
      assertThat(result.assignments()).hasSize(120);
      assertThat(
              new RoundScheduleValidator()
                  .validate(synthetic.problem(), result.assignments())
                  .violations())
          .as("independent validation for synthetic instance %s", variant)
          .isEmpty();
    }
  }

  @Test
  void keepsConstrainedTwentyAndTwentyFourTeamSingleLegsOffTheSmallLeagueProbe() {
    for (int teamCount : List.of(20, 24)) {
      int variant = teamCount == 20 ? 0 : 1;
      List<TeamId> teams =
          new ArrayList<>(
              RoundOnlyProblemTestFactory.teams("synthetic-control-" + teamCount + "-", teamCount));
      if (teamCount == 24) {
        Collections.rotate(teams, 7);
      }
      SyntheticCase synthetic = syntheticCase(teams, variant);
      var witnessReport =
          new RoundScheduleValidator().validate(synthetic.problem(), synthetic.witness());
      assertThat(witnessReport.violations()).as("control witness %s", teamCount).isEmpty();

      SolverOptions options = new SolverOptions(EXISTING_PATH_BUDGET, 2, 2027, true);
      assertThat(SplitSearchBudget.applies(options, synthetic.problem(), BREAKS_ONLY, false))
          .as("small-league policy for %s teams", teamCount)
          .isFalse();
      RoundSchedulingResult result =
          new CpSatRoundScheduleSolver(options)
              .solveCompetition(
                  synthetic.problem(),
                  new RoundScheduleDeadline(System.nanoTime(), EXISTING_PATH_BUDGET, Duration.ZERO),
                  BREAKS_ONLY,
                  false,
                  false,
                  ignored -> {},
                  () -> {},
                  ignored -> {})
              .schedule();

      assertThat(result.status())
          .as("solver result for %s-team control", teamCount)
          .isIn(SolverStatus.OPTIMAL, SolverStatus.FEASIBLE);
      assertThat(result.assignments()).hasSize(teamCount * (teamCount - 1) / 2);
      assertThat(
              new RoundScheduleValidator()
                  .validate(synthetic.problem(), result.assignments())
                  .violations())
          .as("independent validation for %s-team control", teamCount)
          .isEmpty();
    }
  }

  private static SyntheticCase syntheticCase(List<TeamId> teams, int variant) {
    List<RoundMatchAssignment> witness = circleWitness(teams);
    boolean[][] homeByTeamAndRound = homeMatrix(teams, witness);
    List<TelevisionPick> picks = new ArrayList<>();
    int lastPickedRound = Math.min(teams.size() - 1, variant == 0 ? 8 : 12);
    for (int round = 1; round <= lastPickedRound; round++) {
      if (variant == 0 && round % 2 == 0) {
        continue;
      }
      RoundMatchAssignment match = firstMatchInRound(witness, round);
      picks.add(
          round % 3 == 0
              ? TelevisionPick.oriented(
                  match.homeTeamId(), match.awayTeamId(), round, match.homeTeamId())
              : TelevisionPick.unoriented(match.homeTeamId(), match.awayTeamId(), round));
    }

    List<SameRoundHomeConflict> conflicts =
        safeHomeConflicts(teams, homeByTeamAndRound, 2 + variant);
    List<RoundRestriction> restrictions = new ArrayList<>();
    addHomeWindows(restrictions, teams, homeByTeamAndRound, variant == 0 ? 4 : 7);
    addForbiddenMatch(restrictions, teams, witness, 1, "synthetic-forbidden-a");
    if (variant == 1) {
      addForbiddenMatch(restrictions, teams, witness, 7, "synthetic-forbidden-b");
    }
    restrictions.add(
        new RoundRestriction.Separation(
            "synthetic-separation",
            pair(firstMatchInRound(witness, 1)),
            pair(firstMatchInRound(witness, 5)),
            3));
    restrictions.add(bestSecurityGroup(teams, homeByTeamAndRound, variant));

    RoundOnlyProblem problem =
        new RoundOnlyProblem(
            teams,
            RoundOnlyProblemTestFactory.rounds(teams.size() - 1),
            RoundRobinFormat.SINGLE,
            picks,
            conflicts,
            3,
            OptionalInt.empty(),
            false,
            false,
            restrictions);
    return new SyntheticCase(problem, witness);
  }

  private static List<RoundMatchAssignment> circleWitness(List<TeamId> teams) {
    int teamCount = teams.size();
    List<Integer> circle = new ArrayList<>();
    for (int team = 0; team < teamCount; team++) {
      circle.add(team);
    }
    Boolean[] previousHome = new Boolean[teamCount];
    int[] streaks = new int[teamCount];
    List<RoundMatchAssignment> assignments = new ArrayList<>(teamCount * (teamCount - 1) / 2);

    for (int round = 1; round < teamCount; round++) {
      List<int[]> pairs = new ArrayList<>(teamCount / 2);
      for (int pairIndex = 0; pairIndex < teamCount / 2; pairIndex++) {
        pairs.add(new int[] {circle.get(pairIndex), circle.get(teamCount - 1 - pairIndex)});
      }

      int selectedOrientation = 0;
      int[] selectedScore = null;
      boolean[] selectedHome = null;
      for (int orientation = 0; orientation < (1 << (teamCount / 2)); orientation++) {
        boolean[] home = new boolean[teamCount];
        for (int pairIndex = 0; pairIndex < pairs.size(); pairIndex++) {
          int[] pair = pairs.get(pairIndex);
          int host = ((orientation >>> pairIndex) & 1) == 0 ? pair[0] : pair[1];
          home[host] = true;
        }

        int overLimit = 0;
        int maximumStreak = 0;
        int breaks = 0;
        for (int team = 0; team < teamCount; team++) {
          int nextStreak =
              previousHome[team] == null || previousHome[team] != home[team]
                  ? 1
                  : streaks[team] + 1;
          maximumStreak = Math.max(maximumStreak, nextStreak);
          if (nextStreak > 3) {
            overLimit++;
          }
          if (previousHome[team] != null && previousHome[team] == home[team]) {
            breaks++;
          }
        }
        int[] score = {overLimit, maximumStreak, breaks, orientation};
        if (selectedScore == null || compare(score, selectedScore) < 0) {
          selectedOrientation = orientation;
          selectedScore = score;
          selectedHome = home;
        }
      }

      if (selectedScore[0] != 0) {
        throw new IllegalStateException("Synthetic circle orientation exceeded the streak limit");
      }
      for (int pairIndex = 0; pairIndex < pairs.size(); pairIndex++) {
        int[] pair = pairs.get(pairIndex);
        int host = ((selectedOrientation >>> pairIndex) & 1) == 0 ? pair[0] : pair[1];
        int visitor = host == pair[0] ? pair[1] : pair[0];
        assignments.add(new RoundMatchAssignment(teams.get(host), teams.get(visitor), round));
      }
      for (int team = 0; team < teamCount; team++) {
        streaks[team] =
            previousHome[team] == null || previousHome[team] != selectedHome[team]
                ? 1
                : streaks[team] + 1;
        previousHome[team] = selectedHome[team];
      }

      List<Integer> rotated = new ArrayList<>(teamCount);
      rotated.add(circle.getFirst());
      rotated.add(circle.getLast());
      rotated.addAll(circle.subList(1, teamCount - 1));
      circle = rotated;
    }
    return List.copyOf(assignments);
  }

  private static int compare(int[] left, int[] right) {
    for (int index = 0; index < left.length; index++) {
      int comparison = Integer.compare(left[index], right[index]);
      if (comparison != 0) {
        return comparison;
      }
    }
    return 0;
  }

  private static boolean[][] homeMatrix(
      List<TeamId> teams, List<RoundMatchAssignment> assignments) {
    boolean[][] home = new boolean[teams.size()][teams.size()];
    for (RoundMatchAssignment assignment : assignments) {
      home[teams.indexOf(assignment.homeTeamId())][assignment.roundNumber()] = true;
    }
    return home;
  }

  private static List<SameRoundHomeConflict> safeHomeConflicts(
      List<TeamId> teams, boolean[][] home, int maximumConflicts) {
    List<SameRoundHomeConflict> conflicts = new ArrayList<>();
    for (int first = 0; first < teams.size() && conflicts.size() < maximumConflicts; first++) {
      for (int second = first + 1;
          second < teams.size() && conflicts.size() < maximumConflicts;
          second++) {
        boolean bothHomeInAnyRound = false;
        for (int round = 1; round < teams.size(); round++) {
          bothHomeInAnyRound |= home[first][round] && home[second][round];
        }
        if (!bothHomeInAnyRound) {
          conflicts.add(new SameRoundHomeConflict(teams.get(first), teams.get(second)));
        }
      }
    }
    return List.copyOf(conflicts);
  }

  private static void addHomeWindows(
      List<RoundRestriction> restrictions, List<TeamId> teams, boolean[][] home, int count) {
    for (int team = 0; team < count; team++) {
      boolean required = team % 2 == 0;
      int selectedRound = -1;
      for (int round = 1; round < teams.size(); round++) {
        if (home[team][round] == required) {
          selectedRound = round;
          break;
        }
      }
      if (selectedRound < 0) {
        throw new IllegalStateException("Synthetic team has no required home-window value");
      }
      restrictions.add(
          new RoundRestriction.HomeWindow(
              "synthetic-home-window-" + team, teams.get(team), List.of(selectedRound), required));
    }
  }

  private static void addForbiddenMatch(
      List<RoundRestriction> restrictions,
      List<TeamId> teams,
      List<RoundMatchAssignment> witness,
      int preferredRound,
      String id) {
    RoundRestriction.Pair forbiddenPair = new RoundRestriction.Pair(teams.get(0), teams.get(1));
    int round = preferredRound;
    while (round < teams.size() && hasPairInRound(witness, forbiddenPair, round)) {
      round++;
    }
    if (round == teams.size()) {
      throw new IllegalStateException("Synthetic forbidden match has no compatible round");
    }
    restrictions.add(new RoundRestriction.ForbiddenMatch(id, forbiddenPair, List.of(round)));
  }

  private static boolean hasPairInRound(
      List<RoundMatchAssignment> assignments, RoundRestriction.Pair pair, int round) {
    return assignments.stream().anyMatch(match -> matches(match, pair, round));
  }

  private static boolean matches(
      RoundMatchAssignment match, RoundRestriction.Pair pair, int round) {
    return match.roundNumber() == round
        && (match.homeTeamId().equals(pair.first()) || match.awayTeamId().equals(pair.first()))
        && (match.homeTeamId().equals(pair.second()) || match.awayTeamId().equals(pair.second()));
  }

  private static RoundRestriction.SecurityGroup bestSecurityGroup(
      List<TeamId> teams, boolean[][] home, int variant) {
    List<TeamId> selectedTeams = null;
    int selectedMaximum = teams.size();
    for (int first = 0; first < teams.size() - 3; first++) {
      for (int second = first + 1; second < teams.size() - 2; second++) {
        for (int third = second + 1; third < teams.size() - 1; third++) {
          for (int fourth = third + 1; fourth < teams.size(); fourth++) {
            int maximum = 0;
            for (int round = 1; round < teams.size(); round++) {
              int hosts =
                  (home[first][round] ? 1 : 0)
                      + (home[second][round] ? 1 : 0)
                      + (home[third][round] ? 1 : 0)
                      + (home[fourth][round] ? 1 : 0);
              maximum = Math.max(maximum, hosts);
            }
            if (maximum < selectedMaximum) {
              selectedMaximum = maximum;
              selectedTeams =
                  List.of(teams.get(first), teams.get(second), teams.get(third), teams.get(fourth));
            }
          }
        }
      }
    }
    if (selectedTeams == null || selectedMaximum >= 4) {
      throw new IllegalStateException("Synthetic security group did not constrain any round");
    }
    return new RoundRestriction.SecurityGroup(
        "synthetic-security-group-" + variant, selectedTeams, selectedMaximum);
  }

  private static RoundMatchAssignment firstMatchInRound(
      List<RoundMatchAssignment> assignments, int round) {
    return assignments.stream()
        .filter(match -> match.roundNumber() == round)
        .findFirst()
        .orElseThrow();
  }

  private static RoundRestriction.Pair pair(RoundMatchAssignment assignment) {
    return new RoundRestriction.Pair(assignment.homeTeamId(), assignment.awayTeamId());
  }

  private record SyntheticCase(RoundOnlyProblem problem, List<RoundMatchAssignment> witness) {}
}
