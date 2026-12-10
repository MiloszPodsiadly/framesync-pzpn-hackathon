package com.framesync.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import com.framesync.domain.Ids.VenueUnavailabilityId;
import com.framesync.domain.PlanningProblem;
import com.framesync.domain.VenueUnavailability;
import com.framesync.domain.testing.PlanningProblemTestFactory;
import java.util.List;
import org.junit.jupiter.api.Test;

class CandidateGeneratorTest {
  private final CandidateGenerator generator = new CandidateGenerator();

  @Test
  void generatesEveryFixtureRoundAndSlotAtItsHomeVenue() {
    PlanningProblem problem = PlanningProblemTestFactory.forEvenTeamCount(4);

    CandidateGeneration generated = generator.generate(problem);

    assertThat(generated.emptyDomains()).isEmpty();
    assertThat(generated.candidates()).hasSize(12 * 6 * 2);
    assertThat(generated.candidates())
        .allSatisfy(
            candidate ->
                assertThat(candidate.assignment().venueId())
                    .isEqualTo(
                        problem.teamVenues().stream()
                            .filter(
                                teamVenue ->
                                    teamVenue.teamId().equals(candidate.fixture().homeTeamId()))
                            .findFirst()
                            .orElseThrow()
                            .venueId()));
  }

  @Test
  void removesOnlySlotsWithAnOverlappingHalfOpenVenueOccupancyInterval() {
    PlanningProblem problem = PlanningProblemTestFactory.forEvenTeamCount(4);
    var fixture = problem.fixtures().getFirst();
    var venueId =
        problem.teamVenues().stream()
            .filter(teamVenue -> teamVenue.teamId().equals(fixture.homeTeamId()))
            .findFirst()
            .orElseThrow()
            .venueId();
    var kickoff = problem.roundWindows().getFirst().kickoffSlots().getFirst();
    var startsAt = kickoff.kickoffAt();
    var endsAt = startsAt.plus(problem.matchDuration());
    PlanningProblem exactBoundary =
        withBlocks(
            problem,
            List.of(
                new VenueUnavailability(
                    new VenueUnavailabilityId("block:ends-at-kickoff"),
                    venueId,
                    new com.framesync.domain.TimeInterval(startsAt.minusSeconds(600), startsAt))));

    CandidateGeneration generated = generator.generate(exactBoundary);

    assertThat(generated.emptyDomains()).isEmpty();
    assertThat(generated.candidates())
        .anySatisfy(
            candidate ->
                assertThat(candidate.assignment().occupiedInterval().startsAt())
                    .isEqualTo(startsAt));
    assertThat(endsAt).isAfter(startsAt);
  }

  @Test
  void explainsWhenEveryHomeVenueSlotIsBlocked() {
    PlanningProblem problem = PlanningProblemTestFactory.forEvenTeamCount(4);
    var fixture = problem.fixtures().getFirst();
    var venueId =
        problem.teamVenues().stream()
            .filter(teamVenue -> teamVenue.teamId().equals(fixture.homeTeamId()))
            .findFirst()
            .orElseThrow()
            .venueId();
    List<VenueUnavailability> blocks =
        problem.roundWindows().stream()
            .flatMap(
                window ->
                    window.kickoffSlots().stream()
                        .map(
                            slot ->
                                new VenueUnavailability(
                                    new VenueUnavailabilityId("block:" + slot.kickoffAt()),
                                    venueId,
                                    new com.framesync.domain.TimeInterval(
                                        slot.kickoffAt(),
                                        slot.kickoffAt().plus(problem.matchDuration())))))
            .toList();

    CandidateGeneration generated = generator.generate(withBlocks(problem, blocks));

    assertThat(generated.emptyDomains()).containsKey(fixture.id());
    assertThat(generated.emptyDomains().get(fixture.id())).contains("home venue");
  }

  private static PlanningProblem withBlocks(
      PlanningProblem source, List<VenueUnavailability> blocks) {
    return new PlanningProblem(
        source.competition(),
        source.season(),
        source.competitionSeason(),
        source.clubs(),
        source.teams(),
        source.participations(),
        source.venues(),
        source.teamVenues(),
        source.rounds(),
        source.roundWindows(),
        source.fixtures(),
        blocks,
        source.matchDuration());
  }
}
