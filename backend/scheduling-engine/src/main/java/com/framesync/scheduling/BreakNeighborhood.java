package com.framesync.scheduling;

import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundRestriction;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/** Allows pair placements to change among the selected first-leg rounds. */
record BreakNeighborhood(Map<TeamId, Integer> index, int[][] original, BitSet rounds)
    implements RoundModel.MatchSlots {
  static BreakNeighborhood around(
      RoundOnlyProblem problem, List<RoundMatchAssignment> incumbent, int width, int rankOffset) {
    return around(problem, incumbent, width, rankOffset, false);
  }

  static BreakNeighborhood around(
      RoundOnlyProblem problem,
      List<RoundMatchAssignment> incumbent,
      int width,
      int rankOffset,
      boolean teamFocused) {
    int teamCount = problem.teamIds().size();
    int leg = problem.roundsPerLeg();
    int seasonRounds = problem.roundNumbers().size();
    Map<TeamId, Integer> index = new HashMap<>();
    for (int i = 0; i < teamCount; i++) {
      index.put(problem.teamIds().get(i), i);
    }
    int[][] original = new int[teamCount][teamCount];
    byte[][] venues = new byte[teamCount][seasonRounds];
    for (var game : incumbent) {
      int round = game.roundNumber() - 1;
      int home = index.get(game.homeTeamId());
      int away = index.get(game.awayTeamId());
      venues[home][round] = 1;
      venues[away][round] = -1;
      if (round < leg) {
        original[home][away] = round;
        original[away][home] = round;
      }
    }
    int[] pressure = new int[leg];
    byte[] mostBreaks = null;
    int most = 0;
    for (byte[] sequence : venues) {
      int teamBreaks = 0;
      for (int round = 1; round < seasonRounds; round++) {
        if (sequence[round] != 0 && sequence[round] == sequence[round - 1]) {
          pressure[(round - 1) % leg] += 2;
          pressure[round % leg] += 2;
          teamBreaks++;
        }
      }
      if (teamBreaks > most) {
        most = teamBreaks;
        mostBreaks = sequence;
      }
    }
    if (teamFocused && mostBreaks != null) {
      for (int round = 1; round < seasonRounds; round++) {
        if (mostBreaks[round] != 0 && mostBreaks[round] == mostBreaks[round - 1]) {
          pressure[(round - 1) % leg] += 8;
          pressure[round % leg] += 8;
        }
      }
    }
    for (var pick : problem.televisionPicks()) {
      pressure[(pick.roundNumber() - 1) % leg]--;
    }
    for (var rule : problem.restrictions()) {
      if (rule instanceof RoundRestriction.Tv tv) {
        pressure[(tv.pick().roundNumber() - 1) % leg]--;
      }
    }
    List<Integer> ranking =
        IntStream.range(0, leg)
            .boxed()
            .sorted(Comparator.<Integer>comparingInt(round -> pressure[round]).reversed())
            .toList();
    int anchor = ranking.get(Math.min(rankOffset, leg - 1));
    var selected = new BitSet(leg);
    selected.set(anchor);
    int previous = problem.mirrored() ? Math.floorMod(anchor - 1, leg) : Math.max(0, anchor - 1);
    int next = problem.mirrored() ? (anchor + 1) % leg : Math.min(leg - 1, anchor + 1);
    if (previous != anchor && (next == anchor || pressure[previous] >= pressure[next])) {
      selected.set(previous);
    } else {
      selected.set(next);
    }
    for (int round : ranking) {
      if (selected.cardinality() >= width) {
        break;
      }
      selected.set(round);
    }
    return new BreakNeighborhood(index, original, selected);
  }

  @Override
  public boolean allows(int round, TeamId first, TeamId second) {
    int former = original[index.get(first)][index.get(second)];
    return round == former || (rounds.get(former) && rounds.get(round));
  }

  boolean movesRound(int round) {
    return rounds.get(round);
  }
}
