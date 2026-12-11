package com.framesync.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.framesync.domain.Ids.FixtureId;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.testing.PlanningProblemTestFactory;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;

class PlanningProblemTest {
  @Test
  void testFactoryBuildsProblemsForSixAndEighteenTeamsWithoutSpring() {
    PlanningProblem sixTeams = PlanningProblemTestFactory.forEvenTeamCount(6);
    PlanningProblem eighteenTeams = PlanningProblemTestFactory.forEvenTeamCount(18);

    assertThat(sixTeams.teams()).hasSize(6);
    assertThat(sixTeams.rounds()).hasSize(10);
    assertThat(sixTeams.fixtures()).hasSize(30);
    assertThat(eighteenTeams.teams()).hasSize(18);
    assertThat(eighteenTeams.rounds()).hasSize(34);
    assertThat(eighteenTeams.fixtures()).hasSize(306);
  }

  @Test
  void preservesStableFixtureIdsAcrossConstruction() {
    PlanningProblem first = PlanningProblemTestFactory.forEvenTeamCount(4);
    PlanningProblem second = PlanningProblemTestFactory.forEvenTeamCount(4);

    assertThat(first.fixtures())
        .extracting(Fixture::id)
        .containsExactlyElementsOf(second.fixtures().stream().map(Fixture::id).toList());
    assertThat(first.fixtures().getFirst().id().value()).contains(":");
  }

  @Test
  void rejectsSelfFixturesAndForeignTeamReferences() {
    PlanningProblem problem = PlanningProblemTestFactory.forEvenTeamCount(4);
    TeamId teamId = problem.teams().getFirst().id();

    assertThatIllegalArgumentException()
        .isThrownBy(
            () ->
                new Fixture(
                    new FixtureId("bad-fixture"),
                    problem.competitionSeason().id(),
                    teamId,
                    teamId));
    var validFixture = problem.fixtures().getFirst();
    assertThatIllegalArgumentException()
        .isThrownBy(
            () ->
                new Fixture(
                    new FixtureId("random-fixture-id"),
                    validFixture.competitionSeasonId(),
                    validFixture.homeTeamId(),
                    validFixture.awayTeamId()))
        .withMessageContaining("stable");
    assertThatIllegalArgumentException()
        .isThrownBy(
            () -> {
              var fixture = problem.fixtures().getFirst();
              var otherEdition = new com.framesync.domain.Ids.CompetitionSeasonId("other-edition");
              var invalidFixture =
                  Fixture.withStableId(otherEdition, fixture.homeTeamId(), fixture.awayTeamId());
              var fixtures = new ArrayList<>(problem.fixtures());
              fixtures.set(0, invalidFixture);
              new PlanningProblem(
                  problem.competition(),
                  problem.season(),
                  problem.competitionSeason(),
                  problem.clubs(),
                  problem.teams(),
                  problem.participations(),
                  problem.venues(),
                  problem.teamVenues(),
                  problem.rounds(),
                  problem.roundWindows(),
                  fixtures,
                  problem.venueUnavailabilities(),
                  problem.matchDuration());
            })
        .withMessageContaining("another competition season");
  }

  @Test
  void exposesImmutableCollections() {
    PlanningProblem problem = PlanningProblemTestFactory.forEvenTeamCount(4);

    assertThatExceptionOfType(UnsupportedOperationException.class)
        .isThrownBy(() -> problem.teams().clear());
    assertThatExceptionOfType(UnsupportedOperationException.class)
        .isThrownBy(() -> problem.fixtures().clear());
  }
}
