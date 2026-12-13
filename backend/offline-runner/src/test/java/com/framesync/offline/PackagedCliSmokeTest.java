package com.framesync.offline;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.framesync.application.validation.RoundScheduleValidator;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackagedCliSmokeTest {
  private static final Duration EXTERNAL_TIMEOUT = Duration.ofSeconds(55);
  private static final Duration LOCAL_EXECUTION_TARGET = Duration.ofSeconds(50);
  private final ObjectMapper objectMapper = new ObjectMapper();

  @Test
  void installedLauncherReturnsACompleteValidatedFeasibleSchedule(@TempDir Path workingDirectory)
      throws Exception {
    OfflineRequest expected = parseSample("feasible-eight-team.local.json");
    ProcessResult process =
        runPackagedCli(
            workingDirectory,
            "feasible-eight-team.local.json",
            List.of("--competition"),
            EXTERNAL_TIMEOUT);
    recordProcessTiming("feasible-8-team", process);
    JsonNode response = parseSingleJsonLine(process.stdout());

    assertThat(process.exitCode()).isZero();
    assertThat(response.path("executionMode").asText()).isEqualTo("COMPETITION");
    assertThat(response.path("status").asText()).isIn("OPTIMAL", "FEASIBLE");
    assertThat(response.path("assignments").size()).isEqualTo(28);
    assertThat(response.path("validation").path("valid").booleanValue()).isTrue();
    assertThat(response.path("validation").path("violations")).isEmpty();
    assertThat(process.stderr()).contains("jni_init_ms=").contains("total_elapsed_ms=");
    assertDiagnosticOnly(process.stderr());
    assertThat(process.wallClock()).isLessThan(LOCAL_EXECUTION_TARGET);
    validateAssignments(expected.problem(), response);
    assertThat(response.path("timing").path("totalBudgetMillis").longValue()).isEqualTo(60_000);
  }

  @Test
  void installedLauncherReturnsProvenInfeasibilityWithoutAssignments(@TempDir Path workingDirectory)
      throws Exception {
    ProcessResult process =
        runPackagedCli(
            workingDirectory,
            "infeasible-page-five.local.json",
            List.of("--competition"),
            EXTERNAL_TIMEOUT);
    recordProcessTiming("infeasible-page-five", process);
    JsonNode response = parseSingleJsonLine(process.stdout());

    assertThat(process.exitCode()).isZero();
    assertThat(response.path("executionMode").asText()).isEqualTo("COMPETITION");
    assertThat(response.path("status").asText()).isEqualTo("INFEASIBLE");
    assertThat(response.path("reason").asText()).isEqualTo("COMPLETE_MODEL_INFEASIBLE");
    assertThat(response.path("assignments")).isEmpty();
    assertThat(response.path("validation").isNull()).isTrue();
    assertThat(process.stderr()).contains("exit=0").contains("total_elapsed_ms=");
    assertDiagnosticOnly(process.stderr());
    assertThat(process.wallClock()).isLessThan(LOCAL_EXECUTION_TARGET);
  }

  @Test
  void requestCannotExtendTheTrustedCompetitionBudget(@TempDir Path workingDirectory)
      throws Exception {
    Path input = writeBudgetVariant(workingDirectory, Duration.ofHours(1), Duration.ofHours(1));
    ProcessResult process =
        runPackagedCli(
            workingDirectory,
            input,
            List.of("--competition", "--competition-budget-millis", "10000"),
            EXTERNAL_TIMEOUT);
    recordProcessTiming("trusted-10-second-budget", process);
    JsonNode response = parseSingleJsonLine(process.stdout());

    assertThat(process.exitCode()).isZero();
    assertThat(response.path("status").asText()).isIn("OPTIMAL", "FEASIBLE");
    assertThat(response.path("timing").path("totalBudgetMillis").longValue()).isEqualTo(10_000);
    assertThat(response.path("timing").path("maxSearchMillis").longValue()).isEqualTo(8_000);
    assertThat(response.path("timing").path("responseReserveMillis").longValue()).isEqualTo(2_000);
    assertThat(process.wallClock()).isLessThan(LOCAL_EXECUTION_TARGET);
  }

  @Test
  void shortCompetitionBudgetReturnsUnknownAndLocalModeKeepsLongerJsonRuns(
      @TempDir Path workingDirectory) throws Exception {
    ProcessResult exhausted =
        runPackagedCli(
            workingDirectory,
            "feasible-eight-team.local.json",
            List.of("--competition", "--competition-budget-millis", "1"),
            Duration.ofSeconds(10));
    recordProcessTiming("exhausted-1-millisecond-budget", exhausted);
    JsonNode unresolved = parseSingleJsonLine(exhausted.stdout());

    assertThat(exhausted.exitCode()).isZero();
    assertThat(unresolved.path("status").asText()).isEqualTo("UNKNOWN");
    assertThat(unresolved.path("assignments")).isEmpty();
    assertThat(unresolved.path("timing").path("totalBudgetMillis").longValue()).isEqualTo(1);

    Path localInput =
        writeBudgetVariant(workingDirectory, Duration.ofHours(1), Duration.ofHours(1));
    ProcessResult local =
        runPackagedCli(workingDirectory, localInput, List.of("--local"), EXTERNAL_TIMEOUT);
    recordProcessTiming("local-one-hour-request", local);
    JsonNode localResponse = parseSingleJsonLine(local.stdout());

    assertThat(local.exitCode()).isZero();
    assertThat(localResponse.path("executionMode").asText()).isEqualTo("LOCAL");
    assertThat(localResponse.path("timing").path("totalBudgetMillis").longValue())
        .isEqualTo(Duration.ofHours(1).toMillis());
  }

  private OfflineRequest parseSample(String filename) throws IOException {
    return new OfflineRequestParser().parse(readFixture(filename));
  }

  private Path writeBudgetVariant(Path workingDirectory, Duration total, Duration search)
      throws IOException {
    ObjectNode request =
        (ObjectNode) objectMapper.readTree(readFixture("feasible-eight-team.local.json"));
    ObjectNode budget = (ObjectNode) request.get("runBudget");
    budget.put("totalBudgetMillis", total.toMillis());
    budget.put("maxSearchMillis", search.toMillis());
    budget.put("responseReserveMillis", 1);
    Path destination = workingDirectory.resolve("budget-variant.local.json");
    objectMapper.writeValue(destination.toFile(), request);
    return destination;
  }

  private static ProcessResult runPackagedCli(
      Path workingDirectory, String inputFile, List<String> options, Duration timeout)
      throws IOException, InterruptedException {
    Path input = Files.write(workingDirectory.resolve(inputFile), readFixture(inputFile));
    return runPackagedCli(workingDirectory, input, options, timeout);
  }

  private static byte[] readFixture(String filename) throws IOException {
    try (var fixture = PackagedCliSmokeTest.class.getResourceAsStream(filename)) {
      if (fixture == null) {
        throw new IOException("Missing packaged CLI test fixture " + filename);
      }
      return fixture.readAllBytes();
    }
  }

  private static ProcessResult runPackagedCli(
      Path workingDirectory, Path input, List<String> options, Duration timeout)
      throws IOException, InterruptedException {
    Path distribution = Path.of(requiredProperty("framesync.offline.distribution"));
    Path launcher =
        distribution
            .resolve("bin")
            .resolve(isWindows() ? "framesync-offline.bat" : "framesync-offline");
    List<String> command = new ArrayList<>();
    if (isWindows()) {
      command.add("cmd.exe");
      command.add("/d");
      command.add("/c");
    }
    command.add(launcher.toString());
    command.addAll(options);
    command.add("--input");
    command.add(input.toAbsolutePath().toString());

    Path stdoutFile = workingDirectory.resolve("runner.stdout");
    Path stderrFile = workingDirectory.resolve("runner.stderr");
    ProcessBuilder builder =
        new ProcessBuilder(command)
            .directory(workingDirectory.toFile())
            .redirectOutput(stdoutFile.toFile())
            .redirectError(stderrFile.toFile());
    long processStartedAt = System.nanoTime();
    Process process = builder.start();
    if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
      process.destroy();
      if (!process.waitFor(1, TimeUnit.SECONDS)) {
        process.destroyForcibly();
        process.waitFor(5, TimeUnit.SECONDS);
      }
      throw new AssertionError("Packaged offline CLI exceeded external timeout " + timeout);
    }
    String stdout = Files.readString(stdoutFile, StandardCharsets.UTF_8);
    String stderr = Files.readString(stderrFile, StandardCharsets.UTF_8);
    Duration processWallClock = Duration.ofNanos(Math.max(0, System.nanoTime() - processStartedAt));
    return new ProcessResult(process.exitValue(), stdout, stderr, processWallClock);
  }

  private JsonNode parseSingleJsonLine(String stdout) throws IOException {
    assertThat(stdout.strip().lines()).hasSize(1);
    JsonNode response = objectMapper.readTree(stdout);
    assertThat(response.isObject()).isTrue();
    return response;
  }

  private static void validateAssignments(RoundOnlyProblem problem, JsonNode response) {
    List<RoundMatchAssignment> assignments = new ArrayList<>();
    for (JsonNode node : response.path("assignments")) {
      assignments.add(
          new RoundMatchAssignment(
              new TeamId(node.path("homeTeamId").asText()),
              new TeamId(node.path("awayTeamId").asText()),
              node.path("roundNumber").asInt()));
    }
    assertThat(new RoundScheduleValidator().validate(problem, assignments).violations()).isEmpty();
  }

  private static void assertDiagnosticOnly(String stderr) {
    assertThat(stderr.strip().lines())
        .allSatisfy(line -> assertThat(line).startsWith("framesync-offline "));
  }

  private static void recordProcessTiming(String caseName, ProcessResult process) {
    System.out.printf(
        Locale.ROOT,
        "PACKAGED_CLI_TIMING case=%s status=%s wall_clock_ms=%.3f%n",
        caseName,
        statusFrom(process.stdout()),
        process.wallClock().toNanos() / 1_000_000.0);
  }

  private static String statusFrom(String stdout) {
    try {
      return new ObjectMapper().readTree(stdout).path("status").asText("UNKNOWN");
    } catch (IOException exception) {
      return "UNPARSEABLE";
    }
  }

  private static String requiredProperty(String name) {
    String value = System.getProperty(name);
    if (value == null || value.isBlank()) {
      throw new IllegalStateException("Missing Gradle test property: " + name);
    }
    return value;
  }

  private static boolean isWindows() {
    return System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win");
  }

  private record ProcessResult(int exitCode, String stdout, String stderr, Duration wallClock) {}
}
