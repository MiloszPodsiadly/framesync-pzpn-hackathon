package com.framesync.scheduling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.framesync.domain.Fixture;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.Round;
import com.framesync.domain.testing.PlanningProblemTestFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FixtureGeneratorTest {
  private final FixtureGenerator generator = new FixtureGenerator();

  @Test
  void generatesStableDoubleRoundRobinsForTwoFourSixAndEighteenTeams() {
    for (int teamCount : List.of(2, 4, 6, 18)) {
      var problem = PlanningProblemTestFactory.forEvenTeamCount(teamCount);

      FixtureGeneration generated =
          generator.generate(
              problem.competitionSeason().id(),
              problem.teams().stream().map(com.framesync.domain.Team::id).toList(),
              problem.rounds());
      FixtureGeneration repeated =
          generator.generate(
              problem.competitionSeason().id(),
              problem.teams().stream().map(com.framesync.domain.Team::id).toList(),
              problem.rounds());

      assertThat(generated.fixtures()).hasSize(teamCount * (teamCount - 1));
      assertThat(generated.roundHints()).hasSize(teamCount * (teamCount - 1));
      assertThat(generated.fixtures().stream().map(Fixture::id).toList())
          .containsExactlyElementsOf(repeated.fixtures().stream().map(Fixture::id).toList());
      assertEachTeamAppearsOncePerRound(generated, teamCount);
      assertFirstHalfPairsReverseInTheSecondHalf(generated, problem.rounds());
    }
  }

  @Test
  void rejectsOddTeamCountExplicitly() {
    var edition = new com.framesync.domain.Ids.CompetitionSeasonId("odd-edition");
    List<TeamId> teams = List.of(new TeamId("team-a"), new TeamId("team-b"), new TeamId("team-c"));

    assertThatExceptionOfType(UnsupportedOperationException.class)
        .isThrownBy(() -> generator.generate(edition, teams, List.of()))
        .withMessageContaining("Odd team counts");
  }

  private static void assertEachTeamAppearsOncePerRound(
      FixtureGeneration generated, int teamCount) {
    Map<com.framesync.domain.Ids.RoundId, List<TeamId>> teamsByRound = new HashMap<>();
    generated
        .roundHints()
        .forEach(
            (fixtureId, roundId) -> {
              Fixture fixture =
                  generated.fixtures().stream()
                      .filter(item -> item.id().equals(fixtureId))
                      .findFirst()
                      .orElseThrow();
              teamsByRound
                  .computeIfAbsent(roundId, ignored -> new ArrayList<>())
                  .add(fixture.homeTeamId());
              teamsByRound.get(roundId).add(fixture.awayTeamId());
            });
    assertThat(teamsByRound).hasSize(2 * (teamCount - 1));
    teamsByRound
        .values()
        .forEach(roundTeams -> assertThat(new HashSet<>(roundTeams)).hasSize(teamCount));
  }

  private static void assertFirstHalfPairsReverseInTheSecondHalf(
      FixtureGeneration generated, List<Round> rounds) {
    int half = rounds.size() / 2;
    Map<UnorderedPair, List<Fixture>> fixturesByPair = new HashMap<>();
    for (Fixture fixture : generated.fixtures()) {
      fixturesByPair
          .computeIfAbsent(
              UnorderedPair.of(fixture.homeTeamId(), fixture.awayTeamId()),
              ignored -> new ArrayList<>())
          .add(fixture);
    }
    fixturesByPair
        .values()
        .forEach(
            pairFixtures -> {
              assertThat(pairFixtures).hasSize(2);
              Fixture firstLeg =
                  pairFixtures.stream()
                      .filter(
                          fixture ->
                              roundNumber(rounds, generated.roundHints().get(fixture.id())) <= half)
                      .findFirst()
                      .orElseThrow();
              Fixture returnLeg =
                  pairFixtures.stream()
                      .filter(fixture -> !fixture.id().equals(firstLeg.id()))
                      .findFirst()
                      .orElseThrow();
              assertThat(returnLeg.homeTeamId()).isEqualTo(firstLeg.awayTeamId());
              assertThat(returnLeg.awayTeamId()).isEqualTo(firstLeg.homeTeamId());
              assertThat(roundNumber(rounds, generated.roundHints().get(returnLeg.id())))
                  .isGreaterThan(half);
            });
  }

  private static int roundNumber(List<Round> rounds, com.framesync.domain.Ids.RoundId roundId) {
    return rounds.stream()
        .filter(round -> round.id().equals(roundId))
        .findFirst()
        .orElseThrow()
        .number();
  }

  private record UnorderedPair(TeamId first, TeamId second) {
    private static UnorderedPair of(TeamId left, TeamId right) {
      return left.value().compareTo(right.value()) < 0
          ? new UnorderedPair(left, right)
          : new UnorderedPair(right, left);
    }
  }
}
