package com.framesync.bootstrap.api.v1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;

import com.framesync.application.port.out.ScheduleSolver;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.CompetitionResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.CompetitionSeasonResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.GenerateScheduleRequest;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.GenerateScheduleResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.PlanningInputResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.ScheduleDetailsResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.ScheduleSummaryResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.VenueUnavailabilityRequest;
import com.framesync.domain.PlanningProblem;
import com.framesync.domain.SchedulingResult;
import com.framesync.domain.SolverStatus;
import java.net.URI;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@ActiveProfiles("demo")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CompetitionWorkspaceApiIntegrationTest {
  private static String adminJdbcUrl;
  private static String databaseName;
  private static String username;
  private static String password;
  private static String testJdbcUrl;
  private static PostgreSQLContainer postgresContainer;

  @Autowired private RestTestClient restClient;
  @Autowired private DataSource dataSource;
  @MockitoSpyBean private ScheduleSolver scheduleSolver;

  @DynamicPropertySource
  static void registerDatabase(DynamicPropertyRegistry registry) {
    ensureTestDatabase();
    registry.add("DB_URL", () -> testJdbcUrl);
    registry.add("DB_USERNAME", () -> username);
    registry.add("DB_PASSWORD", () -> password);
  }

  @AfterAll
  void dropTestDatabase() throws Exception {
    if (dataSource instanceof AutoCloseable closeable) {
      closeable.close();
    }
    if (databaseName != null) {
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
  void readsCatalogSeasonAndCompletePlanningInput() {
    HttpResult<CompetitionResponse[]> competitions =
        get("/api/v1/competitions", CompetitionResponse[].class);
    assertThat(competitions.status()).isEqualTo(HttpStatus.OK);
    assertThat(competitions.body()).hasSize(4);
    assertThat(competitions.body())
        .filteredOn(competition -> competition.type().equals("OFFICIAL_LEAGUE"))
        .hasSize(3)
        .allSatisfy(
            competition -> assertThat(competition.dataStatus()).isEqualTo("NO_SEASON_DATA"));

    HttpResult<CompetitionSeasonResponse[]> seasons =
        get("/api/v1/competition-seasons", CompetitionSeasonResponse[].class);
    assertThat(seasons.status()).isEqualTo(HttpStatus.OK);
    assertThat(seasons.body()).hasSize(1);
    assertThat(seasons.body()[0].demo()).isTrue();

    PlanningInputResponse input = planningInput();
    assertThat(input).isNotNull();
    assertThat(input.demo()).isTrue();
    assertThat(input.provenance()).isEqualTo("DEMO_SIMULATED");
    assertThat(input.teams()).hasSize(4);
    assertThat(input.venues()).hasSize(4);
    assertThat(input.rounds()).hasSize(6);
    assertThat(input.rounds()).allSatisfy(round -> assertThat(round.kickoffSlots()).hasSize(4));
  }

  @Test
  void generatesValidSchedulesPersistsThemAndReturnsNoFakeIdForInfeasibleInput() {
    PlanningInputResponse input = planningInput();
    HttpResult<GenerateScheduleResponse> generated =
        post(
            "/api/v1/schedules/generate",
            new GenerateScheduleRequest("edition:demo-2027", List.of()),
            GenerateScheduleResponse.class);
    assertThat(generated.status()).isEqualTo(HttpStatus.CREATED);
    assertThat(generated.headers().getLocation()).isNotNull();
    GenerateScheduleResponse firstBody = generated.body();
    assertThat(firstBody.scheduleCreated()).isTrue();
    assertThat(firstBody.scheduleId()).isNotBlank();
    assertThat(firstBody.status()).isIn("OPTIMAL", "FEASIBLE");
    assertThat(firstBody.fixtureCount()).isEqualTo(12);
    assertThat(firstBody.validationReport().valid()).isTrue();
    assertThat(firstBody.validationReport().teamMetrics()).hasSize(4);

    ScheduleDetailsResponse firstSchedule =
        get(generated.headers().getLocation(), ScheduleDetailsResponse.class).body();
    assertThat(firstSchedule.assignments()).hasSize(12);
    assertThat(firstSchedule.validationReport().valid()).isTrue();
    assertThat(firstSchedule.assignments())
        .allSatisfy(
            assignment -> {
              assertThat(assignment.homeTeamName()).isNotBlank();
              assertThat(assignment.homeClubName()).isNotBlank();
              assertThat(assignment.awayTeamName()).isNotBlank();
              assertThat(assignment.awayClubName()).isNotBlank();
              assertThat(assignment.venueName()).isNotBlank();
              assertThat(assignment.kickoffAt().getOffset()).isNotNull();
            });

    var blockedVenue = input.venues().getFirst();
    var blockedSlot = input.rounds().getFirst().kickoffSlots().getFirst();
    VenueUnavailabilityRequest partialBlock =
        new VenueUnavailabilityRequest(
            blockedVenue.venueId(),
            blockedSlot.kickoffAt().plusSeconds(30),
            blockedSlot.kickoffAt().plus(Duration.ofMinutes(120)));
    HttpResult<GenerateScheduleResponse> blockedGenerated =
        post(
            "/api/v1/schedules/generate",
            new GenerateScheduleRequest("edition:demo-2027", List.of(partialBlock)),
            GenerateScheduleResponse.class);
    assertThat(blockedGenerated.status()).isEqualTo(HttpStatus.CREATED);
    ScheduleDetailsResponse blockedSchedule =
        get(blockedGenerated.headers().getLocation(), ScheduleDetailsResponse.class).body();
    assertThat(blockedSchedule.validationReport().valid()).isTrue();
    assertThat(blockedSchedule.assignments())
        .noneSatisfy(
            assignment ->
                assertThat(
                        assignment.venueId().equals(blockedVenue.venueId())
                            && assignment
                                .kickoffAt()
                                .toInstant()
                                .isBefore(partialBlock.end().toInstant())
                            && partialBlock
                                .start()
                                .toInstant()
                                .isBefore(
                                    assignment
                                        .kickoffAt()
                                        .toInstant()
                                        .plus(
                                            Duration.ofSeconds(
                                                assignment.occupiedDurationSeconds()))))
                    .isTrue());
    assertThat(blockedSchedule.assignments())
        .extracting(assignment -> assignment.fixtureId())
        .containsExactlyInAnyOrderElementsOf(
            firstSchedule.assignments().stream()
                .map(assignment -> assignment.fixtureId())
                .toList());

    List<VenueUnavailabilityRequest> fullVenueBlocks =
        input.rounds().stream()
            .flatMap(round -> round.kickoffSlots().stream())
            .map(
                slot ->
                    new VenueUnavailabilityRequest(
                        blockedVenue.venueId(),
                        slot.kickoffAt(),
                        slot.kickoffAt().plus(Duration.ofMinutes(120))))
            .toList();
    HttpResult<GenerateScheduleResponse> infeasible =
        post(
            "/api/v1/schedules/generate",
            new GenerateScheduleRequest("edition:demo-2027", fullVenueBlocks),
            GenerateScheduleResponse.class);
    assertThat(infeasible.status()).isEqualTo(HttpStatus.OK);
    assertThat(infeasible.body().scheduleCreated()).isFalse();
    assertThat(infeasible.body().scheduleId()).isNull();
    assertThat(infeasible.body().status()).isEqualTo("INFEASIBLE");

    ScheduleSummaryResponse[] schedules =
        get(
                "/api/v1/competition-seasons/edition:demo-2027/schedules",
                ScheduleSummaryResponse[].class)
            .body();
    assertThat(schedules).hasSize(2);
    assertThat(schedules[0].scheduleId()).isEqualTo(blockedSchedule.scheduleId());
    assertThat(schedules[1].scheduleId()).isEqualTo(firstSchedule.scheduleId());
  }

  @Test
  void returnsProblemDetailsForBadMissingAndOutOfRangeRequests() {
    HttpResult<ProblemDetail> invalidBody =
        toHttpResult(
            restClient
                .post()
                .uri("/api/v1/schedules/generate")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"competitionSeasonId\":\"\",\"solverOptions\":{}}")
                .exchange()
                .expectBody(ProblemDetail.class)
                .returnResult());
    assertProblem(invalidBody, HttpStatus.BAD_REQUEST);
    assertThat(invalidBody.body().getProperties()).doesNotContainKey("stackTrace");

    HttpResult<ProblemDetail> missingSeason =
        get("/api/v1/competition-seasons/edition:unknown/planning-input", ProblemDetail.class);
    assertProblem(missingSeason, HttpStatus.NOT_FOUND);

    PlanningInputResponse input = planningInput();
    var venue = input.venues().getFirst();
    var firstSlot = input.rounds().getFirst().kickoffSlots().getFirst();
    VenueUnavailabilityRequest outsideWindow =
        new VenueUnavailabilityRequest(
            venue.venueId(),
            firstSlot.kickoffAt().minus(Duration.ofDays(1)),
            firstSlot.kickoffAt().minus(Duration.ofDays(1)).plus(Duration.ofMinutes(30)));
    HttpResult<ProblemDetail> rejected =
        post(
            "/api/v1/schedules/generate",
            new GenerateScheduleRequest("edition:demo-2027", List.of(outsideWindow)),
            ProblemDetail.class);
    assertProblem(rejected, HttpStatus.UNPROCESSABLE_CONTENT);
  }

  @Test
  void returnsUnknownSeparatelyAndTreatsModelInvalidAsInternalFailure() {
    ScheduleSummaryResponse[] schedulesBefore =
        get(
                "/api/v1/competition-seasons/edition:demo-2027/schedules",
                ScheduleSummaryResponse[].class)
            .body();
    doReturn(
            new SchedulingResult(
                SolverStatus.UNKNOWN,
                List.of(),
                288,
                Duration.ofMillis(4),
                List.of("Solver stopped before finding a solution.")))
        .when(scheduleSolver)
        .solve(any(PlanningProblem.class));

    HttpResult<GenerateScheduleResponse> unknown =
        post(
            "/api/v1/schedules/generate",
            new GenerateScheduleRequest("edition:demo-2027", List.of()),
            GenerateScheduleResponse.class);
    assertThat(unknown.status()).isEqualTo(HttpStatus.OK);
    assertThat(unknown.headers().getLocation()).isNull();
    assertThat(unknown.body().scheduleCreated()).isFalse();
    assertThat(unknown.body().scheduleId()).isNull();
    assertThat(unknown.body().status()).isEqualTo("UNKNOWN");
    assertThat(unknown.body().validationReport()).isNull();
    assertThat(
            get(
                    "/api/v1/competition-seasons/edition:demo-2027/schedules",
                    ScheduleSummaryResponse[].class)
                .body())
        .hasSameSizeAs(schedulesBefore);

    doReturn(
            new SchedulingResult(
                SolverStatus.MODEL_INVALID,
                List.of(),
                0,
                Duration.ZERO,
                List.of("Model rejected by solver.")))
        .when(scheduleSolver)
        .solve(any(PlanningProblem.class));
    HttpResult<ProblemDetail> modelInvalid =
        post(
            "/api/v1/schedules/generate",
            new GenerateScheduleRequest("edition:demo-2027", List.of()),
            ProblemDetail.class);
    assertProblem(modelInvalid, HttpStatus.INTERNAL_SERVER_ERROR);
    assertThat(modelInvalid.body().getDetail()).isEqualTo("The request could not be completed.");
    assertThat(modelInvalid.body().getDetail()).doesNotContain("solver", "Model rejected");
    assertThat(
            get(
                    "/api/v1/competition-seasons/edition:demo-2027/schedules",
                    ScheduleSummaryResponse[].class)
                .body())
        .hasSameSizeAs(schedulesBefore);
  }

  @Test
  void rejectsASecondHttpGenerationWhileTheFirstOneIsSolving() throws Exception {
    CountDownLatch solveStarted = new CountDownLatch(1);
    CountDownLatch releaseSolve = new CountDownLatch(1);
    doAnswer(
            invocation -> {
              solveStarted.countDown();
              if (!releaseSolve.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("test did not release the solver");
              }
              return invocation.callRealMethod();
            })
        .when(scheduleSolver)
        .solve(any(PlanningProblem.class));

    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      Future<HttpResult<GenerateScheduleResponse>> firstRequest =
          executor.submit(
              () ->
                  post(
                      "/api/v1/schedules/generate",
                      new GenerateScheduleRequest("edition:demo-2027", List.of()),
                      GenerateScheduleResponse.class));
      assertThat(solveStarted.await(5, TimeUnit.SECONDS)).isTrue();
      HttpResult<ProblemDetail> busy =
          post(
              "/api/v1/schedules/generate",
              new GenerateScheduleRequest("edition:demo-2027", List.of()),
              ProblemDetail.class);
      assertProblem(busy, HttpStatus.CONFLICT);
      assertThat(busy.body().getProperties()).containsEntry("code", "generation_in_progress");
      releaseSolve.countDown();
      assertThat(firstRequest.get(15, TimeUnit.SECONDS).status()).isEqualTo(HttpStatus.CREATED);
    } finally {
      releaseSolve.countDown();
      executor.shutdownNow();
    }
  }

  private PlanningInputResponse planningInput() {
    return get(
            "/api/v1/competition-seasons/edition:demo-2027/planning-input",
            PlanningInputResponse.class)
        .body();
  }

  private <T> HttpResult<T> get(String uri, Class<T> responseType) {
    return toHttpResult(
        restClient.get().uri(uri).exchange().expectBody(responseType).returnResult());
  }

  private <T> HttpResult<T> get(URI uri, Class<T> responseType) {
    return toHttpResult(
        restClient.get().uri(uri).exchange().expectBody(responseType).returnResult());
  }

  private <T> HttpResult<T> post(String uri, Object request, Class<T> responseType) {
    return toHttpResult(
        restClient
            .post()
            .uri(uri)
            .contentType(MediaType.APPLICATION_JSON)
            .body(request)
            .exchange()
            .expectBody(responseType)
            .returnResult());
  }

  private static <T> HttpResult<T> toHttpResult(EntityExchangeResult<T> result) {
    return new HttpResult<>(
        result.getStatus(), result.getResponseHeaders(), result.getResponseBody());
  }

  private static void assertProblem(HttpResult<ProblemDetail> response, HttpStatus status) {
    assertThat(response.status()).isEqualTo(status);
    assertThat(response.headers().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    assertThat(response.body().getStatus()).isEqualTo(status.value());
    assertThat(response.body().getProperties()).containsKey("code");
  }

  private static synchronized void ensureTestDatabase() {
    if (databaseName != null) {
      return;
    }
    String configuredJdbcUrl = System.getenv("FRAMESYNC_TEST_JDBC_URL");
    if (configuredJdbcUrl == null || configuredJdbcUrl.isBlank()) {
      postgresContainer =
          new PostgreSQLContainer(DockerImageName.parse("postgres:19.0-bookworm"))
              .withDatabaseName("framesync_api_admin")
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
    databaseName = "framesync_api_it_" + UUID.randomUUID().toString().replace("-", "");
    try (Connection connection = DriverManager.getConnection(adminJdbcUrl, username, password);
        Statement statement = connection.createStatement()) {
      statement.execute("CREATE DATABASE \"" + databaseName + "\"");
    } catch (Exception exception) {
      throw new IllegalStateException(
          "Could not create isolated API integration database", exception);
    }
    String rootUrl = adminJdbcUrl.split("\\?", 2)[0];
    testJdbcUrl =
        rootUrl.substring(0, rootUrl.lastIndexOf('/') + 1)
            + databaseName
            + "?currentSchema=framesync";
  }

  private record HttpResult<T>(HttpStatusCode status, HttpHeaders headers, T body) {}
}
