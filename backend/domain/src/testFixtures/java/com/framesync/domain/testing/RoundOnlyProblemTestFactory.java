package com.framesync.domain.testing;

import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundRobinFormat;
import com.framesync.domain.SameRoundHomeConflict;
import com.framesync.domain.TelevisionPick;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalInt;

public final class RoundOnlyProblemTestFactory {
  private static final int[] DIRECTIONS = {1, 2, 3, 4, 5, 6, 7};
  private static final int[] HOME_FORMS = {5, 6, 5, 6, 6, 5, 7};
  private static final int[] HOME_OFFSETS = {0, 0, 1, 0, 1, 1, 1};

  private RoundOnlyProblemTestFactory() {}

  public static List<TeamId> teams(String prefix, int count) {
    List<TeamId> teams = new ArrayList<>();
    for (int index = 1; index <= count; index++) {
      teams.add(new TeamId(prefix + index));
    }
    return List.copyOf(teams);
  }

  public static List<Integer> rounds(int count) {
    List<Integer> rounds = new ArrayList<>();
    for (int number = 1; number <= count; number++) {
      rounds.add(number);
    }
    return List.copyOf(rounds);
  }

  public static RoundOnlyProblem singleRoundRobin(
      List<TeamId> teams,
      List<TelevisionPick> picks,
      List<SameRoundHomeConflict> conflicts,
      int maximumStreak) {
    return new RoundOnlyProblem(
        teams,
        rounds(teams.size() - 1),
        RoundRobinFormat.SINGLE,
        picks,
        conflicts,
        maximumStreak,
        OptionalInt.empty());
  }

  /** Deterministic eight-team witness independent of the CP-SAT implementation. */
  public static List<RoundMatchAssignment> eightTeamWitness(List<TeamId> inputTeams) {
    if (inputTeams.size() != 8) {
      throw new IllegalArgumentException("The independent witness is defined for eight teams");
    }
    List<TeamId> teams = inputTeams.stream().sorted(Comparator.comparing(TeamId::value)).toList();
    List<RoundMatchAssignment> assignments = new ArrayList<>(28);
    for (int roundIndex = 0; roundIndex < DIRECTIONS.length; roundIndex++) {
      int direction = DIRECTIONS[roundIndex];
      for (int bits = 0; bits < 8; bits++) {
        int opponentBits = bits ^ direction;
        if (bits >= opponentBits) {
          continue;
        }
        TeamId first = teams.get(bits);
        TeamId second = teams.get(opponentBits);
        boolean firstHosts =
            ((Integer.bitCount(bits & HOME_FORMS[roundIndex]) & 1) ^ HOME_OFFSETS[roundIndex]) == 1;
        assignments.add(
            firstHosts
                ? new RoundMatchAssignment(first, second, roundIndex + 1)
                : new RoundMatchAssignment(second, first, roundIndex + 1));
      }
    }
    return List.copyOf(assignments);
  }

  public static TeamId teamNumber(List<TeamId> inputTeams, int oneBasedNumber) {
    List<TeamId> teams = inputTeams.stream().sorted(Comparator.comparing(TeamId::value)).toList();
    return teams.get(oneBasedNumber - 1);
  }
}
