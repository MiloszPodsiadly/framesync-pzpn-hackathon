package com.framesync.scheduling;

import com.framesync.domain.Fixture;
import com.framesync.domain.Ids.CompetitionSeasonId;
import com.framesync.domain.Ids.FixtureId;
import com.framesync.domain.Ids.RoundId;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.Round;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class FixtureGenerator {
  public FixtureGeneration generate(
      CompetitionSeasonId competitionSeasonId, List<TeamId> teamIds, List<Round> rounds) {
    Objects.requireNonNull(competitionSeasonId, "competitionSeasonId");
    Objects.requireNonNull(teamIds, "teamIds");
    List<TeamId> teams =
        teamIds.stream()
            .peek(teamId -> Objects.requireNonNull(teamId, "teamId"))
            .sorted(java.util.Comparator.comparing(TeamId::value))
            .toList();
    if (teams.size() < 2) {
      throw new IllegalArgumentException("At least two teams are required to generate fixtures");
    }
    if (teams.size() % 2 != 0) {
      throw new UnsupportedOperationException(
          "Odd team counts are not supported by this fixture generator");
    }
    if (teams.stream().distinct().count() != teams.size()) {
      throw new IllegalArgumentException("Team identifiers must be unique");
    }
    Objects.requireNonNull(rounds, "rounds");
    List<Round> orderedRounds =
        rounds.stream().sorted(java.util.Comparator.comparingInt(Round::number)).toList();
    int expectedRoundCount = 2 * (teams.size() - 1);
    if (orderedRounds.size() != expectedRoundCount
        || orderedRounds.stream().map(Round::number).distinct().count() != expectedRoundCount
        || orderedRounds.stream().map(Round::id).distinct().count() != expectedRoundCount
        || java.util.stream.IntStream.range(0, orderedRounds.size())
            .anyMatch(index -> orderedRounds.get(index).number() != index + 1)
        || orderedRounds.stream()
            .anyMatch(round -> !round.competitionSeasonId().equals(competitionSeasonId))) {
      throw new IllegalArgumentException(
          "Double round-robin needs " + expectedRoundCount + " unique rounds in the same edition");
    }

    List<TeamId> rotation = new ArrayList<>(teams);
    List<Pair> firstHalf = new ArrayList<>();
    for (int roundIndex = 0; roundIndex < teams.size() - 1; roundIndex++) {
      List<Pair> roundPairs = new ArrayList<>();
      for (int pairIndex = 0; pairIndex < teams.size() / 2; pairIndex++) {
        TeamId left = rotation.get(pairIndex);
        TeamId right = rotation.get(teams.size() - 1 - pairIndex);
        boolean leftHosts = (roundIndex + pairIndex) % 2 == 0;
        roundPairs.add(leftHosts ? new Pair(left, right) : new Pair(right, left));
      }
      firstHalf.addAll(roundPairs);
      if (roundIndex < teams.size() - 2) {
        TeamId last = rotation.removeLast();
        rotation.add(1, last);
      }
    }

    List<Fixture> fixtures = new ArrayList<>(teams.size() * (teams.size() - 1));
    Map<FixtureId, RoundId> hints = new HashMap<>();
    int halfLength = teams.size() - 1;
    for (int roundIndex = 0; roundIndex < halfLength; roundIndex++) {
      RoundId firstRoundId = orderedRounds.get(roundIndex).id();
      RoundId returnRoundId = orderedRounds.get(roundIndex + halfLength).id();
      for (Pair pair :
          firstHalf.subList(
              roundIndex * (teams.size() / 2), (roundIndex + 1) * (teams.size() / 2))) {
        Fixture firstLeg = Fixture.withStableId(competitionSeasonId, pair.home(), pair.away());
        Fixture returnLeg = Fixture.withStableId(competitionSeasonId, pair.away(), pair.home());
        fixtures.add(firstLeg);
        fixtures.add(returnLeg);
        hints.put(firstLeg.id(), firstRoundId);
        hints.put(returnLeg.id(), returnRoundId);
      }
    }
    fixtures.sort(
        java.util.Comparator.comparing((Fixture fixture) -> fixture.homeTeamId().value())
            .thenComparing(fixture -> fixture.awayTeamId().value()));
    return new FixtureGeneration(fixtures, hints);
  }

  private record Pair(TeamId home, TeamId away) {}
}
