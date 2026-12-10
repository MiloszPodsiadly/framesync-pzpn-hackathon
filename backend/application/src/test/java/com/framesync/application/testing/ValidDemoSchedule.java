package com.framesync.application.testing;

import com.framesync.domain.Fixture;
import com.framesync.domain.Ids.RoundId;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.Ids.VenueId;
import com.framesync.domain.MatchAssignment;
import com.framesync.domain.PlanningProblem;
import com.framesync.domain.Round;
import com.framesync.domain.RoundWindow;
import com.framesync.domain.TeamVenue;
import com.framesync.domain.VenueRole;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ValidDemoSchedule {
  private static final int[][] PAIRS_BY_ROUND = {
    {0, 1, 2, 3},
    {0, 2, 3, 1},
    {0, 3, 1, 2},
    {1, 0, 3, 2},
    {2, 0, 1, 3},
    {3, 0, 2, 1}
  };

  private ValidDemoSchedule() {}

  public static List<MatchAssignment> assignments(PlanningProblem problem) {
    List<TeamId> teams =
        problem.teams().stream()
            .map(com.framesync.domain.Team::id)
            .sorted(java.util.Comparator.comparing(TeamId::value))
            .toList();
    Map<TeamPair, Fixture> fixtureByPair = new HashMap<>();
    problem
        .fixtures()
        .forEach(
            fixture ->
                fixtureByPair.put(
                    new TeamPair(fixture.homeTeamId(), fixture.awayTeamId()), fixture));
    Map<RoundId, RoundWindow> windowsByRound = new HashMap<>();
    problem.roundWindows().forEach(window -> windowsByRound.put(window.roundId(), window));
    List<Round> rounds =
        problem.rounds().stream().sorted(java.util.Comparator.comparingInt(Round::number)).toList();
    List<MatchAssignment> assignments = new ArrayList<>();
    for (int roundIndex = 0; roundIndex < PAIRS_BY_ROUND.length; roundIndex++) {
      Round round = rounds.get(roundIndex);
      RoundWindow window = windowsByRound.get(round.id());
      for (int matchIndex = 0; matchIndex < 2; matchIndex++) {
        TeamId home = teams.get(PAIRS_BY_ROUND[roundIndex][matchIndex * 2]);
        TeamId away = teams.get(PAIRS_BY_ROUND[roundIndex][matchIndex * 2 + 1]);
        Fixture fixture = fixtureByPair.get(new TeamPair(home, away));
        VenueId venue =
            problem.teamVenues().stream()
                .filter(
                    teamVenue ->
                        teamVenue.teamId().equals(home)
                            && teamVenue.role() == VenueRole.NOMINAL_HOME)
                .map(TeamVenue::venueId)
                .findFirst()
                .orElseThrow();
        assignments.add(
            new MatchAssignment(
                fixture.id(),
                round.id(),
                window.kickoffSlots().get(matchIndex),
                venue,
                problem.matchDuration()));
      }
    }
    return List.copyOf(assignments);
  }

  private record TeamPair(TeamId home, TeamId away) {}
}
