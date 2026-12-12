package com.framesync.scheduling;

import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundRestriction;
import com.framesync.domain.RoundRobinFormat;
import com.framesync.domain.TelevisionPick;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Assigns complete circle schedules to rounds compatible with the specified pair placements. */
record CircleRounds(Map<TeamId, Integer> positions, int[] roundByFactor) {
  int round(TeamId first, TeamId second) {
    return roundByFactor[factor(positions.get(first), positions.get(second), roundByFactor.length)];
  }

  static List<CircleRounds> candidates(RoundOnlyProblem problem, int seed) {
    if (problem.format() == RoundRobinFormat.DOUBLE && !problem.mirrored()) {
      return List.of();
    }
    int leg = problem.roundsPerLeg();
    List<TelevisionPick> picks = new ArrayList<>(problem.televisionPicks());
    for (var restriction : problem.restrictions()) {
      if (restriction instanceof RoundRestriction.Tv tv) {
        picks.add(tv.pick());
      }
    }
    Random random = new Random(seed);
    List<TeamId> roster = new ArrayList<>(problem.teamIds());
    List<CircleRounds> candidates = new ArrayList<>();
    for (int attempt = 0; attempt < 96 && candidates.size() < 3; attempt++) {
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
      int nextFree = 0;
      for (int factor = 0; factor < leg; factor++) {
        if (roundByFactor[factor] == -1) {
          while (factorByRound[nextFree] != -1) {
            nextFree++;
          }
          roundByFactor[factor] = nextFree;
          factorByRound[nextFree] = factor;
        }
      }
      candidates.add(new CircleRounds(positions, roundByFactor));
    }
    return candidates;
  }

  private static int factor(int i, int j, int leg) {
    if (i == leg || j == leg) {
      return Math.min(i, j);
    }
    return ((i + j) * ((leg + 1) / 2)) % leg;
  }
}
