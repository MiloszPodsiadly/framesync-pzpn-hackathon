package com.framesync.scheduling;

import com.framesync.domain.Fixture;
import com.framesync.domain.Ids.FixtureId;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.Ids.VenueId;
import com.framesync.domain.MatchAssignment;
import com.framesync.domain.PlanningProblem;
import com.framesync.domain.RoundWindow;
import com.framesync.domain.TeamVenue;
import com.framesync.domain.TimeInterval;
import com.framesync.domain.VenueRole;
import com.framesync.domain.VenueUnavailability;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class CandidateGenerator {
  public CandidateGeneration generate(PlanningProblem problem) {
    Map<TeamId, VenueId> nominalVenues = new HashMap<>();
    for (TeamVenue teamVenue : problem.teamVenues()) {
      if (teamVenue.role() == VenueRole.NOMINAL_HOME) {
        nominalVenues.put(teamVenue.teamId(), teamVenue.venueId());
      }
    }
    List<RoundWindow> windows =
        problem.roundWindows().stream()
            .sorted(
                Comparator.comparingInt(
                    window ->
                        problem.rounds().stream()
                            .filter(round -> round.id().equals(window.roundId()))
                            .findFirst()
                            .orElseThrow()
                            .number()))
            .toList();
    List<Candidate> candidates = new ArrayList<>();
    Map<FixtureId, String> emptyDomains = new HashMap<>();
    for (Fixture fixture : problem.fixtures()) {
      VenueId venueId = nominalVenues.get(fixture.homeTeamId());
      int candidateCount = 0;
      for (RoundWindow window : windows) {
        for (var kickoff : window.kickoffSlots()) {
          MatchAssignment assignment =
              new MatchAssignment(
                  fixture.id(), window.roundId(), kickoff, venueId, problem.matchDuration());
          TimeInterval occupied = assignment.occupiedInterval();
          boolean blocked =
              problem.venueUnavailabilities().stream()
                  .filter(block -> block.venueId().equals(venueId))
                  .map(VenueUnavailability::interval)
                  .anyMatch(occupied::overlaps);
          if (!blocked) {
            candidates.add(new Candidate(fixture, window, assignment));
            candidateCount++;
          }
        }
      }
      if (candidateCount == 0) {
        emptyDomains.put(
            fixture.id(),
            "No kickoff slot remains at the home venue "
                + venueId
                + " after applying the round windows and venue occupancy blocks");
      }
    }
    return new CandidateGeneration(candidates, emptyDomains);
  }
}
