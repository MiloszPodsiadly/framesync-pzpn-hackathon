package com.framesync.scheduling;

import com.framesync.application.port.out.RoundScheduleDeadline;
import com.framesync.application.port.out.RoundScheduleSolver;
import com.framesync.application.validation.RoundQualityEvaluator;
import com.framesync.application.validation.RoundScheduleValidator;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundQuality;
import com.framesync.domain.RoundRobinFormat;
import com.framesync.domain.RoundSchedulingReason;
import com.framesync.domain.RoundSchedulingResult;
import com.framesync.domain.RoundSolverTiming;
import com.framesync.domain.SolverStatus;
import com.google.ortools.Loader;
import com.google.ortools.sat.CpSolver;
import com.google.ortools.sat.CpSolverSolutionCallback;
import com.google.ortools.sat.CpSolverStatus;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.function.Consumer;

/** Complete CP-SAT formulation for round-only single and double round-robin problems. */
public final class CpSatRoundScheduleSolver implements RoundScheduleSolver {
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
    return solveCompetition(
            problem, deadline, RoundQuality.none(), false, false, ignored -> {}, () -> {})
        .schedule();
  }

  public CompetitionOutcome solveCompetition(
      RoundOnlyProblem problem,
      RoundScheduleDeadline deadline,
      RoundQuality quality,
      boolean explainConflict,
      boolean requireMinimalConflict,
      Consumer<List<RoundMatchAssignment>> onIncumbent,
      Runnable onInfeasible) {
    long startedAt = System.nanoTime();
    if (deadline.isExpired()) {
      return outcome(
          unresolvedResult(
              startedAt,
              Duration.ZERO,
              Duration.ZERO,
              "End-to-end deadline expired before native initialization"));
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
      return outcome(
          unresolvedResult(
              startedAt,
              nativeInitialization,
              Duration.ZERO,
              "End-to-end deadline expired during native initialization"));
    }

    long modelBuildStartedAt = System.nanoTime();
    Duration orientationSearch = Duration.ZERO;
    Incumbent best = new Incumbent(problem, quality, onIncumbent);
    boolean largeBreakOptimization =
        quality.minimizeBreaks()
            && !quality.avoidBoundaryBreaks()
            && quality.teamBreakLimit().isEmpty()
            && !quality.balanceLegHalves()
            && !explainConflict
            && problem.teamIds().size() >= 12
            && problem.teamIds().size() % 2 == 0
            && problem.format() == RoundRobinFormat.SINGLE;
    RoundModel model;
    try {
      ensureDeadline(deadline, "before model construction");
      if (problem.teamIds().size() >= 12
          && options.maxSolveTime().compareTo(Duration.ofSeconds(1)) >= 0) {
        for (CircleRounds candidate : CircleRounds.candidates(problem, options.randomSeed())) {
          RoundModel orientation =
              new RoundModel(
                  problem,
                  () -> ensureDeadline(deadline, "during circle model construction"),
                  candidate,
                  false);
          if (quality.active()) {
            RoundObjective.add(orientation, problem, quality);
          }
          Duration candidateBudget =
              deadline.searchBudget(
                  quality.active() ? Duration.ofMillis(400) : Duration.ofMillis(200));
          if (candidateBudget.isZero()) {
            break;
          }
          CpSolver candidateSolver = newSolver(1, candidateBudget);
          long candidateSearchStarted = System.nanoTime();
          solveModel(orientation, candidateSolver, best);
          long finished = System.nanoTime();
          orientationSearch = orientationSearch.plusNanos(finished - candidateSearchStarted);
          if (best.finished()) {
            return outcome(
                new RoundSchedulingResult(
                    SolverStatus.FEASIBLE,
                    RoundSchedulingReason.SOLUTION_FOUND,
                    best.matches,
                    new RoundSolverTiming(
                        nativeInitialization,
                        Duration.ofNanos(finished - modelBuildStartedAt).minus(orientationSearch),
                        orientationSearch,
                        Duration.ofNanos(finished - startedAt)),
                    List.of("CP-SAT oriented a complete circle schedule")));
          }
        }
      }
      if (largeBreakOptimization) {
        if (best.matches.isEmpty()) {
          RoundModel firstFeasible =
              new RoundModel(
                  problem,
                  () -> ensureDeadline(deadline, "during initial feasibility model construction"),
                  null,
                  false);
          Duration budget = deadline.searchBudget(Duration.ofSeconds(2));
          if (!budget.isZero()) {
            long firstStarted = System.nanoTime();
            solveModel(firstFeasible, newSolver(options.workerCount(), budget), best);
            orientationSearch = orientationSearch.plusNanos(System.nanoTime() - firstStarted);
          }
        }
        for (int parity = 0; parity < 2; parity++) {
          RoundModel patternModel =
              new RoundModel(
                  problem,
                  () -> ensureDeadline(deadline, "during pattern model construction"),
                  null,
                  false);
          AlternatingPatterns.constrain(patternModel, parity);
          Duration budget = deadline.searchBudget(Duration.ofSeconds(3));
          if (!budget.isZero()) {
            long patternStarted = System.nanoTime();
            CpSolver patternSolver = newSolver(options.workerCount(), budget);
            if (SolverStatusMapper.from(patternSolver.solve(patternModel.model)).hasSolution()) {
              best.offer(patternModel.assignments(patternSolver::booleanValue));
            }
            long finished = System.nanoTime();
            orientationSearch = orientationSearch.plusNanos(finished - patternStarted);
            if (best.finished()) {
              return outcome(
                  new RoundSchedulingResult(
                      SolverStatus.FEASIBLE,
                      RoundSchedulingReason.SOLUTION_FOUND,
                      best.matches,
                      new RoundSolverTiming(
                          nativeInitialization,
                          Duration.ofNanos(finished - modelBuildStartedAt).minus(orientationSearch),
                          orientationSearch,
                          Duration.ofNanos(finished - startedAt)),
                      List.of("CP-SAT assigned minimum-break home and away patterns")));
            }
          }
        }
      }
      model =
          new RoundModel(
              problem,
              () -> ensureDeadline(deadline, "during model construction"),
              null,
              explainConflict);
      if (quality.active()) {
        RoundObjective.add(model, problem, quality);
        model.hint(best.matches);
      }
      ensureDeadline(deadline, "after model construction");
    } catch (DeadlineExpiredDuringModelBuild exception) {
      return outcome(
          incumbentOrUnresolved(
              best,
              startedAt,
              nativeInitialization,
              Duration.ofNanos(Math.max(0, System.nanoTime() - modelBuildStartedAt)),
              orientationSearch,
              exception.getMessage()));
    }
    long modelBuiltAt = System.nanoTime();

    Duration remainingSearch = options.maxSolveTime().minus(orientationSearch);
    Duration searchBudget =
        deadline.searchBudget(remainingSearch.isNegative() ? Duration.ZERO : remainingSearch);
    if (searchBudget.isZero()) {
      return outcome(
          incumbentOrUnresolved(
              best,
              startedAt,
              nativeInitialization,
              Duration.ofNanos(modelBuiltAt - modelBuildStartedAt),
              orientationSearch,
              "End-to-end deadline reached the response reserve before search"));
    }
    boolean splitSearch =
        largeBreakOptimization && searchBudget.compareTo(Duration.ofSeconds(35)) > 0;
    Duration initialBudget = splitSearch ? Duration.ofSeconds(29) : searchBudget;
    CpSolver solver = newSolver(explainConflict ? 1 : options.workerCount(), initialBudget);
    long searchStartedAt = System.nanoTime();
    CpSolverStatus cpStatus = solveModel(model, solver, best);
    Double bound =
        quality.active() && SolverStatusMapper.from(cpStatus).hasSolution()
            ? solver.bestObjectiveBound()
            : null;
    if (splitSearch
        && cpStatus != CpSolverStatus.OPTIMAL
        && cpStatus != CpSolverStatus.INFEASIBLE
        && !best.finished()) {
      improveNeighborhood(problem, quality, deadline, best);
      Duration remaining = searchBudget.minusNanos(System.nanoTime() - searchStartedAt);
      Duration finalBudget =
          deadline.searchBudget(remaining.isNegative() ? Duration.ZERO : remaining);
      if (!best.finished() && !finalBudget.isZero()) {
        model.model.clearHints();
        model.hint(best.matches);
        solver = newSolver(options.workerCount(), finalBudget);
        solver.getParameters().setRandomSeed(options.randomSeed() + 1);
        cpStatus = solveModel(model, solver, best);
        if (SolverStatusMapper.from(cpStatus).hasSolution()) {
          bound =
              bound == null
                  ? solver.bestObjectiveBound()
                  : Math.max(bound, solver.bestObjectiveBound());
        }
      }
    }
    long searchFinishedAt = System.nanoTime();

    SolverStatus status = SolverStatusMapper.from(cpStatus);
    Optional<List<String>> conflict = Optional.empty();
    if (!best.matches.isEmpty() && !status.hasSolution()) {
      status = SolverStatus.FEASIBLE;
    } else if (status.hasSolution() && best.matches.isEmpty()) {
      status = SolverStatus.MODEL_INVALID;
    } else if (explainConflict && status == SolverStatus.INFEASIBLE) {
      onInfeasible.run();
      conflict = RoundConflictReducer.reduce(model, solver, deadline, requireMinimalConflict);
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
            Duration.ofNanos(modelBuiltAt - modelBuildStartedAt).minus(orientationSearch),
            orientationSearch.plusNanos(searchFinishedAt - searchStartedAt),
            Duration.ofNanos(System.nanoTime() - startedAt));
    return new CompetitionOutcome(
        new RoundSchedulingResult(status, reason, best.matches, timing, List.of(diagnostic)),
        conflict,
        bound);
  }

  private void improveNeighborhood(
      RoundOnlyProblem problem,
      RoundQuality quality,
      RoundScheduleDeadline deadline,
      Incumbent best) {
    if (best.score == null) {
      return;
    }
    Random random = new Random(options.randomSeed());
    var randomizedTeams = new ArrayList<>(problem.teamIds());
    for (int attempt = 0; attempt < 4 && !best.finished(); attempt++) {
      if (deadline.searchBudget(Duration.ofSeconds(2)).compareTo(Duration.ofMillis(750)) < 0) {
        return;
      }
      Collections.shuffle(randomizedTeams, random);
      RoundModel neighborhood = new RoundModel(problem, () -> {}, null, false);
      neighborhood.fixVenuePatterns(
          new HashSet<>(
              randomizedTeams.subList(0, problem.teamIds().size() / (attempt < 2 ? 2 : 3))),
          best.matches);
      RoundObjective.add(neighborhood, problem, quality, best.score.breaks() - 2);
      Duration budget = deadline.searchBudget(Duration.ofSeconds(2));
      if (budget.isZero()) {
        return;
      }
      CpSolver repair = newSolver(options.workerCount(), budget);
      if (SolverStatusMapper.from(repair.solve(neighborhood.model)).hasSolution()) {
        best.offer(neighborhood.assignments(repair::booleanValue));
      }
    }
  }

  private CpSolver newSolver(int workers, Duration budget) {
    CpSolver solver = new CpSolver();
    solver.getParameters().setNumSearchWorkers(workers);
    solver.getParameters().setRandomSeed(options.randomSeed());
    solver.getParameters().setMaxTimeInSeconds(budget.toNanos() / 1_000_000_000.0);
    return solver;
  }

  private static CpSolverStatus solveModel(RoundModel model, CpSolver solver, Incumbent best) {
    try {
      CpSolverStatus status;
      if (best.quality.active()) {
        CpSolverSolutionCallback callback =
            new CpSolverSolutionCallback() {
              @Override
              public void onSolutionCallback() {
                best.offer(model.assignments(this::booleanValue));
                if (best.finished()) {
                  stopSearch();
                }
              }
            };
        try {
          status = solver.solve(model.model, callback);
        } finally {
          callback.delete();
        }
      } else {
        status = solver.solve(model.model);
      }
      if (SolverStatusMapper.from(status).hasSolution()) {
        best.offer(model.assignments(solver::booleanValue));
      }
      return status;
    } catch (LinkageError error) {
      throw new IllegalStateException("OR-Tools CP-SAT native execution failed", error);
    }
  }

  private static final class Incumbent {
    final RoundOnlyProblem problem;
    final RoundQuality quality;
    final Consumer<List<RoundMatchAssignment>> publish;
    final RoundScheduleValidator validator = new RoundScheduleValidator();
    List<RoundMatchAssignment> matches = List.of();
    RoundQualityEvaluator.Score score;

    Incumbent(
        RoundOnlyProblem problem,
        RoundQuality quality,
        Consumer<List<RoundMatchAssignment>> publish) {
      this.problem = problem;
      this.quality = quality;
      this.publish = publish;
    }

    void offer(List<RoundMatchAssignment> assignment) {
      var measured = RoundQualityEvaluator.evaluate(problem, assignment, quality);
      if (measured.improves(score) && validator.validate(problem, assignment).isValid()) {
        matches = List.copyOf(assignment);
        score = measured;
        publish.accept(matches);
      }
    }

    boolean finished() {
      return score != null
          && score.failedConditions() == 0
          && (!quality.minimizeBreaks()
              || (problem.format() == RoundRobinFormat.SINGLE
                  && problem.teamIds().size() % 2 == 0
                  && score.breaks() == problem.teamIds().size() - 2));
    }
  }

  public record CompetitionOutcome(
      RoundSchedulingResult schedule, Optional<List<String>> conflict, Double objectiveBound) {}

  private static CompetitionOutcome outcome(RoundSchedulingResult schedule) {
    return new CompetitionOutcome(schedule, Optional.empty(), null);
  }

  private static RoundSchedulingResult incumbentOrUnresolved(
      Incumbent best,
      long startedAt,
      Duration nativeInitialization,
      Duration modelBuild,
      Duration search,
      String diagnostic) {
    if (best.matches.isEmpty()) {
      return unresolvedResult(startedAt, nativeInitialization, modelBuild, diagnostic);
    }
    return new RoundSchedulingResult(
        SolverStatus.FEASIBLE,
        RoundSchedulingReason.SOLUTION_FOUND,
        best.matches,
        new RoundSolverTiming(
            nativeInitialization,
            modelBuild,
            search,
            Duration.ofNanos(System.nanoTime() - startedAt)),
        List.of(diagnostic));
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

  private static final class DeadlineExpiredDuringModelBuild extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private DeadlineExpiredDuringModelBuild(String message) {
      super(message, null, false, false);
    }
  }
}
