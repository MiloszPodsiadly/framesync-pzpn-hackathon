package com.framesync.application.validation;

import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundQuality;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Derives breaks and soft condition results from complete match assignments. */
public final class RoundQualityEvaluator {
  private RoundQualityEvaluator() {}

  public static Score evaluate(
      RoundOnlyProblem problem, List<RoundMatchAssignment> assignments, RoundQuality quality) {
    int rounds = problem.roundNumbers().size();
    int leg = problem.roundsPerLeg();
    Map<TeamId, int[]> venues = new HashMap<>();
    for (TeamId team : problem.teamIds()) {
      venues.put(team, new int[rounds]);
    }
    for (RoundMatchAssignment game : assignments) {
      venues.get(game.homeTeamId())[game.roundNumber() - 1] = 1;
      venues.get(game.awayTeamId())[game.roundNumber() - 1] = -1;
    }
    boolean boundaryPassed = true;
    boolean limitPassed = true;
    boolean balancePassed = true;
    int totalBreaks = 0;
    for (int[] season : venues.values()) {
      int teamBreaks = 0;
      for (int r = 1; r < rounds; r++) {
        if (season[r] != 0 && season[r] == season[r - 1]) {
          teamBreaks++;
          if (r == 1 || r == rounds - 1) {
            boundaryPassed = false;
          }
        }
      }
      totalBreaks += teamBreaks;
      if (quality.teamBreakLimit().isPresent()
          && teamBreaks > quality.teamBreakLimit().getAsInt()) {
        limitPassed = false;
      }
      if (quality.balanceLegHalves()) {
        for (int start = 0; start < rounds; start += leg) {
          if (Math.abs(sum(season, start, start + leg / 2)) > 1
              || Math.abs(sum(season, start + leg / 2, start + leg)) > 1) {
            balancePassed = false;
          }
        }
      }
    }
    int failedConditions = 0;
    if (quality.avoidBoundaryBreaks() && !boundaryPassed) {
      failedConditions++;
    }
    if (!limitPassed) {
      failedConditions++;
    }
    if (!balancePassed) {
      failedConditions++;
    }
    return new Score(failedConditions, totalBreaks);
  }

  private static int sum(int[] values, int start, int end) {
    int total = 0;
    for (int i = start; i < end; i++) {
      total += values[i];
    }
    return total;
  }

  public record Score(int failedConditions, int breaks) {
    public boolean improves(Score previous) {
      return previous == null
          || failedConditions < previous.failedConditions
          || (failedConditions == previous.failedConditions && breaks < previous.breaks);
    }
  }
}
