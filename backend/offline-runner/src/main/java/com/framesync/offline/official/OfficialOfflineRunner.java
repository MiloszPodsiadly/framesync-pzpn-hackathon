package com.framesync.offline.official;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.framesync.application.port.out.RoundScheduleDeadline;
import com.framesync.application.validation.RoundQualityEvaluator;
import com.framesync.application.validation.RoundRepairEvaluator;
import com.framesync.application.validation.RoundScheduleValidator;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundQuality;
import com.framesync.domain.RoundRepairContext;
import com.framesync.domain.RoundRestriction;
import com.framesync.domain.RoundRobinFormat;
import com.framesync.domain.RoundSchedulingResult;
import com.framesync.domain.SameRoundHomeConflict;
import com.framesync.domain.SolverStatus;
import com.framesync.domain.TelevisionPick;
import com.framesync.scheduling.CpSatRoundScheduleSolver;
import com.framesync.scheduling.SolverOptions;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/** Official file-based protocol adapter; the internal local JSON protocol remains separate. */
public final class OfficialOfflineRunner {
  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
  private static final int MAX_INPUT_BYTES = 4 * 1024 * 1024;
  private static final int MAX_OUTPUT_BYTES = 256 * 1024;
  private static final int CURRENT_TEAM_CAPACITY = 25;
  private static final int MAX_BUDGET_MILLIS = 58_000;

  private OfficialOfflineRunner() {}

  public static boolean isOfficialCommand(String[] args) {
    for (String arg : args) {
      if (arg.equals("--output")) {
        return true;
      }
    }
    return false;
  }

  public static int run(String[] args, java.io.PrintStream error) {
    long invocationStartedAt = System.nanoTime();
    Arguments arguments;
    try {
      arguments = Arguments.parse(args);
    } catch (IllegalArgumentException exception) {
      error.println("framesync-offline: " + exception.getMessage());
      return 2;
    }
    try (ResultFile result = ResultFile.reserve(arguments.output(), invocationStartedAt, error)) {
      long jvmStartedAt =
          System.nanoTime()
              - Duration.ofMillis(ManagementFactory.getRuntimeMXBean().getUptime()).toNanos();
      return solve(arguments, result, jvmStartedAt, error);
    } catch (FileAlreadyExistsException exception) {
      error.println(
          "framesync-offline: output path already exists; choose a fresh path for this solve");
      return 2;
    } catch (IOException exception) {
      error.println("framesync-offline: could not reserve the output file");
      return 1;
    }
  }

  private static int solve(
      Arguments arguments, ResultFile output, long jvmStartedAt, java.io.PrintStream error) {
    OfficialCompetitionRequest request;
    try {
      byte[] input = readBounded(arguments.input());
      request = new OfficialRequestParser().parse(input);
    } catch (IOException | RuntimeException exception) {
      return output.write(invalidInput("input could not be read or parsed"));
    }

    if (!request.isValid()) {
      return output.write(invalidInput(request.problems().getFirst()));
    }
    if (!request.warnings().isEmpty()) {
      error.println("framesync-offline input_warning_count=" + request.warnings().size());
    }

    String unsupported = unsupportedReason(request);
    if (unsupported != null) {
      return output.write(unknownResult(unsupported));
    }
    boolean stageTwo = request.scored().stream().anyMatch(Set.of("K3", "K4", "K23")::contains);
    int categoryBudgetMillis =
        stageTwo ? 20_000 : request.teams().size() <= 8 ? 8_000 : MAX_BUDGET_MILLIS;
    int budgetMillis = Math.min(arguments.budgetMillis(), categoryBudgetMillis);
    Duration totalBudget = Duration.ofMillis(budgetMillis);
    Duration reserve = Duration.ofMillis(Math.min(750, budgetMillis / 8));
    RoundScheduleDeadline deadline = new RoundScheduleDeadline(jvmStartedAt, totalBudget, reserve);
    error.println(
        "framesync-offline budget_ms=" + budgetMillis + " reserve_ms=" + reserve.toMillis());
    if (deadline.isExpired()) {
      return output.write(
          unknownResult("End-to-end deadline expired during input reading and parsing"));
    }

    try {
      boolean repair = "in_season".equals(request.mode());
      RoundScheduleValidator validator = new RoundScheduleValidator();
      if (repair) {
        RoundOnlyMapping originalRules = toRoundOnlyProblem(request, false, false);
        List<RoundMatchAssignment> previous =
            previousAssignments(request, originalRules.externalNames());
        if (!validator.validate(originalRules.problem(), previous, deadline).isValid()) {
          return output.write(
              invalidInput("K23: previous_schedule violates the original league rules"));
        }
      }
      RoundOnlyMapping mapping = toRoundOnlyProblem(request, true, repair);
      List<String> scored = request.scored();
      RoundQuality quality =
          new RoundQuality(
              !repair && (scored.contains("K3") || scored.contains("K5") || scored.contains("L5")),
              !repair && scored.contains("K6"),
              !repair && scored.contains("K7") ? request.maxBreaksPerTeam() : OptionalInt.empty(),
              !repair && scored.contains("K8"),
              repair);
      int workers =
          Math.clamp(
              Integer.getInteger("framesync.solver.workers", quality.active() ? 2 : 1), 1, 2);
      int randomSeed = Integer.getInteger("framesync.solver.seed", 2027);
      SolverOptions options = new SolverOptions(totalBudget, workers, randomSeed, stageTwo);
      CpSatRoundScheduleSolver solver = new CpSatRoundScheduleSolver(options);
      var execution =
          solver.solveCompetition(
              mapping.problem(),
              deadline,
              quality,
              scored.contains("K19") || scored.contains("K20"),
              scored.contains("K20"),
              matches -> {
                if (!deadline.isExpired()
                    && validator.validate(mapping.problem(), matches).isValid()) {
                  int breaks =
                      RoundQualityEvaluator.evaluate(mapping.problem(), matches, quality).breaks();
                  OptionalInt changes =
                      repair
                          ? OptionalInt.of(
                              RoundRepairEvaluator.changedMatches(mapping.problem(), matches))
                          : OptionalInt.empty();
                  output.write(feasibleResult(matches, mapping.externalNames(), breaks, changes));
                }
              },
              () -> output.write(infeasibleResult(Optional.empty())),
              message -> error.println("framesync-offline " + message));
      RoundSchedulingResult result = execution.schedule();
      error.println("framesync-offline timing " + result.timing());
      if (execution.objectiveBound() != null) {
        error.println("framesync-offline objective_bound=" + execution.objectiveBound());
      }
      if (result.status().hasSolution()) {
        return output.published
            ? 0
            : output.write(unknownResult("Independent validation or result publication failed"));
      }
      if (result.status() == SolverStatus.INFEASIBLE) {
        return output.published && execution.conflict().isEmpty()
            ? 0
            : output.write(infeasibleResult(execution.conflict()));
      }
      return output.published ? 0 : output.write(unknownResult(firstDiagnostic(result)));
    } catch (RuntimeException exception) {
      return output.published ? 0 : output.write(unknownResult("Solver runtime failed"));
    }
  }

  private static byte[] readBounded(Path input) throws IOException {
    try (var stream = Files.newInputStream(input)) {
      byte[] bytes = stream.readNBytes(MAX_INPUT_BYTES + 1);
      if (bytes.length > MAX_INPUT_BYTES) {
        throw new IOException("input exceeds the 4 MiB limit");
      }
      return bytes;
    }
  }

  private static RoundOnlyMapping toRoundOnlyProblem(
      OfficialCompetitionRequest request, boolean includeCurrentRules, boolean includeRepair) {
    Map<String, TeamId> teamIds = new HashMap<>();
    Map<TeamId, String> externalNames = new HashMap<>();
    for (int index = 0; index < request.teams().size(); index++) {
      String externalName = request.teams().get(index);
      TeamId internalId = new TeamId("team-index-" + index);
      teamIds.put(externalName, internalId);
      externalNames.put(internalId, externalName);
    }
    List<TeamId> teams = request.teams().stream().map(teamIds::get).toList();
    int roundsPerLeg = teams.size() - (teams.size() % 2 == 0 ? 1 : 0);
    int roundCount = roundsPerLeg * request.legs();
    List<Integer> rounds = new ArrayList<>(roundCount);
    for (int round = 1; round <= roundCount; round++) {
      rounds.add(round);
    }
    List<RoundRestriction> restrictions = new ArrayList<>();
    List<OfficialCompetitionRequest.OfficialTelevisionPick> televisionPicks =
        new ArrayList<>(request.televisionPicks());
    if (includeCurrentRules) {
      televisionPicks.addAll(request.newTelevisionPicks());
    }
    for (var pick : televisionPicks) {
      var pair = toPair(pick.teams(), teamIds);
      var rule =
          pick.home() == null
              ? TelevisionPick.unoriented(pair.first(), pair.second(), pick.round())
              : TelevisionPick.oriented(
                  pair.first(), pair.second(), pick.round(), teamIds.get(pick.home()));
      restrictions.add(new RoundRestriction.Tv(pick.id(), rule));
    }
    for (var pair : request.securityPairs()) {
      var ids = toPair(pair.teams(), teamIds);
      restrictions.add(
          new RoundRestriction.SecurityPair(
              pair.id(), new SameRoundHomeConflict(ids.first(), ids.second())));
    }
    if (includeCurrentRules) {
      for (var window : request.homeForbidden()) {
        restrictions.add(
            new RoundRestriction.HomeWindow(
                window.id(), teamIds.get(window.team()), window.rounds(), false));
      }
      for (var window : request.homeRequired()) {
        restrictions.add(
            new RoundRestriction.HomeWindow(
                window.id(), teamIds.get(window.team()), window.rounds(), true));
      }
      for (var forbidden : request.forbiddenMatches()) {
        restrictions.add(
            new RoundRestriction.ForbiddenMatch(
                forbidden.id(), toPair(forbidden.teams(), teamIds), forbidden.rounds()));
      }
      for (var separation : request.separatedMatches()) {
        restrictions.add(
            new RoundRestriction.Separation(
                separation.id(),
                toPair(separation.firstMatch(), teamIds),
                toPair(separation.secondMatch(), teamIds),
                separation.minimumGap()));
      }
      for (var group : request.securityGroups()) {
        restrictions.add(
            new RoundRestriction.SecurityGroup(
                group.id(),
                group.teams().stream().map(teamIds::get).toList(),
                group.maximumHome()));
      }
    }
    boolean mirrored = request.legs() == 2;
    Optional<RoundRepairContext> repairContext =
        includeRepair
            ? Optional.of(
                new RoundRepairContext(
                    request.playedRounds(), previousAssignments(request, externalNames)))
            : Optional.empty();
    RoundOnlyProblem problem =
        new RoundOnlyProblem(
            teams,
            rounds,
            mirrored ? RoundRobinFormat.DOUBLE : RoundRobinFormat.SINGLE,
            List.of(),
            List.of(),
            request.maxStreak(),
            OptionalInt.empty(),
            request.allowByes(),
            mirrored,
            restrictions,
            repairContext);
    return new RoundOnlyMapping(problem, Map.copyOf(externalNames));
  }

  private static List<RoundMatchAssignment> previousAssignments(
      OfficialCompetitionRequest request, Map<TeamId, String> externalNames) {
    Map<String, TeamId> teamIds = new HashMap<>();
    externalNames.forEach((id, name) -> teamIds.put(name, id));
    return request.previousSchedule().stream()
        .map(
            match ->
                new RoundMatchAssignment(
                    teamIds.get(match.home()), teamIds.get(match.away()), match.round()))
        .toList();
  }

  private static RoundRestriction.Pair toPair(
      OfficialCompetitionRequest.OfficialPair pair, Map<String, TeamId> teams) {
    return new RoundRestriction.Pair(teams.get(pair.first()), teams.get(pair.second()));
  }

  private static String unsupportedReason(OfficialCompetitionRequest request) {
    if (request.mode() != null
        && (!"in_season".equals(request.mode()) || !request.scored().contains("K23"))) {
      return "the requested in-season mode is not supported for these conditions";
    }
    if (request.teams().size() > CURRENT_TEAM_CAPACITY) {
      return "the competition runtime supports at most 25 teams";
    }
    for (var field : request.resourceFields().values()) {
      if (!field.isNull() && !field.isEmpty()) {
        return "referee or kickoff constraints are not supported yet";
      }
    }
    return null;
  }

  private static ObjectNode feasibleResult(
      List<RoundMatchAssignment> assignments,
      Map<TeamId, String> externalNames,
      int breaks,
      OptionalInt changedMatches) {
    ObjectNode output = OBJECT_MAPPER.createObjectNode();
    output.put("status", "FEASIBLE");
    ArrayNode matches = output.putArray("matches");
    for (RoundMatchAssignment assignment : assignments) {
      ObjectNode match = matches.addObject();
      match.put("round", assignment.roundNumber());
      match.put("home", externalNames.get(assignment.homeTeamId()));
      match.put("away", externalNames.get(assignment.awayTeamId()));
    }
    ObjectNode penalties = output.putObject("penalties");
    penalties.put("breaks", breaks);
    changedMatches.ifPresent(value -> penalties.put("changed_matches", value));
    return output;
  }

  private static ObjectNode infeasibleResult(Optional<List<String>> conflict) {
    ObjectNode output = OBJECT_MAPPER.createObjectNode();
    output.put("status", "INFEASIBLE_PROVEN");
    conflict.ifPresent(ids -> ids.forEach(output.putArray("conflict")::add));
    return output;
  }

  private static ObjectNode invalidInput(String reason) {
    ObjectNode output = OBJECT_MAPPER.createObjectNode();
    output.put("status", "INVALID_INPUT");
    output.put("reason", reason);
    return output;
  }

  private static ObjectNode unknownResult(String reason) {
    ObjectNode output = OBJECT_MAPPER.createObjectNode();
    output.put("status", "UNKNOWN");
    output.put("reason", reason);
    return output;
  }

  private static String firstDiagnostic(RoundSchedulingResult result) {
    return result.diagnostics().isEmpty()
        ? "solver did not resolve the input"
        : result.diagnostics().getFirst();
  }

  private static final class ResultFile implements AutoCloseable {
    private final Path path;
    private final Path lock;
    private final long started;
    private final java.io.PrintStream diagnostics;
    private boolean published;

    private ResultFile(Path path, Path lock, long started, java.io.PrintStream diagnostics) {
      this.path = path;
      this.lock = lock;
      this.started = started;
      this.diagnostics = diagnostics;
    }

    static ResultFile reserve(Path output, long started, java.io.PrintStream diagnostics)
        throws IOException {
      Path path = output.toAbsolutePath().normalize();
      Files.createDirectories(path.getParent());
      Path lock = path.resolveSibling("." + path.getFileName() + ".framesync-lock");
      Files.createFile(lock);
      if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
        Files.deleteIfExists(lock);
        throw new FileAlreadyExistsException(path.toString());
      }
      return new ResultFile(path, lock, started, diagnostics);
    }

    int write(ObjectNode result) {
      Path temporary = null;
      try {
        byte[] bytes = OBJECT_MAPPER.writeValueAsBytes(result);
        if (bytes.length > MAX_OUTPUT_BYTES) {
          diagnostics.println("framesync-offline: result exceeds the 256 KiB output limit");
          return published ? 0 : 1;
        }
        temporary = Files.createTempFile(path.getParent(), ".framesync-result-", ".tmp");
        try (FileChannel channel =
            FileChannel.open(
                temporary, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
          ByteBuffer buffer = ByteBuffer.wrap(bytes);
          while (buffer.hasRemaining()) {
            channel.write(buffer);
          }
          channel.force(true);
        }
        Files.move(
            temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        temporary = null;
        published = true;
        diagnostics.println(
            "framesync-offline status="
                + result.path("status").asText()
                + " elapsed_ms="
                + millisSince(started));
        return 0;
      } catch (AtomicMoveNotSupportedException exception) {
        diagnostics.println(
            "framesync-offline: output filesystem does not support atomic replacement");
        return published ? 0 : 1;
      } catch (IOException | RuntimeException exception) {
        diagnostics.println("framesync-offline: could not write official result atomically");
        return published ? 0 : 1;
      } finally {
        if (temporary != null) {
          try {
            Files.deleteIfExists(temporary);
          } catch (IOException ignored) {
            // The unique temporary path is never read as a result.
          }
        }
      }
    }

    @Override
    public void close() {
      try {
        Files.deleteIfExists(lock);
      } catch (IOException exception) {
        diagnostics.println("framesync-offline: could not remove output reservation");
      }
    }
  }

  private static double millisSince(long startedAt) {
    return Math.max(0, System.nanoTime() - startedAt) / 1_000_000.0;
  }

  private record Arguments(Path input, Path output, int budgetMillis) {
    private static final String USAGE =
        "Usage: framesync-offline --input <file> --output <file> [--budget-millis <1..58000>]";

    private static Arguments parse(String[] args) {
      Path input = null;
      Path output = null;
      Integer budget = null;
      for (int index = 0; index < args.length; index++) {
        switch (args[index]) {
          case "--input" -> {
            if (input != null || ++index >= args.length) {
              throw new IllegalArgumentException(USAGE);
            }
            input = Path.of(args[index]);
          }
          case "--output" -> {
            if (output != null || ++index >= args.length) {
              throw new IllegalArgumentException(USAGE);
            }
            output = Path.of(args[index]);
          }
          case "--budget-millis" -> {
            if (budget != null || ++index >= args.length) {
              throw new IllegalArgumentException(USAGE);
            }
            try {
              budget = Integer.parseInt(args[index]);
            } catch (NumberFormatException exception) {
              throw new IllegalArgumentException(USAGE);
            }
            if (budget < 1 || budget > MAX_BUDGET_MILLIS) {
              throw new IllegalArgumentException(USAGE);
            }
          }
          default -> throw new IllegalArgumentException(USAGE);
        }
      }
      if (input == null || output == null) {
        throw new IllegalArgumentException("Both --input and --output are required");
      }
      return new Arguments(input, output, budget == null ? MAX_BUDGET_MILLIS : budget);
    }
  }

  private record RoundOnlyMapping(RoundOnlyProblem problem, Map<TeamId, String> externalNames) {}
}
