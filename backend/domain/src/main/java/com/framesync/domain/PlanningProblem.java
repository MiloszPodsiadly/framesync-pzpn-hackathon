package com.framesync.domain;

import com.framesync.domain.Ids.CompetitionSeasonId;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.Ids.VenueId;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public record PlanningProblem(
    Competition competition,
    Season season,
    CompetitionSeason competitionSeason,
    List<Club> clubs,
    List<Team> teams,
    List<Participation> participations,
    List<Venue> venues,
    List<TeamVenue> teamVenues,
    List<Round> rounds,
    List<RoundWindow> roundWindows,
    List<Fixture> fixtures,
    List<VenueUnavailability> venueUnavailabilities,
    Duration matchDuration) {
  public PlanningProblem {
    Objects.requireNonNull(competition, "competition");
    Objects.requireNonNull(season, "season");
    Objects.requireNonNull(competitionSeason, "competitionSeason");
    if (!competition.id().equals(competitionSeason.competitionId())
        || !season.id().equals(competitionSeason.seasonId())) {
      throw new IllegalArgumentException(
          "Competition season must reference the supplied competition and season");
    }
    if (competition.type() == CompetitionType.DEMONSTRATION
        && season.provenance() != DataProvenance.DEMO_SIMULATED) {
      throw new IllegalArgumentException(
          "Demonstration competition seasons must be marked simulated");
    }
    if (matchDuration == null || matchDuration.isNegative() || matchDuration.isZero()) {
      throw new IllegalArgumentException("Match duration must be positive");
    }

    CompetitionSeasonId editionId = competitionSeason.id();
    clubs = DomainRules.immutableUnique(clubs, Club::id, "clubs");
    teams = DomainRules.immutableUnique(teams, Team::id, "teams");
    participations =
        DomainRules.immutableUnique(participations, Participation::id, "participations");
    venues = DomainRules.immutableUnique(venues, Venue::id, "venues");
    teamVenues = DomainRules.immutableUnique(teamVenues, TeamVenue::id, "teamVenues");
    rounds = DomainRules.immutableUnique(rounds, Round::id, "rounds");
    roundWindows = DomainRules.immutableUnique(roundWindows, RoundWindow::roundId, "roundWindows");
    fixtures = DomainRules.immutableUnique(fixtures, Fixture::id, "fixtures");
    venueUnavailabilities =
        DomainRules.immutableUnique(
            venueUnavailabilities, VenueUnavailability::id, "venueUnavailabilities");

    Set<com.framesync.domain.Ids.ClubId> clubIds = new HashSet<>();
    clubs.forEach(club -> clubIds.add(club.id()));
    Set<TeamId> teamIds = new HashSet<>();
    teams.forEach(
        team -> {
          if (!clubIds.contains(team.clubId())) {
            throw new IllegalArgumentException(
                "Team references a club outside this planning problem: " + team.id());
          }
          teamIds.add(team.id());
        });
    if (teamIds.isEmpty()) {
      throw new IllegalArgumentException("Planning problem must include at least one team");
    }

    Set<TeamId> participatingTeamIds = new HashSet<>();
    Set<TeamId> participationTeams = new HashSet<>();
    for (Participation participation : participations) {
      requireEdition(participation.competitionSeasonId(), editionId, "participation");
      if (!teamIds.contains(participation.teamId())) {
        throw new IllegalArgumentException(
            "Participation references an unknown team: " + participation.teamId());
      }
      if (!participationTeams.add(participation.teamId())) {
        throw new IllegalArgumentException("Team has duplicate participation in this edition");
      }
      participatingTeamIds.add(participation.teamId());
    }
    if (!participatingTeamIds.equals(teamIds)) {
      throw new IllegalArgumentException(
          "Every planning team must participate in this competition season");
    }

    Set<VenueId> venueIds = new HashSet<>();
    venues.forEach(venue -> venueIds.add(venue.id()));
    Set<TeamId> nominalVenueTeams = new HashSet<>();
    for (TeamVenue teamVenue : teamVenues) {
      requireEdition(teamVenue.competitionSeasonId(), editionId, "team venue");
      if (!teamIds.contains(teamVenue.teamId()) || !venueIds.contains(teamVenue.venueId())) {
        throw new IllegalArgumentException("Team venue references an unknown team or venue");
      }
      if (teamVenue.role() == VenueRole.NOMINAL_HOME
          && !nominalVenueTeams.add(teamVenue.teamId())) {
        throw new IllegalArgumentException(
            "A team can have only one nominal home venue per edition");
      }
    }
    if (!nominalVenueTeams.equals(teamIds)) {
      throw new IllegalArgumentException("Every planning team must have one nominal home venue");
    }

    Set<Integer> roundNumbers = new HashSet<>();
    Set<com.framesync.domain.Ids.RoundId> roundIds = new HashSet<>();
    for (Round round : rounds) {
      requireEdition(round.competitionSeasonId(), editionId, "round");
      if (!roundNumbers.add(round.number())) {
        throw new IllegalArgumentException("Round numbers must be unique within the edition");
      }
      roundIds.add(round.id());
    }
    if (roundIds.isEmpty()) {
      throw new IllegalArgumentException("Planning problem must include at least one round");
    }
    Set<com.framesync.domain.Ids.RoundId> windowRoundIds = new HashSet<>();
    for (RoundWindow window : roundWindows) {
      if (!roundIds.contains(window.roundId())) {
        throw new IllegalArgumentException(
            "Round window references a round outside this planning problem");
      }
      for (KickoffSlot slot : window.kickoffSlots()) {
        if (!slot.zoneId().equals(season.businessZone())) {
          throw new IllegalArgumentException("Kickoff slot must use the season business time zone");
        }
        if (slot.localDateTime().toLocalDate().isBefore(season.startsOn())
            || slot.localDateTime().toLocalDate().isAfter(season.endsOn())) {
          throw new IllegalArgumentException("Kickoff slot must fall inside the season date range");
        }
      }
      windowRoundIds.add(window.roundId());
    }
    if (!windowRoundIds.equals(roundIds)) {
      throw new IllegalArgumentException("Every planning round must have exactly one time window");
    }

    Set<List<TeamId>> directionalPairs = new HashSet<>();
    for (Fixture fixture : fixtures) {
      requireEdition(fixture.competitionSeasonId(), editionId, "fixture");
      if (!teamIds.contains(fixture.homeTeamId()) || !teamIds.contains(fixture.awayTeamId())) {
        throw new IllegalArgumentException(
            "Fixture references a team outside this edition: " + fixture.id());
      }
      if (!directionalPairs.add(List.of(fixture.homeTeamId(), fixture.awayTeamId()))) {
        throw new IllegalArgumentException("Duplicate directed fixture for a team pair");
      }
    }
    if (fixtures.isEmpty()) {
      throw new IllegalArgumentException("Planning problem must include at least one fixture");
    }

    for (VenueUnavailability unavailable : venueUnavailabilities) {
      if (!venueIds.contains(unavailable.venueId())) {
        throw new IllegalArgumentException("Venue unavailability references an unknown venue");
      }
    }
  }

  private static void requireEdition(
      CompetitionSeasonId actual, CompetitionSeasonId expected, String entity) {
    if (!expected.equals(actual)) {
      throw new IllegalArgumentException(entity + " belongs to another competition season");
    }
  }
}
