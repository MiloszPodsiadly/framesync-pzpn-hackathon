package com.framesync.scheduling;

import com.framesync.application.port.out.ScheduleSolver;
import com.framesync.domain.Fixture;
import com.framesync.domain.Ids.FixtureId;
import com.framesync.domain.Ids.RoundId;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.MatchAssignment;
import com.framesync.domain.PlanningProblem;
import com.framesync.domain.Round;
import com.framesync.domain.SchedulingResult;
import com.framesync.domain.SolverStatus;
import com.google.ortools.Loader;
import com.google.ortools.sat.BoolVar;
import com.google.ortools.sat.CpModel;
import com.google.ortools.sat.CpSolver;
import com.google.ortools.sat.CpSolverStatus;
import com.google.ortools.sat.IntervalVar;
import com.google.ortools.sat.Literal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class CpSatScheduleSolver implements ScheduleSolver {
  private final SolverOptions options;
  private final FixtureGenerator fixtureGenerator;
  private final CandidateGenerator candidateGenerator;

  public CpSatScheduleSolver(SolverOptions options) {
    this(options, new FixtureGenerator(), new CandidateGenerator());
  }

  CpSatScheduleSolver(
      SolverOptions options,
      FixtureGenerator fixtureGenerator,
      CandidateGenerator candidateGenerator) {
    this.options = options;
    this.fixtureGenerator = fixtureGenerator;
    this.candidateGenerator = candidateGenerator;
  }

  @Override
  public SchedulingResult solve(PlanningProblem problem) {
    String invalidProblem = validateDoubleRoundRobinInput(problem);
    if (invalidProblem != null) {
      return result(
          SolverStatus.MODEL_INVALID, List.of(), 0, Duration.ZERO, List.of(invalidProblem));
    }

    FixtureGeneration generated =
        fixtureGenerator.generate(
            problem.competitionSeason().id(),
            problem.teams().stream().map(com.framesync.domain.Team::id).toList(),
            problem.rounds());
    if (!sameFixtures(problem.fixtures(), generated.fixtures())) {
      return result(
          SolverStatus.MODEL_INVALID,
          List.of(),
          0,
          Duration.ZERO,
          List.of("Planning input fixtures do not match the stable generated double round-robin"));
    }

    CandidateGeneration candidateGeneration = candidateGenerator.generate(problem);
    int candidateCount = candidateGeneration.candidates().size();
    if (!candidateGeneration.emptyDomains().isEmpty()) {
      List<String> diagnostics =
          candidateGeneration.emptyDomains().entrySet().stream()
              .sorted(Map.Entry.comparingByKey(Comparator.comparing(FixtureId::value)))
              .map(entry -> entry.getKey().value() + ": " + entry.getValue())
              .toList();
      return result(SolverStatus.INFEASIBLE, List.of(), candidateCount, Duration.ZERO, diagnostics);
    }

    try {
      Loader.loadNativeLibraries();
    } catch (LinkageError error) {
      throw new IllegalStateException(
          "OR-Tools CP-SAT native libraries could not be loaded; no scheduling fallback is enabled",
          error);
    }

    CpModel model = new CpModel();
    List<Candidate> candidates = candidateGeneration.candidates();
    List<BoolVar> variables = new ArrayList<>(candidates.size());
    Map<FixtureId, List<Integer>> indicesByFixture = new HashMap<>();
    Map<RoundId, Integer> roundNumberById = new HashMap<>();
    Map<TeamRound, List<Integer>> indicesByTeamRound = new HashMap<>();
    Map<TeamPair, HalfIndices> indicesByPairAndHalf = new HashMap<>();
    Map<TeamId, List<IntervalChoice>> intervalsByTeam = new HashMap<>();
    Map<com.framesync.domain.Ids.VenueId, List<IntervalChoice>> intervalsByVenue = new HashMap<>();
    for (Round round : problem.rounds()) {
      roundNumberById.put(round.id(), round.number());
    }

    for (int index = 0; index < candidates.size(); index++) {
      Candidate candidate = candidates.get(index);
      BoolVar variable = model.newBoolVar("candidate_" + index);
      variables.add(variable);
      indicesByFixture
          .computeIfAbsent(candidate.fixture().id(), ignored -> new ArrayList<>())
          .add(index);

      TeamRound homeRound = new TeamRound(candidate.fixture().homeTeamId(), candidate.roundId());
      TeamRound awayRound = new TeamRound(candidate.fixture().awayTeamId(), candidate.roundId());
      indicesByTeamRound.computeIfAbsent(homeRound, ignored -> new ArrayList<>()).add(index);
      indicesByTeamRound.computeIfAbsent(awayRound, ignored -> new ArrayList<>()).add(index);

      int roundNumber = roundNumberById.get(candidate.roundId());
      int half = roundNumber <= problem.rounds().size() / 2 ? 0 : 1;
      TeamPair pair =
          TeamPair.of(candidate.fixture().homeTeamId(), candidate.fixture().awayTeamId());
      indicesByPairAndHalf.computeIfAbsent(pair, ignored -> new HalfIndices()).add(half, index);

      long startSeconds = candidate.assignment().kickoff().kickoffAt().getEpochSecond();
      long occupiedSeconds = candidate.assignment().occupiedDuration().toSeconds();
      IntervalChoice interval =
          new IntervalChoice(variable, startSeconds, occupiedSeconds, "interval_" + index);
      intervalsByTeam
          .computeIfAbsent(candidate.fixture().homeTeamId(), ignored -> new ArrayList<>())
          .add(interval);
      intervalsByTeam
          .computeIfAbsent(candidate.fixture().awayTeamId(), ignored -> new ArrayList<>())
          .add(interval);
      intervalsByVenue
          .computeIfAbsent(candidate.assignment().venueId(), ignored -> new ArrayList<>())
          .add(interval);

      if (generated.roundHints().get(candidate.fixture().id()).equals(candidate.roundId())
          && candidate
              .assignment()
              .kickoff()
              .equals(candidate.roundWindow().kickoffSlots().getFirst())) {
        model.addHint(variable, true);
      }
    }

    for (Fixture fixture : problem.fixtures()) {
      List<Integer> fixtureCandidates = indicesByFixture.getOrDefault(fixture.id(), List.of());
      model.addExactlyOne(literals(variables, fixtureCandidates));
    }
    for (TeamId teamId : problem.teams().stream().map(com.framesync.domain.Team::id).toList()) {
      for (Round round : problem.rounds()) {
        List<Integer> roundCandidates =
            indicesByTeamRound.getOrDefault(new TeamRound(teamId, round.id()), List.of());
        model.addExactlyOne(literals(variables, roundCandidates));
      }
    }
    for (Map.Entry<TeamPair, HalfIndices> entry : indicesByPairAndHalf.entrySet()) {
      model.addExactlyOne(literals(variables, entry.getValue().firstHalf()));
      model.addExactlyOne(literals(variables, entry.getValue().secondHalf()));
    }

    addResourceNoOverlap(model, intervalsByTeam.values());
    addResourceNoOverlap(model, intervalsByVenue.values());

    CpSolver solver = new CpSolver();
    solver.getParameters().setMaxTimeInSeconds(options.maxSolveTime().toNanos() / 1_000_000_000.0);
    solver.getParameters().setNumSearchWorkers(options.workerCount());
    solver.getParameters().setRandomSeed(options.randomSeed());
    CpSolverStatus cpStatus;
    long solverStartedAt = System.nanoTime();
    try {
      cpStatus = solver.solve(model);
    } catch (LinkageError error) {
      throw new IllegalStateException(
          "OR-Tools CP-SAT native execution failed; no scheduling fallback is enabled", error);
    }
    SolverStatus status = SolverStatusMapper.from(cpStatus);
    List<MatchAssignment> assignments = new ArrayList<>();
    if (status.hasSolution()) {
      for (int index = 0; index < variables.size(); index++) {
        if (solver.booleanValue(variables.get(index))) {
          assignments.add(candidates.get(index).assignment());
        }
      }
      assignments.sort(Comparator.comparing(assignment -> assignment.fixtureId().value()));
    }
    List<String> diagnostics =
        status.hasSolution()
            ? List.of(
                "Feasibility model solved; OPTIMAL does not represent a sports-quality optimum")
            : List.of("CP-SAT returned " + status + " without a schedule");
    Duration solverDuration = Duration.ofNanos(Math.max(0, System.nanoTime() - solverStartedAt));
    return new SchedulingResult(status, assignments, candidateCount, solverDuration, diagnostics);
  }

  private static String validateDoubleRoundRobinInput(PlanningProblem problem) {
    int teamCount = problem.teams().size();
    if (teamCount < 2 || teamCount % 2 != 0) {
      return "Double round-robin scheduling requires an even number of at least two teams";
    }
    int expectedRounds = 2 * (teamCount - 1);
    long expectedFixtures = (long) teamCount * (teamCount - 1);
    if (problem.rounds().size() != expectedRounds) {
      return "Expected " + expectedRounds + " rounds for " + teamCount + " teams";
    }
    if (problem.fixtures().size() != expectedFixtures) {
      return "Expected " + expectedFixtures + " directed fixtures for " + teamCount + " teams";
    }
    Set<List<TeamId>> directedPairs = new HashSet<>();
    for (Fixture fixture : problem.fixtures()) {
      directedPairs.add(List.of(fixture.homeTeamId(), fixture.awayTeamId()));
    }
    for (com.framesync.domain.Team home : problem.teams()) {
      for (com.framesync.domain.Team away : problem.teams()) {
        if (!home.id().equals(away.id())
            && !directedPairs.contains(List.of(home.id(), away.id()))) {
          return "Missing directed fixture: " + home.id() + " hosts " + away.id();
        }
      }
    }
    return null;
  }

  private static boolean sameFixtures(List<Fixture> actual, List<Fixture> generated) {
    return actual.stream()
        .map(Fixture::id)
        .collect(java.util.stream.Collectors.toSet())
        .equals(generated.stream().map(Fixture::id).collect(java.util.stream.Collectors.toSet()));
  }

  private static Literal[] literals(List<BoolVar> variables, List<Integer> indices) {
    return indices.stream().map(variables::get).toArray(Literal[]::new);
  }

  private static void addResourceNoOverlap(
      CpModel model, java.util.Collection<List<IntervalChoice>> resources) {
    for (List<IntervalChoice> choices : resources) {
      if (choices.size() < 2) {
        continue;
      }
      IntervalVar[] intervals =
          choices.stream()
              .map(
                  choice ->
                      model.newOptionalFixedInterval(
                          choice.startSeconds(),
                          choice.durationSeconds(),
                          choice.present(),
                          choice.name()))
              .toArray(IntervalVar[]::new);
      model.addNoOverlap(intervals);
    }
  }

  private static SchedulingResult result(
      SolverStatus status,
      List<MatchAssignment> assignments,
      int candidateCount,
      Duration duration,
      List<String> diagnostics) {
    return new SchedulingResult(status, assignments, candidateCount, duration, diagnostics);
  }

  private record TeamRound(TeamId teamId, RoundId roundId) {}

  private record TeamPair(TeamId first, TeamId second) {
    private static TeamPair of(TeamId left, TeamId right) {
      return left.value().compareTo(right.value()) <= 0
          ? new TeamPair(left, right)
          : new TeamPair(right, left);
    }
  }

  private record IntervalChoice(
      BoolVar present, long startSeconds, long durationSeconds, String name) {}

  private static final class HalfIndices {
    private final List<Integer> firstHalf = new ArrayList<>();
    private final List<Integer> secondHalf = new ArrayList<>();

    private void add(int half, int index) {
      (half == 0 ? firstHalf : secondHalf).add(index);
    }

    private List<Integer> firstHalf() {
      return firstHalf;
    }

    private List<Integer> secondHalf() {
      return secondHalf;
    }
  }
}
