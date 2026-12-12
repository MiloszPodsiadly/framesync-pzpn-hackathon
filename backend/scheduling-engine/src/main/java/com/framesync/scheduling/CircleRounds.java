package com.framesync.scheduling;

import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundRestriction;
import com.framesync.domain.RoundRobinFormat;
import com.framesync.domain.TelevisionPick;
import com.google.ortools.sat.BoolVar;
import com.google.ortools.sat.CpModel;
import com.google.ortools.sat.CpSolver;
import com.google.ortools.sat.CpSolverStatus;
import com.google.ortools.sat.IntVar;
import com.google.ortools.sat.LinearExpr;
import com.google.ortools.sat.Literal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

/** Assigns complete circle schedules to rounds compatible with the specified pair placements. */
record CircleRounds(Map<TeamId, Integer> positions, int[] roundByFactor) {
  int round(TeamId first, TeamId second) {
    return roundByFactor[factor(positions.get(first), positions.get(second), roundByFactor.length)];
  }

  List<RoundMatchAssignment> fixtures(RoundOnlyProblem problem) {
    List<TeamId> teams = problem.teamIds();
    int leg = problem.roundsPerLeg();
    var fixtures = new ArrayList<RoundMatchAssignment>();
    for (int first = 0; first < teams.size() - 1; first++) {
      TeamId a = teams.get(first);
      for (int second = first + 1; second < teams.size(); second++) {
        TeamId b = teams.get(second);
        int r = round(a, b) + 1;
        fixtures.add(new RoundMatchAssignment(a, b, r));
        if (problem.mirrored()) {
          fixtures.add(new RoundMatchAssignment(b, a, r + leg));
        }
      }
    }
    return fixtures;
  }

  static List<CircleRounds> candidates(RoundOnlyProblem problem, int seed) {
    return candidates(problem, seed, () -> {});
  }

  static List<CircleRounds> candidates(RoundOnlyProblem problem, int seed, Runnable checkDeadline) {
    if (problem.format() == RoundRobinFormat.DOUBLE && !problem.mirrored()) {
      return List.of();
    }
    int leg = problem.roundsPerLeg();
    List<TelevisionPick> picks = televisionPicks(problem);
    Random random = new Random(seed);
    List<TeamId> roster = new ArrayList<>(problem.teamIds());
    List<CircleRounds> candidates = new ArrayList<>();
    for (int attempt = 0; attempt < 96 && candidates.size() < 3; attempt++) {
      checkDeadline.run();
      if (attempt != 0) {
        Collections.shuffle(roster, random);
      }
      Map<TeamId, Integer> positions = new HashMap<>();
      for (int i = 0; i < roster.size(); i++) {
        positions.put(roster.get(i), i);
      }
      int[] factorByRound = new int[leg];
      int[] roundByFactor = new int[leg];
      Arrays.fill(roundByFactor, -1);
      Arrays.fill(factorByRound, -1);
      boolean compatible = true;
      for (TelevisionPick pick : picks) {
        int factor =
            factor(positions.get(pick.firstTeamId()), positions.get(pick.secondTeamId()), leg);
        int round = (pick.roundNumber() - 1) % leg;
        if ((roundByFactor[factor] != -1 && roundByFactor[factor] != round)
            || (factorByRound[round] != -1 && factorByRound[round] != factor)) {
          compatible = false;
          break;
        }
        roundByFactor[factor] = round;
        factorByRound[round] = factor;
      }
      if (!compatible) {
        continue;
      }
      fillFreeRounds(factorByRound, roundByFactor);
      candidates.add(new CircleRounds(positions, roundByFactor));
    }
    return candidates;
  }

  Optional<CircleRounds> exchangeFreeRounds(RoundOnlyProblem problem, int seed) {
    boolean[] pinned = new boolean[roundByFactor.length];
    for (var pick : televisionPicks(problem)) {
      pinned[(pick.roundNumber() - 1) % pinned.length] = true;
    }
    List<Integer> free = new ArrayList<>();
    for (int factor = 0; factor < roundByFactor.length; factor++) {
      if (!pinned[roundByFactor[factor]]) {
        free.add(factor);
      }
    }
    if (free.size() < 2) {
      return Optional.empty();
    }
    int[] varied = roundByFactor.clone();
    int first = Math.floorMod(seed, free.size() - 1);
    int a = free.get(first);
    int b = free.get(first + 1);
    varied[a] = roundByFactor[b];
    varied[b] = roundByFactor[a];
    return Optional.of(new CircleRounds(positions, varied));
  }

  /** Tries to assign the TV rounds to a circle factorization with freely assigned positions. */
  static Optional<CircleRounds> fitTelevision(
      RoundOnlyProblem problem, int seed, Duration budget, Runnable checkDeadline) {
    List<TelevisionPick> picks = televisionPicks(problem);
    int leg = problem.roundsPerLeg();
    if (picks.isEmpty() || problem.teamIds().size() != leg + 1) {
      return Optional.empty();
    }
    long started = System.nanoTime();
    CpModel model = new CpModel();
    List<TeamId> teams = problem.teamIds();
    Map<TeamId, Integer> index = new HashMap<>();
    IntVar[] positions = new IntVar[teams.size()];
    BoolVar[] anchors = new BoolVar[teams.size()];
    for (int i = 0; i < teams.size(); i++) {
      index.put(teams.get(i), i);
      positions[i] = model.newIntVar(0, leg, "");
      anchors[i] = model.newBoolVar("");
      model.addEquality(positions[i], leg).onlyEnforceIf(anchors[i]);
      model.addDifferent(positions[i], leg).onlyEnforceIf(anchors[i].not());
    }
    model.addAllDifferent(positions);
    IntVar[] factors = new IntVar[leg];
    boolean[] usedRound = new boolean[leg];
    for (int r = 0; r < leg; r++) {
      factors[r] = model.newIntVar(0, leg - 1, "");
    }
    model.addAllDifferent(factors);
    // Rotating the non-anchor positions can always set the first factor to zero.
    model.addEquality(factors[0], 0);
    for (var pick : picks) {
      checkDeadline.run();
      int first = index.get(pick.firstTeamId());
      int second = index.get(pick.secondTeamId());
      int round = (pick.roundNumber() - 1) % leg;
      usedRound[round] = true;
      IntVar factor = factors[round];
      model.addEquality(positions[first], factor).onlyEnforceIf(anchors[second]);
      model.addEquality(positions[second], factor).onlyEnforceIf(anchors[first]);
      IntVar wrap = model.newIntVar(-1, 1, "");
      model
          .addEquality(
              LinearExpr.newBuilder()
                  .add(positions[first])
                  .add(positions[second])
                  .addTerm(factor, -2)
                  .addTerm(wrap, -leg),
              0)
          .onlyEnforceIf(new Literal[] {anchors[first].not(), anchors[second].not()});
    }
    long remainingNanos = budget.toNanos() - (System.nanoTime() - started);
    if (remainingNanos <= 0) {
      return Optional.empty();
    }
    CpSolver solver = new CpSolver();
    solver.getParameters().setNumSearchWorkers(1);
    solver.getParameters().setRandomSeed(seed);
    solver.getParameters().setMaxTimeInSeconds(remainingNanos / 1_000_000_000.0);
    CpSolverStatus status = solver.solve(model);
    if (status != CpSolverStatus.OPTIMAL && status != CpSolverStatus.FEASIBLE) {
      return Optional.empty();
    }
    Map<TeamId, Integer> roster = new HashMap<>();
    for (int i = 0; i < teams.size(); i++) {
      roster.put(teams.get(i), (int) solver.value(positions[i]));
    }
    int[] factorByRound = new int[leg];
    int[] roundByFactor = new int[leg];
    Arrays.fill(factorByRound, -1);
    Arrays.fill(roundByFactor, -1);
    for (int r = 0; r < leg; r++) {
      if (usedRound[r]) {
        int factor = (int) solver.value(factors[r]);
        factorByRound[r] = factor;
        roundByFactor[factor] = r;
      }
    }
    fillFreeRounds(factorByRound, roundByFactor);
    return Optional.of(new CircleRounds(roster, roundByFactor));
  }

  private static List<TelevisionPick> televisionPicks(RoundOnlyProblem problem) {
    List<TelevisionPick> picks = new ArrayList<>(problem.televisionPicks());
    for (var restriction : problem.restrictions()) {
      if (restriction instanceof RoundRestriction.Tv tv) {
        picks.add(tv.pick());
      }
    }
    return picks;
  }

  private static void fillFreeRounds(int[] factorByRound, int[] roundByFactor) {
    int nextFree = 0;
    for (int factor = 0; factor < roundByFactor.length; factor++) {
      if (roundByFactor[factor] == -1) {
        while (factorByRound[nextFree] != -1) {
          nextFree++;
        }
        roundByFactor[factor] = nextFree;
        factorByRound[nextFree] = factor;
      }
    }
  }

  private static int factor(int i, int j, int leg) {
    if (i == leg || j == leg) {
      return Math.min(i, j);
    }
    return ((i + j) * ((leg + 1) / 2)) % leg;
  }
}
