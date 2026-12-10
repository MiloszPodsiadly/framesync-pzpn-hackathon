package com.framesync.infrastructure.persistence.jdbc;

import com.framesync.application.port.out.PlanningProblemRepository;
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
import com.framesync.domain.Ids.VenueUnavailabilityId;
import com.framesync.domain.KickoffSlot;
import com.framesync.domain.Participation;
import com.framesync.domain.PlanningProblem;
import com.framesync.domain.Round;
import com.framesync.domain.RoundWindow;
import com.framesync.domain.Season;
import com.framesync.domain.Team;
import com.framesync.domain.TeamCategory;
import com.framesync.domain.TeamVenue;
import com.framesync.domain.TimeInterval;
import com.framesync.domain.Venue;
import com.framesync.domain.VenueRole;
import com.framesync.domain.VenueUnavailability;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcPlanningProblemRepository implements PlanningProblemRepository {
  private static final String FIND_HEADER =
      """
      SELECT c.competition_id, c.code, c.name, c.competition_type, c.data_status,
             s.season_id, s.name AS season_name, s.starts_on, s.ends_on,
             s.business_zone, s.provenance, cs.competition_season_id
      FROM framesync.competition_seasons cs
      JOIN framesync.competitions c ON c.competition_id = cs.competition_id
      JOIN framesync.seasons s ON s.season_id = cs.season_id
      WHERE cs.competition_season_id = :editionId
      """;

  private final JdbcClient jdbcClient;

  public JdbcPlanningProblemRepository(JdbcClient jdbcClient) {
    this.jdbcClient = jdbcClient;
  }

  @Override
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Optional<PlanningProblem> findByCompetitionSeasonId(CompetitionSeasonId editionId) {
    Optional<Header> headerResult =
        jdbcClient
            .sql(FIND_HEADER)
            .param("editionId", editionId.value())
            .query(
                (resultSet, rowNumber) -> {
                  CompetitionId competitionId =
                      new CompetitionId(resultSet.getString("competition_id"));
                  SeasonId seasonId = new SeasonId(resultSet.getString("season_id"));
                  CompetitionSeasonId competitionSeasonId =
                      new CompetitionSeasonId(resultSet.getString("competition_season_id"));
                  return new Header(
                      new Competition(
                          competitionId,
                          new CompetitionCode(resultSet.getString("code")),
                          resultSet.getString("name"),
                          CompetitionType.valueOf(resultSet.getString("competition_type")),
                          CompetitionDataStatus.valueOf(resultSet.getString("data_status"))),
                      new Season(
                          seasonId,
                          resultSet.getString("season_name"),
                          resultSet.getObject("starts_on", LocalDate.class),
                          resultSet.getObject("ends_on", LocalDate.class),
                          ZoneId.of(resultSet.getString("business_zone")),
                          DataProvenance.valueOf(resultSet.getString("provenance"))),
                      new CompetitionSeason(competitionSeasonId, competitionId, seasonId));
                })
            .optional();
    if (headerResult.isEmpty()) {
      return Optional.empty();
    }
    Header header = headerResult.orElseThrow();

    List<Club> clubs =
        query(
            """
            SELECT DISTINCT c.club_id, c.name, c.provenance
            FROM framesync.clubs c
            JOIN framesync.teams t ON t.club_id = c.club_id
            JOIN framesync.participations p ON p.team_id = t.team_id
            WHERE p.competition_season_id = :editionId
            ORDER BY c.club_id
            """,
            editionId,
            (resultSet, rowNumber) ->
                new Club(
                    new ClubId(resultSet.getString("club_id")),
                    resultSet.getString("name"),
                    DataProvenance.valueOf(resultSet.getString("provenance"))));

    List<Team> teams =
        query(
            """
            SELECT t.team_id, t.club_id, t.name, t.category
            FROM framesync.teams t
            JOIN framesync.participations p ON p.team_id = t.team_id
            WHERE p.competition_season_id = :editionId
            ORDER BY t.team_id
            """,
            editionId,
            (resultSet, rowNumber) ->
                new Team(
                    new TeamId(resultSet.getString("team_id")),
                    new ClubId(resultSet.getString("club_id")),
                    resultSet.getString("name"),
                    TeamCategory.valueOf(resultSet.getString("category"))));

    List<Participation> participations =
        query(
            """
            SELECT participation_id, competition_season_id, team_id
            FROM framesync.participations
            WHERE competition_season_id = :editionId
            ORDER BY team_id
            """,
            editionId,
            (resultSet, rowNumber) ->
                new Participation(
                    new ParticipationId(resultSet.getString("participation_id")),
                    new CompetitionSeasonId(resultSet.getString("competition_season_id")),
                    new TeamId(resultSet.getString("team_id"))));

    List<Venue> venues =
        query(
            """
            SELECT DISTINCT v.venue_id, v.name, v.time_zone
            FROM framesync.venues v
            WHERE EXISTS (
                SELECT 1 FROM framesync.team_venues tv
                WHERE tv.venue_id = v.venue_id AND tv.competition_season_id = :editionId
            ) OR EXISTS (
                SELECT 1 FROM framesync.venue_unavailabilities vu
                WHERE vu.venue_id = v.venue_id AND EXISTS (
                    SELECT 1 FROM framesync.team_venues tv
                    WHERE tv.venue_id = vu.venue_id AND tv.competition_season_id = :editionId
                )
            )
            ORDER BY v.venue_id
            """,
            editionId,
            (resultSet, rowNumber) ->
                new Venue(
                    new VenueId(resultSet.getString("venue_id")),
                    resultSet.getString("name"),
                    ZoneId.of(resultSet.getString("time_zone"))));

    List<TeamVenue> teamVenues =
        query(
            """
            SELECT team_venue_id, competition_season_id, team_id, venue_id, role
            FROM framesync.team_venues
            WHERE competition_season_id = :editionId
            ORDER BY team_id, role
            """,
            editionId,
            (resultSet, rowNumber) ->
                new TeamVenue(
                    new TeamVenueId(resultSet.getString("team_venue_id")),
                    new CompetitionSeasonId(resultSet.getString("competition_season_id")),
                    new TeamId(resultSet.getString("team_id")),
                    new VenueId(resultSet.getString("venue_id")),
                    VenueRole.valueOf(resultSet.getString("role"))));

    List<Round> rounds =
        query(
            """
            SELECT round_id, competition_season_id, round_number
            FROM framesync.rounds
            WHERE competition_season_id = :editionId
            ORDER BY round_number
            """,
            editionId,
            (resultSet, rowNumber) ->
                new Round(
                    new RoundId(resultSet.getString("round_id")),
                    new CompetitionSeasonId(resultSet.getString("competition_season_id")),
                    resultSet.getInt("round_number")));

    Map<RoundId, List<KickoffSlot>> slotsByRound = loadKickoffSlots(editionId);
    List<RoundWindow> roundWindows =
        query(
            """
            SELECT rw.round_id, rw.starts_at, rw.ends_at
            FROM framesync.round_windows rw
            JOIN framesync.rounds r ON r.round_id = rw.round_id
            WHERE r.competition_season_id = :editionId
            ORDER BY r.round_number
            """,
            editionId,
            (resultSet, rowNumber) -> {
              RoundId roundId = new RoundId(resultSet.getString("round_id"));
              return new RoundWindow(
                  roundId,
                  resultSet.getObject("starts_at", OffsetDateTime.class).toInstant(),
                  resultSet.getObject("ends_at", OffsetDateTime.class).toInstant(),
                  slotsByRound.getOrDefault(roundId, List.of()));
            });

    List<Fixture> fixtures =
        query(
            """
            SELECT fixture_id, competition_season_id, home_team_id, away_team_id
            FROM framesync.fixtures
            WHERE competition_season_id = :editionId
            ORDER BY home_team_id, away_team_id
            """,
            editionId,
            (resultSet, rowNumber) ->
                new Fixture(
                    new FixtureId(resultSet.getString("fixture_id")),
                    new CompetitionSeasonId(resultSet.getString("competition_season_id")),
                    new TeamId(resultSet.getString("home_team_id")),
                    new TeamId(resultSet.getString("away_team_id"))));

    List<VenueUnavailability> unavailabilities =
        query(
            """
            SELECT DISTINCT vu.venue_unavailability_id, vu.venue_id, vu.starts_at, vu.ends_at
            FROM framesync.venue_unavailabilities vu
            JOIN framesync.team_venues tv ON tv.venue_id = vu.venue_id
            WHERE tv.competition_season_id = :editionId
            ORDER BY vu.starts_at, vu.venue_unavailability_id
            """,
            editionId,
            (resultSet, rowNumber) ->
                new VenueUnavailability(
                    new VenueUnavailabilityId(resultSet.getString("venue_unavailability_id")),
                    new VenueId(resultSet.getString("venue_id")),
                    new TimeInterval(
                        resultSet.getObject("starts_at", OffsetDateTime.class).toInstant(),
                        resultSet.getObject("ends_at", OffsetDateTime.class).toInstant())));

    int matchDurationMinutes =
        jdbcClient
            .sql(
                "SELECT match_duration_minutes FROM framesync.planning_configuration WHERE competition_season_id = :editionId")
            .param("editionId", editionId.value())
            .query(Integer.class)
            .single();

    return Optional.of(
        new PlanningProblem(
            header.competition(),
            header.season(),
            header.competitionSeason(),
            clubs,
            teams,
            participations,
            venues,
            teamVenues,
            rounds,
            roundWindows,
            fixtures,
            unavailabilities,
            Duration.ofMinutes(matchDurationMinutes)));
  }

  private Map<RoundId, List<KickoffSlot>> loadKickoffSlots(CompetitionSeasonId editionId) {
    List<SlotRow> rows =
        query(
            """
            SELECT ks.round_id, ks.kickoff_at, ks.local_date, ks.local_time,
                   ks.time_zone, ks.offset_seconds
            FROM framesync.kickoff_slots ks
            JOIN framesync.rounds r ON r.round_id = ks.round_id
            WHERE r.competition_season_id = :editionId
            ORDER BY r.round_number, ks.kickoff_at
            """,
            editionId,
            (resultSet, rowNumber) ->
                new SlotRow(
                    new RoundId(resultSet.getString("round_id")),
                    resultSet.getObject("kickoff_at", OffsetDateTime.class).toInstant(),
                    resultSet.getObject("local_date", LocalDate.class),
                    resultSet.getObject("local_time", LocalTime.class),
                    ZoneId.of(resultSet.getString("time_zone")),
                    ZoneOffset.ofTotalSeconds(resultSet.getInt("offset_seconds"))));

    Map<RoundId, List<KickoffSlot>> slotsByRound = new HashMap<>();
    for (SlotRow row : rows) {
      KickoffSlot slot =
          KickoffSlot.fromLocal(
              LocalDateTime.of(row.localDate(), row.localTime()), row.zoneId(), row.offset());
      if (!slot.kickoffAt().equals(row.kickoffAt())) {
        throw new IllegalStateException(
            "Stored kickoff instant does not match its local time and offset");
      }
      slotsByRound.computeIfAbsent(row.roundId(), ignored -> new ArrayList<>()).add(slot);
    }
    return slotsByRound;
  }

  private <T> List<T> query(String sql, CompetitionSeasonId editionId, RowMapper<T> rowMapper) {
    return jdbcClient.sql(sql).param("editionId", editionId.value()).query(rowMapper).list();
  }

  private record Header(
      Competition competition, Season season, CompetitionSeason competitionSeason) {}

  private record SlotRow(
      RoundId roundId,
      Instant kickoffAt,
      LocalDate localDate,
      LocalTime localTime,
      ZoneId zoneId,
      ZoneOffset offset) {}
}
