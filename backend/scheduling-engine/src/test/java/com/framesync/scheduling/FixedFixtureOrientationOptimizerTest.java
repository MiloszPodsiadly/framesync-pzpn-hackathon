package com.framesync.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import com.framesync.application.validation.RoundQualityEvaluator;
import com.framesync.application.validation.RoundScheduleValidator;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundQuality;
import com.framesync.domain.RoundRestriction;
import com.framesync.domain.RoundRobinFormat;
import com.framesync.domain.SameRoundHomeConflict;
import com.framesync.domain.TelevisionPick;
import com.framesync.domain.testing.RoundOnlyProblemTestFactory;
import com.google.ortools.Loader;
import com.google.ortools.sat.CpModel;
import com.google.ortools.sat.CpSolver;
import com.google.ortools.sat.CpSolverSolutionCallback;
import com.google.ortools.sat.CpSolverStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class FixedFixtureOrientationOptimizerTest {
  private static final RoundQuality BREAKS =
      new RoundQuality(true, false, OptionalInt.empty(), false);
  private final RoundScheduleValidator validator = new RoundScheduleValidator();

  @BeforeAll
  static void loadNative() {
    Loader.loadNativeLibraries();
  }

  @Test
  void agreesWithExhaustiveScoringWithMirroredVenuesAndHardRules() {
    var teams = RoundOnlyProblemTestFactory.teams("compact-", 4);
    var pair = new RoundRestriction.Pair(teams.get(0), teams.get(1));
    var other = new RoundRestriction.Pair(teams.get(0), teams.get(2));
    for (boolean mirrored : List.of(false, true)) {
      var first =
          List.of(
              new RoundMatchAssignment(teams.get(0), teams.get(1), 1),
              new RoundMatchAssignment(teams.get(2), teams.get(3), 1),
              new RoundMatchAssignment(teams.get(0), teams.get(2), 2),
              new RoundMatchAssignment(teams.get(1), teams.get(3), 2),
              new RoundMatchAssignment(teams.get(0), teams.get(3), 3),
              new RoundMatchAssignment(teams.get(1), teams.get(2), 3));
      var problem =
          problem(
              teams,
              mirrored,
              List.of(
                  new RoundRestriction.Tv(
                      "oriented",
                      TelevisionPick.oriented(
                          teams.get(0),
                          teams.get(1),
                          mirrored ? 4 : 1,
                          mirrored ? teams.get(1) : teams.get(0))),
                  new RoundRestriction.SecurityPair(
                      "pair", new SameRoundHomeConflict(teams.get(0), teams.get(1))),
                  new RoundRestriction.SecurityGroup("group", teams.subList(0, 3), 2),
                  new RoundRestriction.HomeWindow("away", teams.get(3), List.of(1), false),
                  new RoundRestriction.ForbiddenMatch("blocked", pair, List.of(mirrored ? 5 : 2)),
                  new RoundRestriction.Separation("spread", pair, other, 1)));
      int optimum = Integer.MAX_VALUE;
      for (int mask = 0; mask < 1 << first.size(); mask++) {
        List<RoundMatchAssignment> sample = new ArrayList<>();
        for (int i = 0; i < first.size(); i++) {
          var game = first.get(i);
          sample.add((mask & (1 << i)) == 0 ? game : reverse(game, 0));
        }
        var season = season(sample, mirrored, 3);
        if (validator.validate(problem, season).isValid()) {
          optimum =
              Math.min(optimum, RoundQualityEvaluator.evaluate(problem, season, BREAKS).breaks());
        }
      }
      assertThat(optimum).isLessThan(Integer.MAX_VALUE);
      var total = season(first, mirrored, 3);
      var compiled =
          FixedFixtureOrientationOptimizer.build(problem, total, false, null, () -> {})
              .orElseThrow();
      var solver = solver(2.0);
      assertThat(solver.solve(compiled.model)).isEqualTo(CpSolverStatus.OPTIMAL);
      var solution = compiled.assignments(solver::booleanValue);
      assertThat(validator.validate(problem, solution).isValid()).isTrue();
      assertThat(solver.objectiveValue()).isEqualTo(optimum);
      assertThat(RoundQualityEvaluator.evaluate(problem, solution, BREAKS).breaks())
          .isEqualTo(optimum);
      var capped =
          FixedFixtureOrientationOptimizer.build(problem, solution, true, optimum - 2, () -> {})
              .orElseThrow();
      assertThat(solver.solve(capped.model)).isEqualTo(CpSolverStatus.INFEASIBLE);
    }
  }

  @Test
  void rejectsBadFixturesAndDoesNotConvertRestrictedInfeasibilityIntoGlobalInfeasibility() {
    var teams = RoundOnlyProblemTestFactory.teams("locked-", 4);
    var problem =
        problem(
            teams,
            false,
            List.of(
                new RoundRestriction.HomeWindow("one-home", teams.get(0), List.of(1), true),
                new RoundRestriction.HomeWindow("two-home", teams.get(1), List.of(1), true)));
    var first = circle(problem);
    int theirRound =
        first.stream()
            .filter(
                g ->
                    g.homeTeamId().equals(teams.get(0)) && g.awayTeamId().equals(teams.get(1))
                        || g.homeTeamId().equals(teams.get(1))
                            && g.awayTeamId().equals(teams.get(0)))
            .findFirst()
            .orElseThrow()
            .roundNumber();
    var fixed =
        first.stream()
            .map(
                g ->
                    new RoundMatchAssignment(
                        g.homeTeamId(),
                        g.awayTeamId(),
                        g.roundNumber() == theirRound
                            ? 1
                            : g.roundNumber() == 1 ? theirRound : g.roundNumber()))
            .toList();
    var compact =
        FixedFixtureOrientationOptimizer.build(problem, fixed, false, null, () -> {}).orElseThrow();
    var solver = solver(2.0);
    assertThat(solver.solve(compact.model)).isEqualTo(CpSolverStatus.INFEASIBLE);
    var full = new RoundModel(problem, () -> {}, null, false);
    assertThat(solver.solve(full.model)).isEqualTo(CpSolverStatus.OPTIMAL);
    assertThat(validator.validate(problem, full.assignments(solver::booleanValue)).isValid())
        .isTrue();
    var malformed = new ArrayList<>(fixed);
    malformed.set(0, malformed.get(1));
    assertThat(FixedFixtureOrientationOptimizer.build(problem, malformed, false, null, () -> {}))
        .isEmpty();
    var tv =
        problem(
            teams,
            false,
            List.of(
                new RoundRestriction.Tv(
                    "wrong-round", TelevisionPick.unoriented(teams.get(0), teams.get(1), 2))));
    assertThat(FixedFixtureOrientationOptimizer.build(tv, fixed, false, null, () -> {})).isEmpty();
  }

  @Test
  void measuresGeneralAndCompactModelsOnTheSameFixtureStructures() {
    for (boolean mirrored : List.of(false, true)) {
      int n = mirrored ? 24 : 20;
      var teams = RoundOnlyProblemTestFactory.teams("benchmark-", n);
      var unrestricted = problem(teams, mirrored, List.of());
      var fixed = circle(unrestricted);
      var first = fixed.getFirst();
      var problem =
          problem(
              teams,
              mirrored,
              List.of(
                  new RoundRestriction.Tv(
                      "first",
                      TelevisionPick.oriented(
                          first.homeTeamId(),
                          first.awayTeamId(),
                          first.roundNumber(),
                          first.homeTeamId())),
                  new RoundRestriction.HomeWindow(
                      "guest", first.awayTeamId(), List.of(first.roundNumber()), false)));
      var whole = season(fixed, mirrored, problem.roundsPerLeg());
      var positionByPair = new java.util.HashMap<java.util.Set<TeamId>, Integer>();
      for (var game : fixed) {
        positionByPair.put(
            java.util.Set.of(game.homeTeamId(), game.awayTeamId()), game.roundNumber() - 1);
      }
      long started = System.nanoTime();
      var general =
          new RoundModel(
              problem,
              () -> {},
              (r, a, b) -> positionByPair.get(java.util.Set.of(a, b)) == r,
              false);
      RoundObjective.add(general, problem, BREAKS);
      general.hint(whole);
      measure("restricted-round", n, mirrored, general.model, started);
      started = System.nanoTime();
      var compact =
          FixedFixtureOrientationOptimizer.build(problem, whole, true, null, () -> {})
              .orElseThrow();
      measure("compact-orientation", n, mirrored, compact.model, started);
    }
  }

  private static void measure(
      String phase, int teams, boolean mirrored, CpModel model, long started) {
    long build = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    var solver = solver(0.65);
    solver.getParameters().setLogSearchProgress(true).setLogToStdout(false);
    List<String> timing = new ArrayList<>();
    solver.setLogCallback(
        text -> {
          String line = text.strip();
          if (line.startsWith("Starting presolve at") || line.startsWith("Starting search at")) {
            timing.add(line);
          }
        });
    long begin = System.nanoTime();
    long[] first = {-1};
    var callback =
        new CpSolverSolutionCallback() {
          @Override
          public void onSolutionCallback() {
            if (first[0] < 0) {
              first[0] = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin);
            }
          }
        };
    CpSolverStatus status;
    try {
      status = solver.solve(model, callback);
    } finally {
      callback.delete();
    }
    assertThat(status).isIn(CpSolverStatus.OPTIMAL, CpSolverStatus.FEASIBLE);
    System.out.printf(
        "orientation-bench %s teams=%d mirrored=%s vars=%d build_ms=%d first_ms=%d cp_s=%.3f breaks=%.0f %s%n",
        phase,
        teams,
        mirrored,
        model.getBuilder().getVariablesCount(),
        build,
        first[0],
        solver.wallTime(),
        solver.objectiveValue(),
        timing);
  }

  private static RoundOnlyProblem problem(
      List<TeamId> teams, boolean mirrored, List<RoundRestriction> rules) {
    int rounds = (teams.size() - 1) * (mirrored ? 2 : 1);
    return new RoundOnlyProblem(
        teams,
        IntStream.rangeClosed(1, rounds).boxed().toList(),
        mirrored ? RoundRobinFormat.DOUBLE : RoundRobinFormat.SINGLE,
        List.of(),
        List.of(),
        3,
        OptionalInt.empty(),
        false,
        mirrored,
        rules);
  }

  private static CpSolver solver(double seconds) {
    var solver = new CpSolver();
    solver.getParameters().setNumSearchWorkers(1).setRandomSeed(2027).setMaxTimeInSeconds(seconds);
    return solver;
  }

  private static List<RoundMatchAssignment> circle(RoundOnlyProblem problem) {
    var teams = problem.teamIds();
    var result = new ArrayList<RoundMatchAssignment>();
    int leg = problem.roundsPerLeg();
    for (int round = 0; round < leg; round++) {
      int a = round % 2 == 0 ? round : leg;
      int b = a == round ? leg : round;
      result.add(new RoundMatchAssignment(teams.get(a), teams.get(b), round + 1));
      for (int step = 1; step <= leg / 2; step++) {
        int signed = step % 2 == 0 ? -step : step;
        result.add(
            new RoundMatchAssignment(
                teams.get(Math.floorMod(round + signed, leg)),
                teams.get(Math.floorMod(round - signed, leg)),
                round + 1));
      }
    }
    return result;
  }

  private static List<RoundMatchAssignment> season(
      List<RoundMatchAssignment> first, boolean mirrored, int leg) {
    var total = new ArrayList<>(first);
    if (mirrored) {
      first.stream().map(game -> reverse(game, leg)).forEach(total::add);
    }
    return total;
  }

  private static RoundMatchAssignment reverse(RoundMatchAssignment game, int offset) {
    return new RoundMatchAssignment(
        game.awayTeamId(), game.homeTeamId(), game.roundNumber() + offset);
  }
}
