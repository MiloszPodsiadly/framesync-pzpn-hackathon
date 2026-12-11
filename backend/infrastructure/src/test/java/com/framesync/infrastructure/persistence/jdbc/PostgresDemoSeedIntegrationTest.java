package com.framesync.infrastructure.persistence.jdbc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.framesync.application.validation.ScheduleValidator;
import com.framesync.domain.CompetitionDataStatus;
import com.framesync.domain.CompetitionType;
import com.framesync.domain.Fixture;
import com.framesync.domain.Ids.CompetitionSeasonId;
import com.framesync.domain.Ids.FixtureId;
import com.framesync.domain.Ids.ScheduleId;
import com.framesync.domain.Ids.VenueUnavailabilityId;
import com.framesync.domain.MatchAssignment;
import com.framesync.domain.PlanningProblem;
import com.framesync.domain.Schedule;
import com.framesync.domain.SchedulingResult;
import com.framesync.domain.SolverStatus;
import com.framesync.domain.TimeInterval;
import com.framesync.domain.VenueRole;
import com.framesync.domain.VenueUnavailability;
import com.framesync.scheduling.CpSatScheduleSolver;
import com.framesync.scheduling.SolverOptions;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

class PostgresDemoSeedIntegrationTest {
  private static PostgreSQLContainer postgresContainer;
  private static String adminJdbcUrl;
  private static String databaseName;
  private static String username;
  private static String password;
  private static DriverManagerDataSource dataSource;
  private static Flyway flyway;

  @BeforeAll
  static void setUpDatabase() throws Exception {
    String configuredJdbcUrl = System.getenv("FRAMESYNC_TEST_JDBC_URL");
    if (configuredJdbcUrl == null || configuredJdbcUrl.isBlank()) {
      postgresContainer =
          new PostgreSQLContainer(DockerImageName.parse("postgres:19.0-bookworm"))
              .withDatabaseName("framesync_admin")
              .withUsername("framesync")
              .withPassword("framesync_test_only");
      postgresContainer.start();
      adminJdbcUrl = postgresContainer.getJdbcUrl();
      username = postgresContainer.getUsername();
      password = postgresContainer.getPassword();
    } else {
      adminJdbcUrl = configuredJdbcUrl;
      username = System.getenv().getOrDefault("FRAMESYNC_TEST_DB_USERNAME", "framesync");
      password = System.getenv().getOrDefault("FRAMESYNC_TEST_DB_PASSWORD", "framesync_local_only");
    }

    databaseName = "framesync_it_" + UUID.randomUUID().toString().replace("-", "");
    try (Connection connection = DriverManager.getConnection(adminJdbcUrl, username, password);
        Statement statement = connection.createStatement()) {
      statement.execute("CREATE DATABASE \"" + databaseName + "\"");
    }

    String jdbcUrl = databaseUrlFor(databaseName);
    dataSource = new DriverManagerDataSource();
    dataSource.setDriverClassName("org.postgresql.Driver");
    dataSource.setUrl(jdbcUrl);
    dataSource.setUsername(username);
    dataSource.setPassword(password);
    flyway =
        Flyway.configure()
            .dataSource(dataSource)
            .locations("classpath:db/migration")
            .schemas("framesync")
            .defaultSchema("framesync")
            .createSchemas(true)
            .load();
    flyway.migrate();
  }

  @AfterAll
  static void tearDownDatabase() throws Exception {
    if (databaseName != null && adminJdbcUrl != null) {
      try (Connection connection = DriverManager.getConnection(adminJdbcUrl, username, password);
          Statement statement = connection.createStatement()) {
        statement.execute("DROP DATABASE IF EXISTS \"" + databaseName + "\"");
      }
    }
    if (postgresContainer != null) {
      postgresContainer.stop();
    }
  }

  @Test
  void migratesAndLoadsTheDeterministicDemoProblemOnPostgres19() {
    assertThat(count("SELECT COUNT(*) FROM framesync.competitions")).isZero();
    flyway =
        Flyway.configure()
            .dataSource(dataSource)
            .locations("classpath:db/migration", "classpath:db/demo-migration")
            .schemas("framesync")
            .defaultSchema("framesync")
            .createSchemas(true)
            .outOfOrder(true)
            .load();
    flyway.migrate();

    JdbcClient jdbcClient = JdbcClient.create(dataSource);
    JdbcCompetitionCatalogRepository catalogRepository =
        new JdbcCompetitionCatalogRepository(jdbcClient);
    JdbcPlanningProblemRepository planningRepository =
        new JdbcPlanningProblemRepository(jdbcClient);

    var catalog = catalogRepository.findAll();
    assertThat(catalog).hasSize(4);
    assertThat(catalog)
        .filteredOn(competition -> competition.type() == CompetitionType.OFFICIAL_LEAGUE)
        .hasSize(3)
        .allSatisfy(
            competition ->
                assertThat(competition.dataStatus())
                    .isEqualTo(CompetitionDataStatus.NO_SEASON_DATA));

    PlanningProblem problem =
        planningRepository
            .findByCompetitionSeasonId(new CompetitionSeasonId("edition:demo-2027"))
            .orElseThrow();
    assertThat(problem.season().provenance().name()).isEqualTo("DEMO_SIMULATED");
    assertThat(problem.teams()).hasSize(4);
    assertThat(problem.clubs()).hasSize(4);
    assertThat(problem.venues()).hasSize(4);
    assertThat(problem.rounds()).hasSize(6);
    assertThat(problem.fixtures()).hasSize(12);
    assertThat(problem.matchDuration()).isEqualTo(Duration.ofMinutes(120));
    assertThat(problem.roundWindows())
        .allSatisfy(window -> assertThat(window.kickoffSlots()).hasSize(4));
    assertThat(problem.roundWindows())
        .allSatisfy(
            window -> {
              assertThat(window.kickoffSlots()).hasSize(4);
              window
                  .kickoffSlots()
                  .forEach(
                      slot ->
                          assertThat(slot.localDateTime().getDayOfWeek())
                              .isIn(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY));
            });
    assertThat(problem.fixtures())
        .allSatisfy(
            fixture ->
                assertThat(fixture.id().value())
                    .isEqualTo(
                        FixtureIdFactory.stableValue(
                            problem.competitionSeason().id().value(),
                            fixture.homeTeamId().value(),
                            fixture.awayTeamId().value())));

    SchedulingResult result =
        new CpSatScheduleSolver(new SolverOptions(Duration.ofSeconds(5), 1, 2027)).solve(problem);
    assertThat(result.status()).isIn(SolverStatus.OPTIMAL, SolverStatus.FEASIBLE);
    assertThat(result.assignments()).hasSize(12);
    assertThat(result.candidateCount()).isEqualTo(12 * 6 * 4);
    assertThat(result.solverDuration()).isPositive().isLessThanOrEqualTo(Duration.ofSeconds(5));
    System.out.printf(
        "P03 seeded demo solve: status=%s fixtures=%d candidates=%d solver_ms=%.3f%n",
        result.status(),
        result.assignments().size(),
        result.candidateCount(),
        result.solverDuration().toNanos() / 1_000_000.0);
    ScheduleValidator validator = new ScheduleValidator();
    assertThat(validator.validate(problem, result.assignments()).isValid()).isTrue();
    for (var round : problem.rounds()) {
      List<MatchAssignment> roundAssignments =
          result.assignments().stream()
              .filter(assignment -> assignment.roundId().equals(round.id()))
              .toList();
      assertThat(roundAssignments).hasSize(2);
      for (var team : problem.teams()) {
        assertThat(
                roundAssignments.stream()
                    .filter(
                        assignment -> {
                          Fixture fixture =
                              problem.fixtures().stream()
                                  .filter(item -> item.id().equals(assignment.fixtureId()))
                                  .findFirst()
                                  .orElseThrow();
                          return fixture.homeTeamId().equals(team.id())
                              || fixture.awayTeamId().equals(team.id());
                        })
                    .count())
            .isEqualTo(1);
      }
    }

    var blockedVenue =
        problem.teamVenues().stream()
            .filter(teamVenue -> teamVenue.role() == VenueRole.NOMINAL_HOME)
            .findFirst()
            .orElseThrow()
            .venueId();
    var blockedSlot = problem.roundWindows().getFirst().kickoffSlots().getFirst();
    VenueUnavailability partialBlock =
        new VenueUnavailability(
            new VenueUnavailabilityId("block:integration-partial"),
            blockedVenue,
            new TimeInterval(
                blockedSlot.kickoffAt().plusSeconds(30),
                blockedSlot.kickoffAt().plus(problem.matchDuration())));
    PlanningProblem blockedProblem = withUnavailabilities(problem, List.of(partialBlock));
    SchedulingResult blockedResult =
        new CpSatScheduleSolver(new SolverOptions(Duration.ofSeconds(5), 1, 2027))
            .solve(blockedProblem);
    assertThat(blockedResult.status()).isIn(SolverStatus.OPTIMAL, SolverStatus.FEASIBLE);
    assertThat(validator.validate(blockedProblem, blockedResult.assignments()).isValid()).isTrue();
    assertThat(
            blockedResult.assignments().stream()
                .filter(assignment -> assignment.venueId().equals(blockedVenue))
                .map(MatchAssignment::occupiedInterval)
                .noneMatch(interval -> interval.overlaps(partialBlock.interval())))
        .isTrue();

    List<VenueUnavailability> fullVenueBlocks =
        problem.roundWindows().stream()
            .flatMap(window -> window.kickoffSlots().stream())
            .map(
                slot ->
                    new VenueUnavailability(
                        new VenueUnavailabilityId(
                            "block:integration-full:" + slot.kickoffAt().toEpochMilli()),
                        blockedVenue,
                        new TimeInterval(
                            slot.kickoffAt(), slot.kickoffAt().plus(problem.matchDuration()))))
            .toList();
    PlanningProblem impossibleProblem = withUnavailabilities(problem, fullVenueBlocks);
    SchedulingResult impossibleResult =
        new CpSatScheduleSolver(new SolverOptions(Duration.ofSeconds(5), 1, 2027))
            .solve(impossibleProblem);
    assertThat(impossibleResult.status()).isEqualTo(SolverStatus.INFEASIBLE);
    var impossibleReport = validator.validate(impossibleProblem, impossibleResult.assignments());
    assertThat(impossibleReport.isValid()).isFalse();
    assertThat(impossibleReport.scheduledMatchCount()).isZero();

    JdbcScheduleRepository scheduleRepository =
        new JdbcScheduleRepository(jdbcClient, new DataSourceTransactionManager(dataSource));
    Schedule firstSchedule =
        new Schedule(
            new ScheduleId("schedule:integration-first"),
            problem.competitionSeason().id(),
            Instant.parse("2026-12-10T12:00:00Z"),
            result.assignments(),
            result.status(),
            result.candidateCount(),
            result.solverDuration());
    scheduleRepository.save(firstSchedule);
    assertStoredSchedule(
        firstSchedule,
        scheduleRepository
            .findLatestByCompetitionSeasonId(problem.competitionSeason().id())
            .orElseThrow());
    Schedule secondSchedule =
        new Schedule(
            new ScheduleId("schedule:integration-second"),
            problem.competitionSeason().id(),
            Instant.parse("2026-12-10T12:01:00Z"),
            blockedResult.assignments(),
            blockedResult.status(),
            blockedResult.candidateCount(),
            blockedResult.solverDuration());
    scheduleRepository.save(secondSchedule);
    assertStoredSchedule(
        secondSchedule,
        scheduleRepository
            .findLatestByCompetitionSeasonId(problem.competitionSeason().id())
            .orElseThrow());

    int schedulesBeforeRollback = count("SELECT COUNT(*) FROM framesync.schedules");
    int assignmentsBeforeRollback = count("SELECT COUNT(*) FROM framesync.schedule_assignments");
    MatchAssignment firstAssignment = result.assignments().getFirst();
    List<MatchAssignment> invalidAssignments = new ArrayList<>(result.assignments());
    invalidAssignments.add(
        new MatchAssignment(
            new FixtureId("fixture:unknown"),
            firstAssignment.roundId(),
            firstAssignment.kickoff(),
            firstAssignment.venueId(),
            firstAssignment.occupiedDuration()));
    Schedule invalidSchedule =
        new Schedule(
            new ScheduleId("schedule:integration-rollback"),
            problem.competitionSeason().id(),
            Instant.parse("2026-12-10T12:02:00Z"),
            invalidAssignments,
            result.status(),
            result.candidateCount(),
            result.solverDuration());
    assertThatThrownBy(() -> scheduleRepository.save(invalidSchedule))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(count("SELECT COUNT(*) FROM framesync.schedules"))
        .isEqualTo(schedulesBeforeRollback);
    assertThat(count("SELECT COUNT(*) FROM framesync.schedule_assignments"))
        .isEqualTo(assignmentsBeforeRollback);
    assertStoredSchedule(
        secondSchedule,
        scheduleRepository
            .findLatestByCompetitionSeasonId(problem.competitionSeason().id())
            .orElseThrow());

    int fixtureCountBefore = count("SELECT COUNT(*) FROM framesync.fixtures");
    flyway.migrate();
    assertThat(count("SELECT COUNT(*) FROM framesync.fixtures")).isEqualTo(fixtureCountBefore);
    assertThat(count("SELECT COUNT(*) FROM framesync.teams")).isEqualTo(4);
    assertThat(count("SELECT COUNT(*) FROM framesync.kickoff_slots")).isEqualTo(24);
  }

  private static int count(String sql) {
    return JdbcClient.create(dataSource).sql(sql).query(Integer.class).single();
  }

  private static String databaseUrlFor(String name) {
    String urlWithoutQuery = adminJdbcUrl.split("\\?", 2)[0];
    return urlWithoutQuery.substring(0, urlWithoutQuery.lastIndexOf('/') + 1) + name;
  }

  private static PlanningProblem withUnavailabilities(
      PlanningProblem source, List<VenueUnavailability> unavailabilities) {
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
        unavailabilities,
        source.matchDuration());
  }

  private static void assertStoredSchedule(Schedule expected, Schedule actual) {
    assertThat(actual.id()).isEqualTo(expected.id());
    assertThat(actual.competitionSeasonId()).isEqualTo(expected.competitionSeasonId());
    assertThat(actual.createdAt()).isEqualTo(expected.createdAt());
    assertThat(actual.assignments()).containsExactlyInAnyOrderElementsOf(expected.assignments());
  }

  private static final class FixtureIdFactory {
    private FixtureIdFactory() {}

    private static String stableValue(String editionId, String homeTeamId, String awayTeamId) {
      return "fixture:" + editionId + ":" + homeTeamId + ":" + awayTeamId;
    }
  }
}
