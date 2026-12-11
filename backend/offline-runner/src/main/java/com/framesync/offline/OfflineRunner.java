package com.framesync.offline;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.framesync.application.port.out.RoundScheduleDeadline;
import com.framesync.application.port.out.RoundScheduleSolver;
import com.framesync.application.usecase.RoundScheduleExecutionResult;
import com.framesync.application.usecase.SolveRoundOnlyScheduleUseCase;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundSchedulingReason;
import com.framesync.domain.RoundSchedulingResult;
import com.framesync.domain.RoundSolverTiming;
import com.framesync.domain.SolverStatus;
import com.framesync.offline.official.OfficialOfflineRunner;
import com.framesync.scheduling.CpSatRoundScheduleSolver;
import com.framesync.scheduling.SolverOptions;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Local JSON CLI. It starts no Spring, database, HTTP service, or external connection. */
public final class OfflineRunner {
  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
  private static final int PROTOCOL_VERSION = 1;
  private static final int MAX_INPUT_BYTES = 4 * 1024 * 1024;
  private static final int MAX_COMPETITION_TEAMS = 16;

  private OfflineRunner() {}

  public static void main(String[] args) {
    int exitCode =
        OfficialOfflineRunner.isOfficialCommand(args)
            ? OfficialOfflineRunner.run(args, System.err)
            : run(args, System.in, System.out, System.err);
    if (exitCode != 0) {
      System.exit(exitCode);
    }
  }

  static int run(
      String[] args,
      InputStream standardInput,
      java.io.PrintStream standardOutput,
      java.io.PrintStream standardError) {
    long invocationStartedAt = System.nanoTime();
    long argumentParseStartedAt = System.nanoTime();
    OfflineRunnerArguments runnerArguments;
    try {
      runnerArguments = OfflineRunnerArguments.parse(args);
    } catch (IllegalArgumentException exception) {
      return writeInputError(
          standardOutput,
          standardError,
          invocationStartedAt,
          Duration.ZERO,
          Duration.ofNanos(Math.max(0, System.nanoTime() - argumentParseStartedAt)),
          exception.getMessage());
    }
    Duration argumentParseDuration =
        Duration.ofNanos(Math.max(0, System.nanoTime() - argumentParseStartedAt));
    OfflineRunSettings callerBudgetSettings =
        runnerArguments.competitionMode()
            ? OfflineRunSettings.competitionCallerBudget(runnerArguments.callerBudget())
            : null;
    RoundScheduleDeadline callerDeadline =
        callerBudgetSettings == null
            ? null
            : new RoundScheduleDeadline(
                invocationStartedAt,
                callerBudgetSettings.totalBudget(),
                callerBudgetSettings.responseReserve());

    long readStartedAt = System.nanoTime();
    byte[] input;
    try {
      input = readInput(runnerArguments.input(), standardInput);
    } catch (IOException | IllegalArgumentException exception) {
      return writeInputError(
          standardOutput,
          standardError,
          invocationStartedAt,
          Duration.ofNanos(Math.max(0, System.nanoTime() - readStartedAt)),
          Duration.ZERO,
          exception.getMessage());
    }
    Duration inputReadDuration = Duration.ofNanos(Math.max(0, System.nanoTime() - readStartedAt));
    if (callerDeadline != null && callerDeadline.isExpired()) {
      return writeDeadlineUnknown(
          standardOutput,
          standardError,
          invocationStartedAt,
          callerBudgetSettings,
          argumentParseDuration,
          inputReadDuration,
          Duration.ZERO,
          "End-to-end deadline expired before request parsing");
    }

    long parseStartedAt = System.nanoTime();
    OfflineRequest request;
    try {
      request = new OfflineRequestParser().parse(input);
    } catch (IOException | RuntimeException exception) {
      return writeInputError(
          standardOutput,
          standardError,
          invocationStartedAt,
          inputReadDuration,
          Duration.ofNanos(Math.max(0, System.nanoTime() - parseStartedAt)),
          exception.getMessage());
    }
    Duration requestParseDuration =
        Duration.ofNanos(Math.max(0, System.nanoTime() - parseStartedAt));

    if (runnerArguments.competitionMode()
        && request.problem().teamIds().size() > MAX_COMPETITION_TEAMS) {
      return writeInputError(
          standardOutput,
          standardError,
          invocationStartedAt,
          inputReadDuration,
          requestParseDuration,
          "Competition mode currently supports at most 16 teams");
    }

    OfflineRunSettings runSettings =
        runnerArguments.competitionMode()
            ? request.runSettings().restrictedBy(callerBudgetSettings)
            : request.runSettings();
    RoundScheduleDeadline deadline =
        new RoundScheduleDeadline(
            invocationStartedAt, runSettings.totalBudget(), runSettings.responseReserve());
    RoundSchedulingResult schedulingResult;
    RoundScheduleExecutionResult executionResult;
    try {
      SolverOptions options = new SolverOptions(runSettings.maxSearchTime(), 1, 2027);
      RoundScheduleSolver solver = new CpSatRoundScheduleSolver(options);
      executionResult =
          new SolveRoundOnlyScheduleUseCase(solver).execute(request.problem(), deadline);
      if (deadline.isExpired()
          && executionResult.schedulingResult().status() != SolverStatus.UNKNOWN) {
        executionResult = markDeadlineExpired(executionResult);
      }
      schedulingResult = executionResult.schedulingResult();
    } catch (RuntimeException exception) {
      return writeRunnerError(
          standardOutput,
          standardError,
          invocationStartedAt,
          inputReadDuration,
          requestParseDuration,
          exception);
    }

    ObjectNode response =
        toResponse(
            schedulingResult,
            executionResult.validationReport(),
            runSettings,
            runnerArguments.competitionMode(),
            argumentParseDuration,
            inputReadDuration,
            requestParseDuration,
            executionResult.validationDuration());
    long serializationStartedAt = System.nanoTime();
    String serialized;
    try {
      serialized = OBJECT_MAPPER.writeValueAsString(response);
    } catch (IOException exception) {
      return writeRunnerError(
          standardOutput,
          standardError,
          invocationStartedAt,
          inputReadDuration,
          requestParseDuration,
          exception);
    }
    Duration serializationDuration =
        Duration.ofNanos(Math.max(0, System.nanoTime() - serializationStartedAt));

    if (deadline.isExpired() && schedulingResult.status() != SolverStatus.UNKNOWN) {
      executionResult = markDeadlineExpired(executionResult);
      schedulingResult = executionResult.schedulingResult();
      response =
          toResponse(
              schedulingResult,
              executionResult.validationReport(),
              runSettings,
              runnerArguments.competitionMode(),
              argumentParseDuration,
              inputReadDuration,
              requestParseDuration,
              executionResult.validationDuration());
      long resSerializationStartedAt = System.nanoTime();
      try {
        serialized = OBJECT_MAPPER.writeValueAsString(response);
      } catch (IOException exception) {
        return writeRunnerError(
            standardOutput,
            standardError,
            invocationStartedAt,
            inputReadDuration,
            requestParseDuration,
            exception);
      }
      serializationDuration =
          serializationDuration.plus(
              Duration.ofNanos(Math.max(0, System.nanoTime() - resSerializationStartedAt)));
    }

    standardOutput.println(serialized);
    standardOutput.flush();
    Duration totalDuration = Duration.ofNanos(Math.max(0, System.nanoTime() - invocationStartedAt));
    logTiming(
        standardError,
        schedulingResult,
        argumentParseDuration,
        inputReadDuration,
        requestParseDuration,
        executionResult.validationDuration(),
        serializationDuration,
        totalDuration,
        runSettings.responseReserve());
    return 0;
  }

  private static byte[] readInput(String input, InputStream standardInput) throws IOException {
    if (input.equals("-")) {
      return readBounded(standardInput);
    }
    try (InputStream fileInput = Files.newInputStream(Path.of(input))) {
      return readBounded(fileInput);
    }
  }

  private static byte[] readBounded(InputStream input) throws IOException {
    byte[] bytes = input.readNBytes(MAX_INPUT_BYTES + 1);
    if (bytes.length > MAX_INPUT_BYTES) {
      throw new IllegalArgumentException("Input exceeds the 4 MiB offline runner limit");
    }
    return bytes;
  }

  private static int writeDeadlineUnknown(
      java.io.PrintStream output,
      java.io.PrintStream error,
      long invocationStartedAt,
      OfflineRunSettings settings,
      Duration argumentParse,
      Duration inputRead,
      Duration requestParse,
      String diagnostic) {
    RoundSchedulingResult result =
        new RoundSchedulingResult(
            SolverStatus.UNKNOWN,
            RoundSchedulingReason.SEARCH_UNRESOLVED,
            List.of(),
            new RoundSolverTiming(Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ZERO),
            List.of(diagnostic));
    ObjectNode response =
        toResponse(
            result,
            Optional.empty(),
            settings,
            true,
            argumentParse,
            inputRead,
            requestParse,
            Duration.ZERO);
    long serializationStartedAt = System.nanoTime();
    String serialized;
    try {
      serialized = OBJECT_MAPPER.writeValueAsString(response);
    } catch (IOException exception) {
      error.println("framesync-offline: failed to serialize deadline response");
      return 1;
    }
    Duration serialization =
        Duration.ofNanos(Math.max(0, System.nanoTime() - serializationStartedAt));
    output.println(serialized);
    output.flush();
    Duration total = Duration.ofNanos(Math.max(0, System.nanoTime() - invocationStartedAt));
    logTiming(
        error,
        result,
        argumentParse,
        inputRead,
        requestParse,
        Duration.ZERO,
        serialization,
        total,
        settings.responseReserve());
    return 0;
  }

  private static int writeInputError(
      java.io.PrintStream output,
      java.io.PrintStream error,
      long invocationStartedAt,
      Duration inputRead,
      Duration requestParse,
      String message) {
    ObjectNode response = OBJECT_MAPPER.createObjectNode();
    response.put("protocolVersion", PROTOCOL_VERSION);
    response.put("status", SolverStatus.MODEL_INVALID.name());
    response.put("reason", "INVALID_INPUT");
    response.putArray("assignments");
    response.putNull("validation");
    response.putArray("diagnostics").add(safeMessage(message, "Input could not be read or parsed"));
    ObjectNode timing = response.putObject("timing");
    timing.put("inputReadMillis", inputRead.toNanos() / 1_000_000.0);
    timing.put("requestParseMillis", requestParse.toNanos() / 1_000_000.0);
    timing.put("solverTotalMillis", 0);
    try {
      output.println(OBJECT_MAPPER.writeValueAsString(response));
      output.flush();
    } catch (IOException exception) {
      error.println("framesync-offline: failed to serialize invalid-input response");
      return 1;
    }
    Duration total = Duration.ofNanos(Math.max(0, System.nanoTime() - invocationStartedAt));
    error.println(
        "framesync-offline status=MODEL_INVALID reason=INVALID_INPUT exit=2 total_elapsed_ms="
            + millis(total));
    return 2;
  }

  private static int writeRunnerError(
      java.io.PrintStream output,
      java.io.PrintStream error,
      long invocationStartedAt,
      Duration inputRead,
      Duration requestParse,
      Exception exception) {
    ObjectNode response = OBJECT_MAPPER.createObjectNode();
    response.put("protocolVersion", PROTOCOL_VERSION);
    response.put("status", SolverStatus.MODEL_INVALID.name());
    response.put("reason", "RUNTIME_FAILURE");
    response.putArray("assignments");
    response.putNull("validation");
    response
        .putArray("diagnostics")
        .add(safeMessage(exception.getMessage(), exception.getClass().getSimpleName()));
    ObjectNode timing = response.putObject("timing");
    timing.put("inputReadMillis", inputRead.toNanos() / 1_000_000.0);
    timing.put("requestParseMillis", requestParse.toNanos() / 1_000_000.0);
    timing.put("solverTotalMillis", 0);
    try {
      output.println(OBJECT_MAPPER.writeValueAsString(response));
      output.flush();
    } catch (IOException serializationException) {
      error.println("framesync-offline: failed to serialize runtime-failure response");
      return 1;
    }
    Duration total = Duration.ofNanos(Math.max(0, System.nanoTime() - invocationStartedAt));
    error.println(
        "framesync-offline status=MODEL_INVALID reason=RUNTIME_FAILURE exit=1 total_elapsed_ms="
            + millis(total));
    error.println(
        "framesync-offline error="
            + exception.getClass().getSimpleName()
            + ": "
            + safeMessage(exception.getMessage(), "unspecified"));
    return 1;
  }

  private static ObjectNode toResponse(
      RoundSchedulingResult result,
      Optional<com.framesync.application.validation.RoundScheduleValidationReport> validation,
      OfflineRunSettings settings,
      boolean competitionMode,
      Duration argumentParse,
      Duration inputRead,
      Duration requestParse,
      Duration validationDuration) {
    ObjectNode response = OBJECT_MAPPER.createObjectNode();
    response.put("protocolVersion", PROTOCOL_VERSION);
    response.put("executionMode", competitionMode ? "COMPETITION" : "LOCAL");
    response.put("status", result.status().name());
    response.put("reason", result.reason().name());
    ArrayNode assignments = response.putArray("assignments");
    for (RoundMatchAssignment assignment : result.assignments()) {
      ObjectNode match = assignments.addObject();
      match.put("homeTeamId", assignment.homeTeamId().value());
      match.put("awayTeamId", assignment.awayTeamId().value());
      match.put("roundNumber", assignment.roundNumber());
    }
    if (validation.isPresent()) {
      ObjectNode report = response.putObject("validation");
      report.put("valid", validation.get().isValid());
      ArrayNode violations = report.putArray("violations");
      validation.get().violations().forEach(violations::add);
    } else {
      response.putNull("validation");
    }
    ArrayNode diagnostics = response.putArray("diagnostics");
    result.diagnostics().forEach(diagnostics::add);
    ObjectNode timing = response.putObject("timing");
    timing.put("argumentParseMillis", millis(argumentParse));
    timing.put("inputReadMillis", millis(inputRead));
    timing.put("requestParseMillis", millis(requestParse));
    RoundSolverTiming solverTiming = result.timing();
    timing.put("nativeInitializationMillis", millis(solverTiming.nativeInitialization()));
    timing.put("modelBuildMillis", millis(solverTiming.modelBuild()));
    timing.put("searchMillis", millis(solverTiming.search()));
    timing.put("solverTotalMillis", millis(solverTiming.total()));
    timing.put("validationMillis", millis(validationDuration));
    timing.put("maxSearchMillis", millis(settings.maxSearchTime()));
    timing.put("totalBudgetMillis", millis(settings.totalBudget()));
    timing.put("responseReserveMillis", millis(settings.responseReserve()));
    return response;
  }

  private static RoundScheduleExecutionResult markDeadlineExpired(
      RoundScheduleExecutionResult execution) {
    RoundSchedulingResult source = execution.schedulingResult();
    List<String> diagnostics = new ArrayList<>(source.diagnostics());
    diagnostics.add("End-to-end deadline exhausted; the result is unresolved");
    RoundSchedulingResult unknown =
        new RoundSchedulingResult(
            SolverStatus.UNKNOWN,
            RoundSchedulingReason.SEARCH_UNRESOLVED,
            List.of(),
            source.timing(),
            diagnostics);
    return new RoundScheduleExecutionResult(
        unknown, Optional.empty(), execution.validationDuration());
  }

  private static void logTiming(
      java.io.PrintStream error,
      RoundSchedulingResult result,
      Duration argumentParse,
      Duration inputRead,
      Duration requestParse,
      Duration validation,
      Duration serialization,
      Duration total,
      Duration responseReserve) {
    RoundSolverTiming solver = result.timing();
    error.println(
        "framesync-offline status="
            + result.status()
            + " reason="
            + result.reason()
            + " exit=0 input_read_ms="
            + millis(inputRead)
            + " argument_parse_ms="
            + millis(argumentParse)
            + " request_parse_ms="
            + millis(requestParse)
            + " jni_init_ms="
            + millis(solver.nativeInitialization())
            + " model_build_ms="
            + millis(solver.modelBuild())
            + " search_ms="
            + millis(solver.search())
            + " validation_ms="
            + millis(validation)
            + " serialization_ms="
            + millis(serialization)
            + " total_elapsed_ms="
            + millis(total)
            + " response_reserve_ms="
            + millis(responseReserve));
  }

  private static double millis(Duration duration) {
    return duration.toNanos() / 1_000_000.0;
  }

  private static String safeMessage(String message, String fallback) {
    return message == null || message.isBlank() ? fallback : message;
  }
}
