package com.framesync.scheduling;

import com.framesync.application.port.out.RoundScheduleDeadline;
import com.framesync.application.port.out.RoundScheduleSolver;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundRobinFormat;
import com.framesync.domain.RoundSchedulingReason;
import com.framesync.domain.RoundSchedulingResult;
import com.framesync.domain.RoundSolverTiming;
import com.framesync.domain.SameRoundHomeConflict;
import com.framesync.domain.SolverStatus;
import com.framesync.domain.TelevisionPick;
import com.google.ortools.Loader;
import com.google.ortools.sat.BoolVar;
import com.google.ortools.sat.CpModel;
import com.google.ortools.sat.CpSolver;
import com.google.ortools.sat.CpSolverStatus;
import com.google.ortools.sat.LinearExpr;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Complete CP-SAT formulation for round-only single and double round-robin problems. */
public final class CpSatRoundScheduleSolver implements RoundScheduleSolver {
  private static final int DEADLINE_CHECK_INTERVAL = 128;
  private final SolverOptions options;

  public CpSatRoundScheduleSolver(SolverOptions options) {
    this.options = options;
  }

  @Override
  public RoundSchedulingResult solve(RoundOnlyProblem problem) {
    RoundScheduleDeadline deadline =
        RoundScheduleDeadline.start(options.maxSolveTime().plusSeconds(10), Duration.ofSeconds(5));
    return solve(problem, deadline);
  }

  @Override
  public RoundSchedulingResult solve(RoundOnlyProblem problem, RoundScheduleDeadline deadline) {
    long startedAt = System.nanoTime();
    if (deadline.isExpired()) {
      return unresolvedResult(
          startedAt,
          Duration.ZERO,
          Duration.ZERO,
          "End-to-end deadline expired before native initialization");
    }
    long initializationStartedAt = System.nanoTime();
    try {
      Loader.loadNativeLibraries();
    } catch (LinkageError error) {
      throw new IllegalStateException(
          "OR-Tools CP-SAT native libraries could not be loaded; no scheduling fallback is enabled",
          error);
    }
    long nativeInitializedAt = System.nanoTime();
    Duration nativeInitialization = Duration.ofNanos(nativeInitializedAt - initializationStartedAt);
    if (deadline.isExpired()) {
      return unresolvedResult(
          startedAt,
          nativeInitialization,
          Duration.ZERO,
          "End-to-end deadline expired during native initialization");
    }

    long modelBuildStartedAt = System.nanoTime();
    List<TeamId> teams;
    List<Integer> rounds;
    CpModel model;
    Map<ArcRound, BoolVar> variables = new HashMap<>();
    long modelOperation = 0;
    try {
      ensureDeadline(deadline, "before model construction");
      teams = problem.teamIds().stream().sorted(Comparator.comparing(TeamId::value)).toList();
      ensureDeadline(deadline, "while ordering team IDs");
      rounds = problem.roundNumbers().stream().sorted().toList();
      ensureDeadline(deadline, "while ordering rounds");
      model = new CpModel();
      for (TeamId home : teams) {
        for (TeamId away : teams) {
          if (home.equals(away)) {
            continue;
          }
          for (int round : rounds) {
            if (++modelOperation % DEADLINE_CHECK_INTERVAL == 0) {
              ensureDeadline(deadline, "while creating round variables");
            }
            variables.put(
                new ArcRound(home, away, round), model.newBoolVar("x_" + variables.size()));
          }
        }
      }

      addPairCoverage(model, variables, teams, rounds, problem.format(), deadline);
      addOneMatchPerTeamPerRound(model, variables, teams, rounds, deadline);
      addTelevisionPicks(model, variables, problem.televisionPicks(), deadline);
      addSameRoundHomeConflicts(
          model, variables, problem.sameRoundHomeConflicts(), teams, rounds, deadline);
      addMaximumHomeAwayStreak(
          model, variables, teams, rounds, problem.maximumHomeAwayStreak(), deadline);
      if (problem.firstHalfRoundCount().isPresent()) {
        addFirstHalfSplit(
            model, variables, teams, rounds, problem.firstHalfRoundCount().getAsInt(), deadline);
      }
      ensureDeadline(deadline, "after model construction");
    } catch (DeadlineExpiredDuringModelBuild exception) {
      return unresolvedResult(
          startedAt,
          nativeInitialization,
          Duration.ofNanos(Math.max(0, System.nanoTime() - modelBuildStartedAt)),
          exception.getMessage());
    }
    long modelBuiltAt = System.nanoTime();

    CpSolver solver = new CpSolver();
    solver.getParameters().setNumSearchWorkers(options.workerCount());
    solver.getParameters().setRandomSeed(options.randomSeed());
    Duration searchBudget = deadline.searchBudget(options.maxSolveTime());
    if (searchBudget.isZero()) {
      return unresolvedResult(
          startedAt,
          Duration.ofNanos(nativeInitializedAt - initializationStartedAt),
          Duration.ofNanos(modelBuiltAt - modelBuildStartedAt),
          "End-to-end deadline reached the response reserve before search");
    }
    solver.getParameters().setMaxTimeInSeconds(searchBudget.toNanos() / 1_000_000_000.0);
    CpSolverStatus cpStatus;
    long searchStartedAt = System.nanoTime();
    try {
      cpStatus = solver.solve(model);
    } catch (LinkageError error) {
      throw new IllegalStateException(
          "OR-Tools CP-SAT native execution failed; no scheduling fallback is enabled", error);
    }
    long searchFinishedAt = System.nanoTime();

    SolverStatus status = SolverStatusMapper.from(cpStatus);
    List<RoundMatchAssignment> assignments = new ArrayList<>();
    if (status.hasSolution()) {
      long extractionOperation = 0;
      for (Map.Entry<ArcRound, BoolVar> entry : variables.entrySet()) {
        if (++extractionOperation % DEADLINE_CHECK_INTERVAL == 0 && deadline.isExpired()) {
          return unresolvedResult(
              startedAt,
              Duration.ofNanos(nativeInitializedAt - initializationStartedAt),
              Duration.ofNanos(modelBuiltAt - modelBuildStartedAt),
              "End-to-end deadline expired while collecting the solver incumbent");
        }
        if (solver.booleanValue(entry.getValue())) {
          ArcRound selected = entry.getKey();
          assignments.add(
              new RoundMatchAssignment(selected.home(), selected.away(), selected.roundNumber()));
        }
      }
      assignments.sort(
          Comparator.comparingInt(RoundMatchAssignment::roundNumber)
              .thenComparing(item -> item.homeTeamId().value())
              .thenComparing(item -> item.awayTeamId().value()));
    }
    String diagnostic =
        switch (status) {
          case OPTIMAL, FEASIBLE -> "Complete round-only feasibility model returned a schedule";
          case INFEASIBLE -> "CP-SAT proved the complete round-only model infeasible";
          case UNKNOWN ->
              "CP-SAT did not prove feasibility or infeasibility within the search budget";
          case MODEL_INVALID -> "CP-SAT rejected the generated round-only model";
        };
    RoundSchedulingReason reason =
        switch (status) {
          case OPTIMAL, FEASIBLE -> RoundSchedulingReason.SOLUTION_FOUND;
          case INFEASIBLE -> RoundSchedulingReason.COMPLETE_MODEL_INFEASIBLE;
          case UNKNOWN -> RoundSchedulingReason.SEARCH_UNRESOLVED;
          case MODEL_INVALID -> RoundSchedulingReason.MODEL_INVALID;
        };
    RoundSolverTiming timing =
        new RoundSolverTiming(
            Duration.ofNanos(nativeInitializedAt - initializationStartedAt),
            Duration.ofNanos(modelBuiltAt - modelBuildStartedAt),
            Duration.ofNanos(searchFinishedAt - searchStartedAt),
            Duration.ofNanos(System.nanoTime() - startedAt));
    return new RoundSchedulingResult(status, reason, assignments, timing, List.of(diagnostic));
  }

  private static RoundSchedulingResult unresolvedResult(
      long startedAt, Duration nativeInitialization, Duration modelBuild, String diagnostic) {
    return new RoundSchedulingResult(
        SolverStatus.UNKNOWN,
        RoundSchedulingReason.SEARCH_UNRESOLVED,
        List.of(),
        new RoundSolverTiming(
            nativeInitialization,
            modelBuild,
            Duration.ZERO,
            Duration.ofNanos(Math.max(0, System.nanoTime() - startedAt))),
        List.of(diagnostic));
  }

  private static void ensureDeadline(RoundScheduleDeadline deadline, String phase) {
    if (deadline.isExpired()) {
      throw new DeadlineExpiredDuringModelBuild("End-to-end deadline expired " + phase);
    }
  }

  private static void addPairCoverage(
      CpModel model,
      Map<ArcRound, BoolVar> variables,
      List<TeamId> teams,
      List<Integer> rounds,
      RoundRobinFormat format,
      RoundScheduleDeadline deadline) {
    int pairOccurrences = format == RoundRobinFormat.SINGLE ? 1 : 2;
    long operation = 0;
    for (int first = 0; first < teams.size(); first++) {
      TeamId a = teams.get(first);
      for (int second = first + 1; second < teams.size(); second++) {
        ensureDeadline(deadline, "while adding pair coverage");
        TeamId b = teams.get(second);
        List<BoolVar> pairVariables = new ArrayList<>();
        List<BoolVar> firstHosts = new ArrayList<>();
        List<BoolVar> secondHosts = new ArrayList<>();
        for (int round : rounds) {
          if (++operation % DEADLINE_CHECK_INTERVAL == 0) {
            ensureDeadline(deadline, "while adding pair coverage");
          }
          pairVariables.add(variables.get(new ArcRound(a, b, round)));
          pairVariables.add(variables.get(new ArcRound(b, a, round)));
          firstHosts.add(variables.get(new ArcRound(a, b, round)));
          secondHosts.add(variables.get(new ArcRound(b, a, round)));
        }
        model.addEquality(sum(pairVariables), pairOccurrences);
        if (format == RoundRobinFormat.DOUBLE) {
          model.addEquality(sum(firstHosts), 1);
          model.addEquality(sum(secondHosts), 1);
        }
      }
    }
  }

  private static void addOneMatchPerTeamPerRound(
      CpModel model,
      Map<ArcRound, BoolVar> variables,
      List<TeamId> teams,
      List<Integer> rounds,
      RoundScheduleDeadline deadline) {
    for (TeamId team : teams) {
      for (int round : rounds) {
        ensureDeadline(deadline, "while adding team-round coverage");
        List<BoolVar> incidentVariables = new ArrayList<>();
        for (TeamId opponent : teams) {
          if (!team.equals(opponent)) {
            incidentVariables.add(variables.get(new ArcRound(team, opponent, round)));
            incidentVariables.add(variables.get(new ArcRound(opponent, team, round)));
          }
        }
        model.addEquality(sum(incidentVariables), 1);
      }
    }
  }

  private static void addTelevisionPicks(
      CpModel model,
      Map<ArcRound, BoolVar> variables,
      List<TelevisionPick> picks,
      RoundScheduleDeadline deadline) {
    for (TelevisionPick pick : picks) {
      ensureDeadline(deadline, "while adding television picks");
      if (pick.homeTeamId().isPresent()) {
        TeamId home = pick.homeTeamId().get();
        TeamId away = home.equals(pick.firstTeamId()) ? pick.secondTeamId() : pick.firstTeamId();
        model.addEquality(variables.get(new ArcRound(home, away, pick.roundNumber())), 1);
      } else {
        BoolVar firstOrientation =
            variables.get(
                new ArcRound(pick.firstTeamId(), pick.secondTeamId(), pick.roundNumber()));
        BoolVar secondOrientation =
            variables.get(
                new ArcRound(pick.secondTeamId(), pick.firstTeamId(), pick.roundNumber()));
        model.addEquality(LinearExpr.sum(new BoolVar[] {firstOrientation, secondOrientation}), 1);
      }
    }
  }

  private static void addSameRoundHomeConflicts(
      CpModel model,
      Map<ArcRound, BoolVar> variables,
      List<SameRoundHomeConflict> conflicts,
      List<TeamId> teams,
      List<Integer> rounds,
      RoundScheduleDeadline deadline) {
    for (SameRoundHomeConflict conflict : conflicts) {
      for (int round : rounds) {
        ensureDeadline(deadline, "while adding same-round home conflicts");
        List<BoolVar> homeVariables = new ArrayList<>();
        addHomeVariables(homeVariables, variables, conflict.firstTeamId(), round, teams, deadline);
        addHomeVariables(homeVariables, variables, conflict.secondTeamId(), round, teams, deadline);
        model.addLessOrEqual(sum(homeVariables), 1);
      }
    }
  }

  private static void addMaximumHomeAwayStreak(
      CpModel model,
      Map<ArcRound, BoolVar> variables,
      List<TeamId> teams,
      List<Integer> rounds,
      int maximumStreak,
      RoundScheduleDeadline deadline) {
    int windowLength = maximumStreak + 1;
    if (windowLength > rounds.size()) {
      return;
    }
    for (TeamId team : teams) {
      for (int start = 0; start + windowLength <= rounds.size(); start++) {
        ensureDeadline(deadline, "while adding home-away streak constraints");
        List<BoolVar> homeVariables = new ArrayList<>();
        for (int offset = 0; offset < windowLength; offset++) {
          addHomeVariables(
              homeVariables, variables, team, rounds.get(start + offset), teams, deadline);
        }
        LinearExpr homeCount = sum(homeVariables);
        model.addGreaterOrEqual(homeCount, 1);
        model.addLessOrEqual(homeCount, maximumStreak);
      }
    }
  }

  private static void addFirstHalfSplit(
      CpModel model,
      Map<ArcRound, BoolVar> variables,
      List<TeamId> teams,
      List<Integer> rounds,
      int firstHalfRoundCount,
      RoundScheduleDeadline deadline) {
    for (int first = 0; first < teams.size(); first++) {
      TeamId a = teams.get(first);
      for (int second = first + 1; second < teams.size(); second++) {
        ensureDeadline(deadline, "while adding first-half constraints");
        TeamId b = teams.get(second);
        List<BoolVar> pairFirstHalf = new ArrayList<>();
        for (int round : rounds) {
          if (round <= firstHalfRoundCount) {
            pairFirstHalf.add(variables.get(new ArcRound(a, b, round)));
            pairFirstHalf.add(variables.get(new ArcRound(b, a, round)));
          }
        }
        model.addEquality(sum(pairFirstHalf), 1);
      }
    }
  }

  private static void addHomeVariables(
      List<BoolVar> target,
      Map<ArcRound, BoolVar> variables,
      TeamId team,
      int round,
      List<TeamId> teams,
      RoundScheduleDeadline deadline) {
    long operation = 0;
    for (TeamId opponent : teams) {
      if (++operation % DEADLINE_CHECK_INTERVAL == 0) {
        ensureDeadline(deadline, "while enumerating home variables");
      }
      if (!team.equals(opponent)) {
        target.add(variables.get(new ArcRound(team, opponent, round)));
      }
    }
  }

  private static LinearExpr sum(List<BoolVar> variables) {
    return LinearExpr.sum(variables.toArray(BoolVar[]::new));
  }

  private record ArcRound(TeamId home, TeamId away, int roundNumber) {}

  private static final class DeadlineExpiredDuringModelBuild extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private DeadlineExpiredDuringModelBuild(String message) {
      super(message, null, false, false);
    }
  }
}
