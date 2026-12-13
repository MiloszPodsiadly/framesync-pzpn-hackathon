package com.framesync.scheduling;

import com.framesync.application.port.out.RoundScheduleDeadline;
import com.framesync.application.port.out.RoundScheduleSolver;
import com.framesync.application.validation.RoundQualityEvaluator;
import com.framesync.application.validation.RoundRepairEvaluator;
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
import com.google.ortools.sat.LinearExpr;
import java.time.Duration;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/** Complete CP-SAT formulation for round-only single and double round-robin problems. */
public final class CpSatRoundScheduleSolver implements RoundScheduleSolver {
  private final SolverOptions options;

  private enum ShortBreakPolicy {
    LEGACY,
    CONTINUOUS,
    ADAPTIVE,
    QUARTERS,
    PROBE_MINIMIZE;

    boolean quarterStart() {
      return this == QUARTERS || this == PROBE_MINIMIZE;
    }
  }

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
            problem,
            deadline,
            RoundQuality.none(),
            false,
            false,
            ignored -> {},
            () -> {},
            ignored -> {})
        .schedule();
  }

  public CompetitionOutcome solveCompetition(
      RoundOnlyProblem problem,
      RoundScheduleDeadline deadline,
      RoundQuality quality,
      boolean explainConflict,
      boolean requireMinimalConflict,
      Consumer<List<RoundMatchAssignment>> onIncumbent,
      Runnable onInfeasible,
      Consumer<String> searchTrace) {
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
    Incumbent best = new Incumbent(problem, quality, onIncumbent, searchTrace);
    boolean largeEvenBreakOptimization =
        RoundObjective.breaksOnly(quality)
            && !explainConflict
            && problem.teamIds().size() >= 12
            && problem.teamIds().size() % 2 == 0;
    boolean largeBreakOptimization =
        largeEvenBreakOptimization && problem.format() == RoundRobinFormat.SINGLE;
    boolean mirroredBreakOptimization = largeEvenBreakOptimization && problem.mirrored();
    ShortBreakPolicy policy = shortBreakPolicy(largeBreakOptimization, problem.teamIds().size());
    boolean focused = policy != ShortBreakPolicy.LEGACY;
    int patternCandidates = 0;
    RoundModel model;
    try {
      ensureDeadline(deadline, "before model construction");
      if (focused) {
        orientationSearch = orientationSearch.plus(searchCompactCircles(problem, deadline, best));
      } else if (problem.teamIds().size() >= 12
          && options.maxSolveTime().compareTo(Duration.ofSeconds(1)) >= 0) {
        List<CircleRounds> candidates = CircleRounds.candidates(problem, options.randomSeed());
        if (candidates.isEmpty() && mirroredBreakOptimization) {
          long fittingStarted = System.nanoTime();
          Duration budget = share(deadline, 16, Duration.ofMillis(450));
          candidates =
              CircleRounds.fitTelevision(
                      problem,
                      options.randomSeed(),
                      budget,
                      () -> ensureDeadline(deadline, "fitting TV rounds to a circle"))
                  .stream()
                  .toList();
          long fittingNanos = System.nanoTime() - fittingStarted;
          orientationSearch = orientationSearch.plusNanos(fittingNanos);
          best.trace.accept(
              "phase=circle-fit phase_ms="
                  + fittingNanos / 1_000_000
                  + " candidates="
                  + candidates.size());
        }
        for (CircleRounds candidate : candidates) {
          RoundModel orientation =
              new RoundModel(
                  problem,
                  () -> ensureDeadline(deadline, "during circle model construction"),
                  (round, first, second) -> candidate.round(first, second) == round,
                  false);
          if (quality.active()) {
            RoundObjective.add(orientation, problem, quality);
            orientation.hint(hintFor(problem, best));
          }
          Duration candidateBudget =
              deadline.searchBudget(
                  quality.active() ? Duration.ofMillis(400) : Duration.ofMillis(200));
          if (candidateBudget.isZero()) {
            break;
          }
          CpSolver candidateSolver = newSolver(1, candidateBudget);
          long candidateSearchStarted = System.nanoTime();
          tracePhase(
              "circle-orientation",
              candidateSearchStarted,
              solveModel(orientation, candidateSolver, best),
              best);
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
      if (quality.minimizeChanges()) {
        orientationSearch =
            orientationSearch.plus(searchRepairNeighborhoods(problem, deadline, best));
      }
      if (largeBreakOptimization || (focused && mirroredBreakOptimization)) {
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
            tracePhase(
                "initial-feasibility",
                firstStarted,
                solveModel(firstFeasible, newSolver(options.workerCount(), budget), best),
                best);
            orientationSearch = orientationSearch.plusNanos(System.nanoTime() - firstStarted);
          }
        }
      }
      if (focused && policy != ShortBreakPolicy.CONTINUOUS) {
        var patternSearch = searchDiversePatterns(problem, deadline, best, policy);
        orientationSearch = orientationSearch.plus(patternSearch.spent());
        patternCandidates = patternSearch.candidates();
      } else if (!focused && mirroredBreakOptimization) {
        orientationSearch = orientationSearch.plus(searchPatternFixtures(problem, deadline, best));
      }
      if (largeBreakOptimization && !focused) {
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
            CpSolverStatus patternStatus = patternSolver.solve(patternModel.model);
            if (SolverStatusMapper.from(patternStatus).hasSolution()) {
              best.offer(patternModel.assignments(patternSolver::booleanValue));
            }
            tracePhase("alternating-template", patternStarted, patternStatus, best);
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
        orientationSearch = orientationSearch.plus(searchPatternFixtures(problem, deadline, best));
        if (best.score != null && best.score.breaks() == problem.teamIds().size()) {
          Duration budget = share(deadline, 8, Duration.ofSeconds(2));
          if (!budget.isZero()) {
            long proofStarted = System.nanoTime();
            CpSolverStatus status =
                solveBreakCap(problem, quality, deadline, best, best.minimumBreaks, budget, 0);
            long finished = System.nanoTime();
            Duration proof = Duration.ofNanos(finished - proofStarted);
            if (status == CpSolverStatus.INFEASIBLE || best.finished()) {
              return new CompetitionOutcome(
                  new RoundSchedulingResult(
                      SolverStatus.OPTIMAL,
                      RoundSchedulingReason.SOLUTION_FOUND,
                      best.matches,
                      new RoundSolverTiming(
                          nativeInitialization,
                          Duration.ofNanos(proofStarted - modelBuildStartedAt)
                              .minus(orientationSearch),
                          orientationSearch.plus(proof),
                          Duration.ofNanos(finished - startedAt)),
                      List.of("The validated schedule meets the best possible break count")),
                  Optional.empty(),
                  (double) best.score.breaks());
            }
            orientationSearch = orientationSearch.plus(proof);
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
        if (focused) {
          RoundObjective.addEvenBreaks(model, problem, null);
        } else {
          RoundObjective.add(model, problem, quality);
        }
        model.hint(hintFor(problem, best));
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
    Duration searchBudget = available(deadline, remainingSearch);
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
        !focused && largeBreakOptimization && searchBudget.compareTo(Duration.ofSeconds(8)) > 0;
    boolean useSmallLeagueOrientationProbe =
        SplitSearchBudget.applies(options, problem, quality, explainConflict);
    boolean interleave =
        focused
            && policy != ShortBreakPolicy.CONTINUOUS
            && (policy.quarterStart() || patternCandidates > 1)
            && searchBudget.compareTo(Duration.ofSeconds(5)) > 0;
    boolean tryBreakNeighborhoods =
        !focused
            && (largeBreakOptimization || mirroredBreakOptimization)
            && searchBudget.compareTo(Duration.ofSeconds(8)) > 0;
    boolean mirroredNeighborhoods =
        SplitSearchBudget.appliesToMirrored(options, problem, quality, explainConflict);
    Duration localBudget =
        mirroredNeighborhoods
            ? SplitSearchBudget.mirroredNeighborhoodBudget(searchBudget, best.score != null)
            : tryBreakNeighborhoods ? Duration.ofMillis(950) : Duration.ZERO;
    Duration initialBudget = splitSearch ? searchBudget.dividedBy(3) : searchBudget;
    if (interleave) {
      initialBudget =
          policy.quarterStart()
              ? searchBudget.dividedBy(4)
              : searchBudget.multipliedBy(2).dividedBy(3);
    } else if (!focused && mirroredBreakOptimization) {
      initialBudget = initialBudget.minus(localBudget);
    }
    if (best.finished()) {
      return outcome(
          incumbentOrUnresolved(
              best,
              startedAt,
              nativeInitialization,
              Duration.ofNanos(modelBuiltAt - modelBuildStartedAt).minus(orientationSearch),
              orientationSearch,
              "A validated schedule attained the alternating-pattern lower bound"));
    }
    CpSolver solver = newSolver(explainConflict ? 1 : options.workerCount(), initialBudget);
    long searchStartedAt = System.nanoTime();
    CpSolverStatus cpStatus = solveModel(model, solver, best);
    tracePhase("full-optimization", searchStartedAt, cpStatus, best);
    Double bound =
        quality.active() && SolverStatusMapper.from(cpStatus).hasSolution()
            ? solver.bestObjectiveBound()
            : null;
    if (tryBreakNeighborhoods
        && (cpStatus == CpSolverStatus.FEASIBLE
            || (mirroredNeighborhoods && cpStatus == CpSolverStatus.UNKNOWN))
        && !best.finished()) {
      improveBreakNeighborhoods(
          problem, quality, deadline, best, localBudget, mirroredNeighborhoods);
    }
    if (interleave
        && cpStatus != CpSolverStatus.OPTIMAL
        && cpStatus != CpSolverStatus.INFEASIBLE
        && !best.finished()) {
      if (policy == ShortBreakPolicy.PROBE_MINIMIZE) {
        repairBeforeRestart(problem, deadline, best, searchStartedAt, searchBudget);
      } else if (!best.matches.isEmpty()) {
        Duration compactLimit =
            policy == ShortBreakPolicy.QUARTERS
                ? searchBudget.dividedBy(4)
                : Duration.ofMillis(500);
        Integer strictCeiling =
            policy == ShortBreakPolicy.QUARTERS ? null : best.score.breaks() - 2;
        optimizeFixedFixtures(
            problem, deadline, best, best.matches, true, strictCeiling, compactLimit);
        if (!best.finished()) {
          Duration neighborhoodLimit =
              policy == ShortBreakPolicy.QUARTERS
                  ? searchBudget.dividedBy(4)
                  : Duration.ofMillis(1450);
          improveFocusedNeighborhoods(problem, deadline, best, neighborhoodLimit);
        }
      }
      Duration remaining = searchBudget.minusNanos(System.nanoTime() - searchStartedAt);
      Duration continuationBudget = available(deadline, remaining);
      if (!continuationBudget.isZero() && !best.finished()) {
        model.model.clearHints();
        model.hint(best.matches);
        solver = newSolver(options.workerCount(), continuationBudget);
        if (best.matches.isEmpty() || policy.quarterStart()) {
          solver.getParameters().setRandomSeed(options.randomSeed() + 1);
        }
        long continuationStarted = System.nanoTime();
        cpStatus = solveModel(model, solver, best);
        tracePhase("full-restart", continuationStarted, cpStatus, best);
        if (SolverStatusMapper.from(cpStatus).hasSolution()) {
          bound =
              bound == null
                  ? solver.bestObjectiveBound()
                  : Math.max(bound, solver.bestObjectiveBound());
        }
      }
    }
    if ((splitSearch || (mirroredNeighborhoods && localBudget.isPositive()))
        && cpStatus != CpSolverStatus.OPTIMAL
        && cpStatus != CpSolverStatus.INFEASIBLE
        && !best.finished()) {
      boolean optimal = best.finished();
      if (splitSearch && useSmallLeagueOrientationProbe) {
        Duration maximumProbe =
            SplitSearchBudget.nextBoundedPhase(
                searchBudget,
                Duration.ofNanos(System.nanoTime() - searchStartedAt),
                Duration.ZERO,
                best.score != null);
        Duration probeBudget = available(deadline, maximumProbe);
        if (probeBudget.compareTo(Duration.ofMillis(750)) >= 0) {
          optimizeFixedFixtures(
              problem, deadline, best, best.matches, true, best.score.breaks() - 2, probeBudget);
        }
        optimal = best.finished();
      } else if (splitSearch) {
        optimal =
            improveBreakBound(problem, quality, deadline, best, searchStartedAt, searchBudget);
      }
      Duration remaining = searchBudget.minusNanos(System.nanoTime() - searchStartedAt);
      Duration finalBudget = available(deadline, remaining);
      if (optimal || best.finished()) {
        cpStatus = CpSolverStatus.OPTIMAL;
        bound = (double) best.score.breaks();
      } else if (finalBudget.compareTo(
              mirroredNeighborhoods ? Duration.ofMillis(650) : Duration.ofNanos(1))
          >= 0) {
        model.model.clearHints();
        model.hint(hintFor(problem, best));
        solver = newSolver(options.workerCount(), finalBudget);
        if (splitSearch) {
          solver.getParameters().setRandomSeed(options.randomSeed() + 1);
        }
        long continuationStarted = System.nanoTime();
        cpStatus = solveModel(model, solver, best);
        tracePhase("full-restart", continuationStarted, cpStatus, best);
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

  private ShortBreakPolicy shortBreakPolicy(boolean single, int teams) {
    if (!options.shortBreakPortfolio() || teams < 18 || !single) {
      return ShortBreakPolicy.LEGACY;
    }
    return switch (System.getProperty("framesync.solver.shortBreakPolicy", "auto")) {
      case "legacy" -> ShortBreakPolicy.LEGACY;
      case "continuous" -> ShortBreakPolicy.CONTINUOUS;
      case "adaptive" -> ShortBreakPolicy.ADAPTIVE;
      case "quarters" -> ShortBreakPolicy.QUARTERS;
      default -> teams >= 22 ? ShortBreakPolicy.PROBE_MINIMIZE : ShortBreakPolicy.ADAPTIVE;
    };
  }

  private Duration searchCompactCircles(
      RoundOnlyProblem problem, RoundScheduleDeadline deadline, Incumbent best) {
    long started = System.nanoTime();
    Duration allowance = share(deadline, 8, Duration.ofMillis(1550));
    var circles =
        CircleRounds.candidates(
            problem,
            options.randomSeed(),
            () -> ensureDeadline(deadline, "finding circle fixtures"));
    for (var circle : circles) {
      Duration left = available(deadline, allowance.minusNanos(System.nanoTime() - started));
      if (best.finished() || left.compareTo(Duration.ofMillis(150)) < 0) {
        break;
      }
      Duration slice = left.compareTo(Duration.ofMillis(350)) > 0 ? Duration.ofMillis(350) : left;
      optimizeFixedFixtures(problem, deadline, best, circle.fixtures(problem), false, null, slice);
    }
    if (best.matches.isEmpty()) {
      Duration left = available(deadline, allowance.minusNanos(System.nanoTime() - started));
      if (left.compareTo(Duration.ofMillis(300)) >= 0) {
        Duration fittingBudget = left.dividedBy(2);
        if (fittingBudget.compareTo(Duration.ofMillis(430)) > 0) {
          fittingBudget = Duration.ofMillis(430);
        }
        long fitStarted = System.nanoTime();
        var fitted =
            CircleRounds.fitTelevision(
                problem,
                options.randomSeed(),
                fittingBudget,
                () -> ensureDeadline(deadline, "fitting TV rounds to a circle"));
        best.trace.accept(
            "phase=circle-fit phase_ms="
                + (System.nanoTime() - fitStarted) / 1_000_000
                + " candidates="
                + (fitted.isPresent() ? 1 : 0));
        if (fitted.isPresent()) {
          Duration slice = available(deadline, allowance.minusNanos(System.nanoTime() - started));
          if (slice.compareTo(Duration.ofMillis(550)) > 0) {
            slice = Duration.ofMillis(550);
          }
          CircleRounds candidate = fitted.orElseThrow();
          optimizeFixedFixtures(
              problem, deadline, best, candidate.fixtures(problem), false, null, slice);
          Duration unused = available(deadline, allowance.minusNanos(System.nanoTime() - started));
          if (best.matches.isEmpty() && unused.compareTo(Duration.ofMillis(200)) > 0) {
            candidate
                .exchangeFreeRounds(problem, options.randomSeed())
                .ifPresent(
                    varied ->
                        optimizeFixedFixtures(
                            problem,
                            deadline,
                            best,
                            varied.fixtures(problem),
                            false,
                            null,
                            unused));
          }
        }
      }
    }
    return Duration.ofNanos(System.nanoTime() - started);
  }

  private void optimizeFixedFixtures(
      RoundOnlyProblem problem,
      RoundScheduleDeadline deadline,
      Incumbent best,
      List<RoundMatchAssignment> fixtures,
      boolean hint,
      Integer ceiling,
      Duration allowance) {
    if (allowance.compareTo(Duration.ofMillis(100)) < 0) {
      return;
    }
    long started = System.nanoTime();
    int before = best.score == null ? Integer.MAX_VALUE : best.score.breaks();
    Optional<FixedFixtureOrientationOptimizer> compiled;
    try {
      compiled =
          FixedFixtureOrientationOptimizer.build(
              problem,
              fixtures,
              hint,
              ceiling,
              () -> ensureDeadline(deadline, "building a fixed-fixture orientation model"));
    } catch (DeadlineExpiredDuringModelBuild ignored) {
      return;
    }
    long built = System.nanoTime();
    if (compiled.isEmpty()) {
      return;
    }
    Duration budget = available(deadline, allowance.minusNanos(built - started));
    if (budget.isZero()) {
      return;
    }
    var orientation = compiled.orElseThrow();
    var solver = newSolver(1, budget);
    long[] first = {-1};
    var callback =
        new CpSolverSolutionCallback() {
          @Override
          public void onSolutionCallback() {
            if (first[0] < 0) {
              first[0] = (System.nanoTime() - started) / 1_000_000;
            }
            best.offer(orientation.assignments(this::booleanValue));
            if (best.finished()) {
              stopSearch();
            }
          }
        };
    CpSolverStatus status;
    try {
      status = solver.solve(orientation.model, callback);
    } finally {
      callback.delete();
    }
    if (SolverStatusMapper.from(status).hasSolution()) {
      best.offer(orientation.assignments(solver::booleanValue));
    }
    best.trace.accept(
        "phase=fixed-orientation phase_ms="
            + (System.nanoTime() - started) / 1_000_000
            + " status="
            + status
            + " breaks="
            + (best.score == null ? "-" : best.score.breaks())
            + " build_ms="
            + (built - started) / 1_000_000
            + " first_ms="
            + first[0]
            + " improved="
            + (best.score != null && best.score.breaks() < before ? 1 : 0));
  }

  private record PatternSearch(Duration spent, int candidates) {}

  private PatternSearch searchDiversePatterns(
      RoundOnlyProblem problem,
      RoundScheduleDeadline deadline,
      Incumbent best,
      ShortBreakPolicy policy) {
    long started = System.nanoTime();
    boolean brief = policy.quarterStart();
    Duration generationAllowance =
        brief
            ? share(deadline, 10, Duration.ofMillis(1200))
            : share(deadline, 5, Duration.ofMillis(2500));
    if (generationAllowance.compareTo(Duration.ofMillis(400)) < 0 || best.finished()) {
      return new PatternSearch(Duration.ZERO, 0);
    }
    int lower = best.minimumBreaks;
    int ceiling = lower + Math.max(8, problem.teamIds().size() / 2);
    if (best.score != null) {
      ceiling = Math.min(ceiling, best.score.breaks() - 2);
    }
    int candidateCount = 0;
    try {
      var candidates =
          AlternatingPatterns.nearMinimum(
              problem,
              ceiling,
              options.randomSeed(),
              () -> {
                ensureDeadline(deadline, "generating diverse venue patterns");
                if (System.nanoTime() - started > generationAllowance.dividedBy(2).toNanos()) {
                  throw new DeadlineExpiredDuringModelBuild("Pattern construction slice expired");
                }
              });
      candidateCount = candidates.size();
      best.trace.accept(
          "phase=pattern-filter phase_ms="
              + (System.nanoTime() - started) / 1_000_000
              + " candidates="
              + candidates.size());
      if (candidates.isEmpty()) {
        return new PatternSearch(Duration.ofNanos(System.nanoTime() - started), 0);
      }
      int teams = problem.teamIds().size();
      boolean smallCandidatePool = !brief && candidates.size() <= teams * teams / 4;
      Duration allowance =
          smallCandidatePool
              ? share(deadline, 4, Duration.ofMillis(3500)).plusNanos(System.nanoTime() - started)
              : generationAllowance;
      int slowMissLimit = smallCandidatePool ? 4 : 2;
      int tightBreaks = candidates.getFirst().breaks();
      var wider =
          candidates.stream().filter(candidate -> candidate.breaks() > tightBreaks).findFirst();
      int next = 0;
      int slowMisses = 0;
      boolean widened = false;
      int maxAttempts = brief ? Math.min(2, candidates.size()) : 18;
      for (int attempt = 0; attempt < maxAttempts && next < candidates.size(); attempt++) {
        AlternatingPatterns.Candidate candidate;
        if (brief && attempt == 1) {
          candidate = wider.orElse(candidates.get(candidates.size() / 2));
        } else if (slowMisses >= slowMissLimit) {
          if (widened || wider.isEmpty()) {
            break;
          }
          candidate = wider.orElseThrow();
          widened = true;
        } else {
          candidate = candidates.get(next++);
          if (widened && wider.orElseThrow() == candidate) {
            continue;
          }
        }
        if (best.finished() || (best.score != null && candidate.breaks() >= best.score.breaks())) {
          break;
        }
        long phaseStarted = System.nanoTime();
        Duration left = available(deadline, allowance.minusNanos(phaseStarted - started));
        if (left.compareTo(Duration.ofMillis(150)) < 0) {
          break;
        }
        RoundModel model =
            new RoundModel(
                problem,
                () -> ensureDeadline(deadline, "building diverse pattern fixtures"),
                null,
                false);
        AlternatingPatterns.constrain(model, candidate);
        Duration budget = available(deadline, left.minusNanos(System.nanoTime() - phaseStarted));
        if (budget.compareTo(Duration.ofMillis(450)) > 0) {
          budget = Duration.ofMillis(450);
        }
        if (!budget.isZero()) {
          var solver = newSolver(options.workerCount(), budget);
          CpSolverStatus status = solveModel(model, solver, best);
          tracePhase("pattern-fixtures-" + candidate.breaks(), phaseStarted, status, best);
          slowMisses = status == CpSolverStatus.UNKNOWN ? slowMisses + 1 : 0;
        }
      }
    } catch (DeadlineExpiredDuringModelBuild ignored) {
      // Speculative pattern construction must leave the complete search available.
    }
    return new PatternSearch(Duration.ofNanos(System.nanoTime() - started), candidateCount);
  }

  private void improveFocusedNeighborhoods(
      RoundOnlyProblem problem,
      RoundScheduleDeadline deadline,
      Incumbent best,
      Duration workBudget) {
    long started = System.nanoTime();
    int width = 4;
    for (int attempt = 0; attempt < 3 && !best.finished(); attempt++) {
      long phaseStarted = System.nanoTime();
      Duration left = available(deadline, workBudget.minusNanos(phaseStarted - started));
      if (left.compareTo(Duration.ofMillis(250)) < 0) {
        break;
      }
      int before = best.score.breaks();
      boolean teamFocused = attempt % 2 == 1;
      var neighborhood =
          BreakNeighborhood.around(problem, best.matches, width, attempt, teamFocused);
      try {
        var local =
            new RoundModel(
                problem,
                () -> ensureDeadline(deadline, "building a focused break neighborhood"),
                neighborhood,
                false);
        if (attempt == 0) {
          local.retainOrientationsOutside(neighborhood, best.matches);
        }
        RoundObjective.addEvenBreaks(local, problem, before - 2);
        local.hint(best.matches);
        Duration budget = available(deadline, left.minusNanos(System.nanoTime() - phaseStarted));
        if (budget.compareTo(Duration.ofMillis(810)) > 0) {
          budget = Duration.ofMillis(810);
        }
        if (!budget.isZero()) {
          var solver = newSolver(options.workerCount(), budget);
          tracePhase(
              "break-neighborhood-" + width, phaseStarted, solveModel(local, solver, best), best);
        }
      } catch (DeadlineExpiredDuringModelBuild ignored) {
        break;
      }
      if (best.score.breaks() == before) {
        width = Math.min(width + 2, problem.roundsPerLeg());
      }
    }
  }

  private void repairBeforeRestart(
      RoundOnlyProblem problem,
      RoundScheduleDeadline deadline,
      Incumbent best,
      long searchStarted,
      Duration searchBudget) {
    long started = System.nanoTime();
    Duration remaining = available(deadline, searchBudget.minusNanos(started - searchStarted));
    Duration repair =
        BreakRepairProgress.localBudget(searchBudget, remaining, !best.matches.isEmpty());
    if (repair.isZero()) {
      return;
    }
    Duration probe = repair.compareTo(Duration.ofMillis(500)) < 0 ? repair : Duration.ofMillis(500);
    optimizeFixedFixtures(
        problem, deadline, best, best.matches, true, best.score.breaks() - 2, probe);

    var progress = new BreakRepairProgress();
    Set<BitSet> unproductive = new HashSet<>();
    long stop = started + repair.toNanos();
    for (int rank = 0; rank < problem.roundsPerLeg() && !best.finished(); rank++) {
      long phaseStarted = System.nanoTime();
      Duration slice =
          progress.nextSlice(available(deadline, Duration.ofNanos(stop - phaseStarted)));
      if (slice.isZero()) {
        break;
      }
      var neighborhood =
          BreakNeighborhood.around(
              problem, best.matches, progress.width(), rank, progress.teamFocused());
      if (unproductive.contains(neighborhood.rounds())) {
        continue;
      }
      boolean improved =
          searchRepairSlice(
              problem,
              deadline,
              best,
              neighborhood,
              progress.firstAttempt(),
              phaseStarted,
              phaseStarted + slice.toNanos());
      progress.record(improved);
      if (improved) {
        unproductive.clear();
      } else {
        unproductive.add(neighborhood.rounds());
      }
    }
  }

  private boolean searchRepairSlice(
      RoundOnlyProblem problem,
      RoundScheduleDeadline deadline,
      Incumbent best,
      BreakNeighborhood neighborhood,
      boolean retainOrientations,
      long started,
      long stop) {
    String phase = "break-neighborhood-" + neighborhood.rounds().cardinality();
    int before = best.score.breaks();
    try {
      var local =
          new RoundModel(
              problem,
              () -> {
                if (System.nanoTime() - stop >= 0) {
                  throw new DeadlineExpiredDuringModelBuild("Focused break repair slice expired");
                }
                ensureDeadline(deadline, "building a focused break repair");
              },
              neighborhood,
              false);
      if (retainOrientations) {
        local.retainOrientationsOutside(neighborhood, best.matches);
      }
      var breaks = RoundObjective.addEvenBreaks(local, problem, before - 2);
      local.hint(best.matches);
      Duration budget = available(deadline, Duration.ofNanos(stop - System.nanoTime()));
      if (budget.isZero()) {
        return false;
      }
      var status = solveModel(local, newSolver(options.workerCount(), budget), best);
      tracePhase(phase, started, status, best);
      long refineStarted = System.nanoTime();
      if (best.score.breaks() < before
          && !best.finished()
          && refineStarted - started < Duration.ofMillis(220).toNanos()
          && stop - refineStarted >= Duration.ofMillis(120).toNanos()) {
        local.model.addLessOrEqual(breaks, best.score.breaks());
        local.model.minimize(breaks);
        local.model.clearHints();
        local.hint(best.matches);
        long refinementStop = Math.min(stop, refineStarted + Duration.ofMillis(250).toNanos());
        Duration refinement =
            available(deadline, Duration.ofNanos(refinementStop - System.nanoTime()));
        if (refinement.isPositive()) {
          tracePhase(
              phase,
              refineStarted,
              solveModel(local, newSolver(options.workerCount(), refinement), best),
              best);
        }
      }
    } catch (DeadlineExpiredDuringModelBuild ignored) {
      tracePhase(phase, started, CpSolverStatus.UNKNOWN, best);
    }
    return best.score.breaks() < before;
  }

  private Duration searchRepairNeighborhoods(
      RoundOnlyProblem problem, RoundScheduleDeadline deadline, Incumbent best) {
    long started = System.nanoTime();
    int number = 0;
    for (Set<RoundMatchAssignment> movable : RepairNeighborhoods.candidates(problem)) {
      if (best.finished() || deadline.isExpired()) {
        break;
      }
      number++;
      RoundModel neighborhood =
          new RoundModel(
              problem,
              () -> ensureDeadline(deadline, "building a repair neighborhood"),
              null,
              false);
      neighborhood.constrainRepairNeighborhood(problem, movable);
      RoundObjective.add(neighborhood, problem, best.quality);
      neighborhood.hint(hintFor(problem, best));
      long budgetMillis = problem.teamIds().size() >= 25 ? (number <= 2 ? 600 : 1_400) : 250;
      Duration budget = deadline.searchBudget(Duration.ofMillis(budgetMillis));
      if (budget.isZero()) {
        break;
      }
      long searchStarted = System.nanoTime();
      CpSolverStatus status =
          solveModel(neighborhood, newSolver(options.workerCount(), budget), best);
      tracePhase("repair-neighborhood-" + number, searchStarted, status, best);
    }
    return Duration.ofNanos(System.nanoTime() - started);
  }

  private Duration searchPatternFixtures(
      RoundOnlyProblem problem, RoundScheduleDeadline deadline, Incumbent best) {
    Duration allowance =
        problem.mirrored()
            ? share(deadline, 6, Duration.ofMillis(1600))
            : share(deadline, 3, Duration.ofSeconds(18));
    if (allowance.compareTo(Duration.ofMillis(750)) < 0) {
      return Duration.ZERO;
    }
    long started = System.nanoTime();
    int extraBreakAllowance = Math.max(2, problem.teamIds().size() / 4);
    int ceiling =
        problem.mirrored()
            ? 3 * problem.teamIds().size()
            : problem.teamIds().size() + extraBreakAllowance;
    if (best.score != null) {
      ceiling = Math.min(ceiling, best.score.breaks() - 1);
    }
    var candidates =
        AlternatingPatterns.nearMinimum(
            problem, ceiling, () -> ensureDeadline(deadline, "generating venue patterns"));
    best.trace.accept(
        "phase=pattern-filter phase_ms="
            + (System.nanoTime() - started) / 1_000_000
            + " candidates="
            + candidates.size());
    Duration searchSpent = Duration.ZERO;
    for (var candidate : candidates) {
      if (best.score != null && candidate.breaks() >= best.score.breaks()) {
        break;
      }
      Duration remaining = allowance.minusNanos(System.nanoTime() - started);
      if (remaining.compareTo(Duration.ofMillis(100)) < 0) {
        break;
      }
      RoundModel compiled =
          new RoundModel(
              problem, () -> ensureDeadline(deadline, "building pattern fixtures"), null, false);
      AlternatingPatterns.constrain(compiled, candidate);
      Duration budget =
          available(
              deadline,
              remaining.compareTo(Duration.ofMillis(400)) < 0 ? remaining : Duration.ofMillis(400));
      if (budget.isZero()) {
        break;
      }
      long searchStarted = System.nanoTime();
      CpSolver solver = newSolver(options.workerCount(), budget);
      tracePhase(
          "pattern-fixtures-" + candidate.breaks(),
          searchStarted,
          solveModel(compiled, solver, best),
          best);
      searchSpent = searchSpent.plusNanos(System.nanoTime() - searchStarted);
    }
    return searchSpent;
  }

  private boolean improveBreakBound(
      RoundOnlyProblem problem,
      RoundQuality quality,
      RoundScheduleDeadline deadline,
      Incumbent best,
      long portfolioStarted,
      Duration portfolioBudget) {
    if (best.score == null) {
      return false;
    }
    int lowerBound = best.minimumBreaks;
    for (int attempt = 0; attempt < 3 && !best.finished(); attempt++) {
      long now = System.nanoTime();
      Duration elapsedPortfolio = Duration.ofNanos(now - portfolioStarted);
      Duration remaining = portfolioBudget.minus(elapsedPortfolio);
      Duration budget = available(deadline, remaining.dividedBy(2));
      if (budget.compareTo(Duration.ofMillis(750)) < 0) {
        return false;
      }
      int before = best.score.breaks();
      // Every adjacent pair of full rounds contributes an even number of breaks. The two
      // home sets have the same size, so the number of teams changing venue is also even.
      int ceiling = attempt == 0 ? Math.max(lowerBound, before - 4) : before - 2;
      CpSolverStatus repairStatus =
          solveBreakCap(problem, quality, deadline, best, ceiling, budget, attempt);
      if (capProvesCurrentIncumbentOptimal(repairStatus, ceiling, before)) {
        return true;
      }
    }
    return best.finished();
  }

  static boolean capProvesCurrentIncumbentOptimal(
      CpSolverStatus capStatus, int ceiling, int incumbentBreaks) {
    return capStatus == CpSolverStatus.INFEASIBLE && ceiling == incumbentBreaks - 2;
  }

  private void improveBreakNeighborhoods(
      RoundOnlyProblem problem,
      RoundQuality quality,
      RoundScheduleDeadline deadline,
      Incumbent best,
      Duration workBudget,
      boolean expandedMirroredSearch) {
    if (best.score == null) {
      return;
    }
    long started = System.nanoTime();
    int width = 2;
    int attempts = expandedMirroredSearch ? 5 : 3;
    var distinct =
        expandedMirroredSearch ? new DistinctBreakNeighborhoods(problem.roundsPerLeg()) : null;
    for (int attempt = 0; attempt < attempts && !best.finished(); attempt++) {
      Duration left = available(deadline, workBudget.minusNanos(System.nanoTime() - started));
      if (left.compareTo(Duration.ofMillis(180)) < 0) {
        return;
      }
      Duration slice = left.compareTo(Duration.ofMillis(340)) < 0 ? left : Duration.ofMillis(340);
      long phaseStarted = System.nanoTime();
      int before = best.score.breaks();
      BreakNeighborhood neighborhood;
      if (distinct == null) {
        neighborhood = BreakNeighborhood.around(problem, best.matches, width, attempt);
      } else {
        int selectedWidth = width;
        boolean teamFocused = attempt % 2 == 1;
        var selection =
            distinct.next(
                rank ->
                    BreakNeighborhood.around(
                        problem, best.matches, selectedWidth, rank, teamFocused),
                width == 2,
                () ->
                    System.nanoTime() - phaseStarted < slice.toNanos()
                        && !available(deadline, Duration.ofMillis(1)).isZero());
        if (selection.isEmpty()) {
          return;
        }
        var selected = selection.orElseThrow();
        neighborhood = selected.neighborhood();
        best.trace.accept(
            "phase=mirrored-neighborhood-selection rank="
                + selected.rank()
                + " mask="
                + neighborhood.rounds()
                + " freeze="
                + (width == 2)
                + " team_focused="
                + teamFocused
                + " seed="
                + (options.randomSeed() + attempt)
                + " slice_ms="
                + slice.toMillis()
                + " remaining_ms="
                + left.toMillis()
                + " before="
                + before);
      }
      String phase = "break-neighborhood-" + width;
      try {
        RoundModel local =
            new RoundModel(
                problem,
                () -> {
                  if (expandedMirroredSearch
                      && System.nanoTime() - phaseStarted >= slice.toNanos()) {
                    throw new DeadlineExpiredDuringModelBuild(
                        "Mirrored break neighborhood slice expired");
                  }
                  ensureDeadline(deadline, "building a break neighborhood");
                },
                neighborhood,
                false);
        if (width == 2) {
          local.retainOrientationsOutside(neighborhood, best.matches);
        }
        LinearExpr mirroredBreaks = null;
        if (distinct == null) {
          RoundObjective.add(local, problem, quality, before - 2);
        } else {
          mirroredBreaks = RoundObjective.addEvenBreaks(local, problem, before - 2);
        }
        local.hint(best.matches);
        Duration budget = available(deadline, slice.minusNanos(System.nanoTime() - phaseStarted));
        if (!budget.isZero()) {
          CpSolver solver = newSolver(width == 2 ? 1 : options.workerCount(), budget);
          solver.getParameters().setRandomSeed(options.randomSeed() + attempt);
          CpSolverStatus status = solveModel(local, solver, best);
          tracePhase(phase, phaseStarted, status, best);
          if (mirroredBreaks != null && best.score.breaks() < before && !best.finished()) {
            refineMirroredNeighborhood(
                local, mirroredBreaks, deadline, best, phaseStarted, slice, attempt);
          }
        }
      } catch (DeadlineExpiredDuringModelBuild exception) {
        tracePhase(phase, phaseStarted, CpSolverStatus.UNKNOWN, best);
        if (!expandedMirroredSearch || available(deadline, Duration.ofMillis(1)).isZero()) {
          return;
        }
      }
      if (best.score.breaks() == before) {
        width = expandedMirroredSearch ? Math.min(width + 2, 6) : width + 2;
      } else if (distinct != null) {
        distinct.incumbentImproved();
      }
    }
  }

  private void refineMirroredNeighborhood(
      RoundModel local,
      LinearExpr breaks,
      RoundScheduleDeadline deadline,
      Incumbent best,
      long phaseStarted,
      Duration slice,
      int attempt) {
    long started = System.nanoTime();
    Duration spent = Duration.ofNanos(started - phaseStarted);
    if (spent.compareTo(Duration.ofMillis(220)) >= 0
        || available(deadline, slice.minus(spent)).compareTo(Duration.ofMillis(120)) < 0) {
      return;
    }

    local.model.addLessOrEqual(breaks, best.score.breaks());
    local.model.minimize(breaks);
    local.model.clearHints();
    local.hint(best.matches);
    long now = System.nanoTime();
    Duration budget =
        available(
            deadline,
            Duration.ofNanos(
                Math.min(phaseStarted + slice.toNanos(), started + Duration.ofMillis(250).toNanos())
                    - now));
    if (budget.isPositive()) {
      CpSolver solver = newSolver(options.workerCount(), budget);
      solver.getParameters().setRandomSeed(options.randomSeed() + attempt);
      tracePhase("break-neighborhood-refine", started, solveModel(local, solver, best), best);
    }
  }

  private CpSolverStatus solveBreakCap(
      RoundOnlyProblem problem,
      RoundQuality quality,
      RoundScheduleDeadline deadline,
      Incumbent best,
      int ceiling,
      Duration budget,
      int seedOffset) {
    long started = System.nanoTime();
    RoundModel capped;
    try {
      capped =
          new RoundModel(
              problem,
              () -> ensureDeadline(deadline, "building the break-bounded model"),
              null,
              false);
      RoundObjective.add(capped, problem, quality, ceiling);
      capped.hint(best.matches);
    } catch (DeadlineExpiredDuringModelBuild exception) {
      tracePhase("break-cap-" + ceiling, started, CpSolverStatus.UNKNOWN, best);
      return CpSolverStatus.UNKNOWN;
    }
    Duration available = available(deadline, budget.minusNanos(System.nanoTime() - started));
    if (available.isZero()) {
      return CpSolverStatus.UNKNOWN;
    }
    CpSolver repair = newSolver(options.workerCount(), available);
    repair.getParameters().setRandomSeed(options.randomSeed() + seedOffset);
    CpSolverStatus status = solveModel(capped, repair, best);
    tracePhase("break-cap-" + ceiling, started, status, best);
    return status;
  }

  private static Duration available(RoundScheduleDeadline deadline, Duration maximum) {
    return maximum.isPositive() ? deadline.searchBudget(maximum) : Duration.ZERO;
  }

  private static Duration share(RoundScheduleDeadline deadline, int divisor, Duration maximum) {
    Duration share = deadline.remaining().dividedBy(divisor);
    return available(deadline, share.compareTo(maximum) < 0 ? share : maximum);
  }

  private static void tracePhase(
      String phase, long startedAt, CpSolverStatus status, Incumbent best) {
    best.trace.accept(
        "phase="
            + phase
            + " phase_ms="
            + (System.nanoTime() - startedAt) / 1_000_000
            + " status="
            + status
            + " breaks="
            + (best.score == null ? "-" : best.score.breaks())
            + (best.quality.minimizeChanges()
                ? " changes=" + (best.bestChanges == Integer.MAX_VALUE ? "-" : best.bestChanges)
                : ""));
  }

  private static List<RoundMatchAssignment> hintFor(RoundOnlyProblem problem, Incumbent incumbent) {
    if (!incumbent.matches.isEmpty()) {
      return incumbent.matches;
    }
    return problem.repairContext().map(context -> context.previousAssignments()).orElse(List.of());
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
      if (status == CpSolverStatus.MODEL_INVALID) {
        String detail = model.model.validate().replaceAll("\\s+", " ").strip();
        best.trace.accept(
            "model_invalid="
                + (detail.isEmpty()
                    ? "CP-SAT rejected the model or solver parameters"
                    : detail.substring(0, Math.min(detail.length(), 240))));
      }
      if (SolverStatusMapper.from(status).hasSolution()) {
        best.offer(model.assignments(solver::booleanValue));
      }
      return status;
    } catch (LinkageError error) {
      throw new IllegalStateException("OR-Tools CP-SAT native execution failed", error);
    }
  }

  static final class Incumbent {
    final RoundOnlyProblem problem;
    final RoundQuality quality;
    final Consumer<List<RoundMatchAssignment>> publish;
    final Consumer<String> trace;
    final RoundScheduleValidator validator = new RoundScheduleValidator();
    List<RoundMatchAssignment> matches = List.of();
    RoundQualityEvaluator.Score score;
    int bestChanges = Integer.MAX_VALUE;
    final int minimumBreaks;

    Incumbent(
        RoundOnlyProblem problem,
        RoundQuality quality,
        Consumer<List<RoundMatchAssignment>> publish,
        Consumer<String> trace) {
      this.problem = problem;
      this.quality = quality;
      this.publish = publish;
      this.trace = trace;
      this.minimumBreaks = RoundObjective.minimumBreakLowerBound(problem);
    }

    void offer(List<RoundMatchAssignment> assignment) {
      var measured = RoundQualityEvaluator.evaluate(problem, assignment, quality);
      int changes =
          quality.minimizeChanges()
              ? RoundRepairEvaluator.changedMatches(problem, assignment)
              : Integer.MAX_VALUE;
      boolean improves =
          quality.minimizeChanges()
              ? score == null
                  || measured.failedConditions() < score.failedConditions()
                  || (measured.failedConditions() == score.failedConditions()
                      && changes < bestChanges)
              : measured.improves(score);
      if (improves && validator.validate(problem, assignment).isValid()) {
        matches = List.copyOf(assignment);
        score = measured;
        bestChanges = changes;
        publish.accept(matches);
      }
    }

    boolean finished() {
      return score != null
          && score.failedConditions() == 0
          && (!quality.minimizeChanges() || bestChanges == 0)
          && (!quality.minimizeBreaks() || (minimumBreaks > 0 && score.breaks() == minimumBreaks));
    }
  }

  public record CompetitionOutcome(
      RoundSchedulingResult schedule, Optional<List<String>> conflict, Double objectiveBound) {}

  private static CompetitionOutcome outcome(RoundSchedulingResult schedule) {
    return new CompetitionOutcome(schedule, Optional.empty(), null);
  }

  static RoundSchedulingResult incumbentOrUnresolved(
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
    if (deadline.searchBudget(Duration.ofMillis(1)).isZero()) {
      throw new DeadlineExpiredDuringModelBuild(
          (deadline.isExpired()
                  ? "End-to-end deadline expired "
                  : "End-to-end deadline reached the response reserve ")
              + phase);
    }
  }

  private static final class DeadlineExpiredDuringModelBuild extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private DeadlineExpiredDuringModelBuild(String message) {
      super(message, null, false, false);
    }
  }
}
