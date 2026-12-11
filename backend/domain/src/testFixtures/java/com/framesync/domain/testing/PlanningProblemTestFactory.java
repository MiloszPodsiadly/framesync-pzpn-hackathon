package com.framesync.domain.testing;

import com.framesync.domain.Club;
import com.framesync.domain.Competition;
import com.framesync.domain.CompetitionCode;
import com.framesync.domain.CompetitionDataStatus;
import com.framesync.domain.CompetitionSeason;
import com.framesync.domain.CompetitionType;
import com.framesync.domain.DataProvenance;
import com.framesync.domain.Fixture;
import com.framesync.domain.Ids.ClubId;
import com.framesync.domain.Ids.CompetitionId;
import com.framesync.domain.Ids.CompetitionSeasonId;
import com.framesync.domain.Ids.FixtureId;
import com.framesync.domain.Ids.ParticipationId;
import com.framesync.domain.Ids.RoundId;
import com.framesync.domain.Ids.SeasonId;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.Ids.TeamVenueId;
import com.framesync.domain.Ids.VenueId;
import com.framesync.domain.KickoffSlot;
import com.framesync.domain.Participation;
import com.framesync.domain.PlanningProblem;
import com.framesync.domain.Round;
import com.framesync.domain.RoundWindow;
import com.framesync.domain.Season;
import com.framesync.domain.Team;
import com.framesync.domain.TeamCategory;
import com.framesync.domain.TeamVenue;
import com.framesync.domain.Venue;
import com.framesync.domain.VenueRole;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

public final class PlanningProblemTestFactory {
  private static final ZoneId ZONE = ZoneId.of("UTC");

  private PlanningProblemTestFactory() {}

  public static PlanningProblem forEvenTeamCount(int teamCount) {
    if (teamCount < 2 || teamCount % 2 != 0) {
      throw new IllegalArgumentException(
          "Test planning problems require an even team count of at least two");
    }

    CompetitionId competitionId = new CompetitionId("test-competition-" + teamCount);
    SeasonId seasonId = new SeasonId("test-season-" + teamCount);
    CompetitionSeasonId editionId = new CompetitionSeasonId("test-edition-" + teamCount);
    Competition competition =
        new Competition(
            competitionId,
            new CompetitionCode("TEST_COMP_" + teamCount),
            "Test competition " + teamCount,
            CompetitionType.DEMONSTRATION,
            CompetitionDataStatus.SIMULATED_SEASON_AVAILABLE);
    LocalDate startsOn = LocalDate.of(2027, 1, 2);
    int roundCount = 2 * (teamCount - 1);
    Season season =
        new Season(
            seasonId,
            "Test season " + teamCount,
            startsOn,
            startsOn.plusWeeks(roundCount),
            ZONE,
            DataProvenance.DEMO_SIMULATED);
    CompetitionSeason competitionSeason = new CompetitionSeason(editionId, competitionId, seasonId);

    List<Club> clubs = new ArrayList<>();
    List<Team> teams = new ArrayList<>();
    List<Participation> participations = new ArrayList<>();
    List<Venue> venues = new ArrayList<>();
    List<TeamVenue> teamVenues = new ArrayList<>();
    for (int index = 1; index <= teamCount; index++) {
      String suffix = "%02d".formatted(index);
      ClubId clubId = new ClubId("test-club-" + teamCount + "-" + suffix);
      TeamId teamId = new TeamId("test-team-" + teamCount + "-" + suffix);
      VenueId venueId = new VenueId("test-venue-" + teamCount + "-" + suffix);
      clubs.add(new Club(clubId, "Test club " + suffix, DataProvenance.DEMO_SIMULATED));
      teams.add(new Team(teamId, clubId, "Test team " + suffix, TeamCategory.FIRST_TEAM));
      participations.add(
          new Participation(
              new ParticipationId("test-participation-" + teamCount + "-" + suffix),
              editionId,
              teamId));
      venues.add(new Venue(venueId, "Test venue " + suffix, ZONE));
      teamVenues.add(
          new TeamVenue(
              new TeamVenueId("test-team-venue-" + teamCount + "-" + suffix),
              editionId,
              teamId,
              venueId,
              VenueRole.NOMINAL_HOME));
    }

    List<Round> rounds = new ArrayList<>();
    List<RoundWindow> windows = new ArrayList<>();
    for (int number = 1; number <= roundCount; number++) {
      RoundId roundId = new RoundId("test-round-" + teamCount + "-" + number);
      LocalDate date = startsOn.plusWeeks(number - 1L);
      KickoffSlot first =
          KickoffSlot.fromLocal(LocalDateTime.of(date, java.time.LocalTime.NOON), ZONE);
      KickoffSlot second =
          KickoffSlot.fromLocal(LocalDateTime.of(date.plusDays(1), java.time.LocalTime.NOON), ZONE);
      Instant opensAt = date.atStartOfDay(ZONE).toInstant();
      Instant closesAt = date.plusDays(2).atStartOfDay(ZONE).toInstant();
      rounds.add(new Round(roundId, editionId, number));
      windows.add(new RoundWindow(roundId, opensAt, closesAt, List.of(first, second)));
    }

    List<Fixture> fixtures = new ArrayList<>();
    for (Team home : teams) {
      for (Team away : teams) {
        if (!home.id().equals(away.id())) {
          Fixture generated = Fixture.withStableId(editionId, home.id(), away.id());
          fixtures.add(
              new Fixture(new FixtureId(generated.id().value()), editionId, home.id(), away.id()));
        }
      }
    }

    return new PlanningProblem(
        competition,
        season,
        competitionSeason,
        clubs,
        teams,
        participations,
        venues,
        teamVenues,
        rounds,
        windows,
        fixtures,
        List.of(),
        Duration.ofMinutes(120));
  }
}
