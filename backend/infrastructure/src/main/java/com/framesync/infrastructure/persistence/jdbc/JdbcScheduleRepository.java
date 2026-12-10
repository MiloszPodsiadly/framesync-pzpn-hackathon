package com.framesync.infrastructure.persistence.jdbc;

import com.framesync.application.port.out.ScheduleRepository;
import com.framesync.domain.Ids.CompetitionSeasonId;
import com.framesync.domain.Ids.FixtureId;
import com.framesync.domain.Ids.RoundId;
import com.framesync.domain.Ids.ScheduleId;
import com.framesync.domain.Ids.VenueId;
import com.framesync.domain.KickoffSlot;
import com.framesync.domain.MatchAssignment;
import com.framesync.domain.Schedule;
import com.framesync.domain.SolverStatus;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Repository
public class JdbcScheduleRepository implements ScheduleRepository {
  private static final String INSERT_SCHEDULE =
      """
      INSERT INTO framesync.schedules
          (schedule_id, competition_season_id, created_at, solver_status,
           candidate_count, solver_duration_nanos)
      VALUES (:scheduleId, :editionId, :createdAt, :solverStatus,
              :candidateCount, :solverDurationNanos)
      """;
  private static final String INSERT_ASSIGNMENT =
      """
      INSERT INTO framesync.schedule_assignments
          (schedule_id, competition_season_id, fixture_id, round_id, kickoff_slot_id,
           venue_id, occupied_duration_seconds)
      VALUES (:scheduleId, :editionId, :fixtureId, :roundId, :kickoffSlotId,
              :venueId, :durationSeconds)
      """;
  private static final String SELECT_SCHEDULE_HEADERS =
      """
      SELECT schedule_id, competition_season_id, created_at, solver_status,
             candidate_count, solver_duration_nanos
      FROM framesync.schedules
      """;
  private static final String FIND_LATEST =
      SELECT_SCHEDULE_HEADERS
          + " WHERE competition_season_id = :editionId ORDER BY schedule_order DESC LIMIT 1";
  private static final String FIND_ALL =
      SELECT_SCHEDULE_HEADERS
          + " WHERE competition_season_id = :editionId ORDER BY schedule_order DESC";
  private static final String FIND_BY_ID =
      SELECT_SCHEDULE_HEADERS + " WHERE schedule_id = :scheduleId";
  private static final String FIND_ASSIGNMENTS =
      """
      SELECT sa.fixture_id, sa.round_id, ks.local_date, ks.local_time,
             ks.time_zone, ks.offset_seconds, ks.kickoff_at, sa.venue_id,
             sa.occupied_duration_seconds
      FROM framesync.schedule_assignments sa
      JOIN framesync.kickoff_slots ks
        ON ks.kickoff_slot_id = sa.kickoff_slot_id AND ks.round_id = sa.round_id
      WHERE sa.schedule_id = :scheduleId AND sa.competition_season_id = :editionId
      ORDER BY sa.fixture_id
      """;

  private final JdbcClient jdbcClient;
  private final TransactionTemplate transactionTemplate;

  public JdbcScheduleRepository(
      JdbcClient jdbcClient, PlatformTransactionManager transactionManager) {
    this.jdbcClient = jdbcClient;
    this.transactionTemplate = new TransactionTemplate(transactionManager);
  }

  @Override
  public void save(Schedule schedule) {
    transactionTemplate.executeWithoutResult(
        transactionStatus -> {
          jdbcClient
              .sql(INSERT_SCHEDULE)
              .param("scheduleId", schedule.id().value())
              .param("editionId", schedule.competitionSeasonId().value())
              .param("createdAt", OffsetDateTime.ofInstant(schedule.createdAt(), ZoneOffset.UTC))
              .param("solverStatus", schedule.solverStatus().name())
              .param("candidateCount", schedule.candidateCount())
              .param("solverDurationNanos", schedule.solverDuration().toNanos())
              .update();
          for (MatchAssignment assignment : schedule.assignments()) {
            String kickoffSlotId = findKickoffSlotId(assignment);
            jdbcClient
                .sql(INSERT_ASSIGNMENT)
                .param("scheduleId", schedule.id().value())
                .param("editionId", schedule.competitionSeasonId().value())
                .param("fixtureId", assignment.fixtureId().value())
                .param("roundId", assignment.roundId().value())
                .param("kickoffSlotId", kickoffSlotId)
                .param("venueId", assignment.venueId().value())
                .param("durationSeconds", assignment.occupiedDuration().toSeconds())
                .update();
          }
        });
  }

  @Override
  public List<Schedule> findAllByCompetitionSeasonId(CompetitionSeasonId editionId) {
    return jdbcClient
        .sql(FIND_ALL)
        .param("editionId", editionId.value())
        .query(scheduleHeaderRowMapper())
        .list()
        .stream()
        .map(this::loadSchedule)
        .toList();
  }

  @Override
  public Optional<Schedule> findById(ScheduleId scheduleId) {
    return jdbcClient
        .sql(FIND_BY_ID)
        .param("scheduleId", scheduleId.value())
        .query(scheduleHeaderRowMapper())
        .optional()
        .map(this::loadSchedule);
  }

  @Override
  public Optional<Schedule> findLatestByCompetitionSeasonId(CompetitionSeasonId editionId) {
    return jdbcClient
        .sql(FIND_LATEST)
        .param("editionId", editionId.value())
        .query(scheduleHeaderRowMapper())
        .optional()
        .map(this::loadSchedule);
  }

  private Schedule loadSchedule(ScheduleHeader header) {
    List<MatchAssignment> assignments =
        jdbcClient
            .sql(FIND_ASSIGNMENTS)
            .param("scheduleId", header.id().value())
            .param("editionId", header.competitionSeasonId().value())
            .query(assignmentRowMapper())
            .list();
    return new Schedule(
        header.id(),
        header.competitionSeasonId(),
        header.createdAt(),
        assignments,
        header.solverStatus(),
        header.candidateCount(),
        header.solverDuration());
  }

  private static RowMapper<ScheduleHeader> scheduleHeaderRowMapper() {
    return (resultSet, rowNumber) ->
        new ScheduleHeader(
            new ScheduleId(resultSet.getString("schedule_id")),
            new CompetitionSeasonId(resultSet.getString("competition_season_id")),
            resultSet.getObject("created_at", OffsetDateTime.class).toInstant(),
            SolverStatus.valueOf(resultSet.getString("solver_status")),
            resultSet.getInt("candidate_count"),
            Duration.ofNanos(resultSet.getLong("solver_duration_nanos")));
  }

  private String findKickoffSlotId(MatchAssignment assignment) {
    return jdbcClient
        .sql(
            """
            SELECT kickoff_slot_id
            FROM framesync.kickoff_slots
            WHERE round_id = :roundId AND kickoff_at = :kickoffAt
            """)
        .param("roundId", assignment.roundId().value())
        .param(
            "kickoffAt", OffsetDateTime.ofInstant(assignment.kickoff().kickoffAt(), ZoneOffset.UTC))
        .query(String.class)
        .single();
  }

  private static RowMapper<MatchAssignment> assignmentRowMapper() {
    return (resultSet, rowNumber) -> {
      ZoneId zoneId = ZoneId.of(resultSet.getString("time_zone"));
      KickoffSlot kickoff =
          KickoffSlot.fromLocal(
              LocalDateTime.of(
                  resultSet.getObject("local_date", LocalDate.class),
                  resultSet.getObject("local_time", LocalTime.class)),
              zoneId,
              ZoneOffset.ofTotalSeconds(resultSet.getInt("offset_seconds")));
      Instant persistedInstant =
          resultSet.getObject("kickoff_at", OffsetDateTime.class).toInstant();
      if (!kickoff.kickoffAt().equals(persistedInstant)) {
        throw new IllegalStateException(
            "Persisted kickoff slot local time does not match its instant");
      }
      return new MatchAssignment(
          new FixtureId(resultSet.getString("fixture_id")),
          new RoundId(resultSet.getString("round_id")),
          kickoff,
          new VenueId(resultSet.getString("venue_id")),
          Duration.ofSeconds(resultSet.getLong("occupied_duration_seconds")));
    };
  }

  private record ScheduleHeader(
      ScheduleId id,
      CompetitionSeasonId competitionSeasonId,
      Instant createdAt,
      SolverStatus solverStatus,
      int candidateCount,
      Duration solverDuration) {}
}
