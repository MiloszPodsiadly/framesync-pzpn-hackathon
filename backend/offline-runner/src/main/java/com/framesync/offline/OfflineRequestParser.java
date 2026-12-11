package com.framesync.offline;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundRobinFormat;
import com.framesync.domain.SameRoundHomeConflict;
import com.framesync.domain.TelevisionPick;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

/** Decoder for the private local protocol; it is not a jury API adapter. */
public final class OfflineRequestParser {
  private static final long DEFAULT_TOTAL_BUDGET_MILLIS = 60_000;
  private static final long DEFAULT_MAX_SEARCH_MILLIS = 45_000;
  private static final long DEFAULT_RESPONSE_RESERVE_MILLIS = 10_000;
  private final ObjectMapper objectMapper =
      new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);

  public OfflineRequest parse(byte[] input) throws IOException {
    JsonNode root = objectMapper.readTree(input);
    requireObject(root, "request");
    int protocolVersion = requiredInteger(root, "protocolVersion");
    if (protocolVersion != 1) {
      throw new IllegalArgumentException("Only internal protocolVersion 1 is supported");
    }
    RoundRobinFormat format;
    try {
      format = RoundRobinFormat.valueOf(requiredText(root, "format"));
    } catch (IllegalArgumentException exception) {
      throw new IllegalArgumentException("format must be SINGLE or DOUBLE", exception);
    }

    List<TeamId> teams = parseTeams(requiredArray(root, "teams"));
    List<Integer> rounds = parseRounds(requiredArray(root, "rounds"));
    List<TelevisionPick> picks = parseTelevisionPicks(optionalArray(root, "televisionPicks"));
    List<SameRoundHomeConflict> conflicts =
        parseHomeConflicts(optionalArray(root, "sameRoundHomeConflicts"));
    int maximumStreak = requiredInteger(root, "maximumHomeAwayStreak");
    OptionalInt firstHalfRoundCount = optionalInteger(root, "firstHalfRoundCount");
    RoundOnlyProblem problem =
        new RoundOnlyProblem(
            teams, rounds, format, picks, conflicts, maximumStreak, firstHalfRoundCount);
    return new OfflineRequest(problem, parseRunSettings(root.get("runBudget")));
  }

  private static List<TeamId> parseTeams(JsonNode array) {
    List<TeamId> teams = new ArrayList<>();
    for (JsonNode node : array) {
      if (!node.isTextual()) {
        throw new IllegalArgumentException("teams entries must be string IDs");
      }
      teams.add(new TeamId(node.textValue()));
    }
    return List.copyOf(teams);
  }

  private static List<Integer> parseRounds(JsonNode array) {
    List<Integer> rounds = new ArrayList<>();
    for (JsonNode node : array) {
      if (!node.canConvertToInt() || !node.isIntegralNumber()) {
        throw new IllegalArgumentException("rounds entries must be integer round numbers");
      }
      rounds.add(node.intValue());
    }
    return List.copyOf(rounds);
  }

  private static List<TelevisionPick> parseTelevisionPicks(JsonNode array) {
    List<TelevisionPick> picks = new ArrayList<>();
    for (JsonNode node : array) {
      requireObject(node, "television pick");
      TeamId first = new TeamId(requiredText(node, "firstTeamId"));
      TeamId second = new TeamId(requiredText(node, "secondTeamId"));
      int round = requiredInteger(node, "roundNumber");
      String homeValue = optionalText(node, "homeTeamId");
      picks.add(
          homeValue == null
              ? TelevisionPick.unoriented(first, second, round)
              : TelevisionPick.oriented(first, second, round, new TeamId(homeValue)));
    }
    return List.copyOf(picks);
  }

  private static List<SameRoundHomeConflict> parseHomeConflicts(JsonNode array) {
    List<SameRoundHomeConflict> conflicts = new ArrayList<>();
    for (JsonNode node : array) {
      requireObject(node, "same-round home conflict");
      conflicts.add(
          new SameRoundHomeConflict(
              new TeamId(requiredText(node, "firstTeamId")),
              new TeamId(requiredText(node, "secondTeamId"))));
    }
    return List.copyOf(conflicts);
  }

  private static OfflineRunSettings parseRunSettings(JsonNode node) {
    if (node == null || node.isNull()) {
      return defaults();
    }
    requireObject(node, "runBudget");
    long totalMillis = optionalLong(node, "totalBudgetMillis", DEFAULT_TOTAL_BUDGET_MILLIS);
    long searchMillis = optionalLong(node, "maxSearchMillis", DEFAULT_MAX_SEARCH_MILLIS);
    long reserveMillis =
        optionalLong(node, "responseReserveMillis", DEFAULT_RESPONSE_RESERVE_MILLIS);
    return new OfflineRunSettings(
        Duration.ofMillis(totalMillis),
        Duration.ofMillis(searchMillis),
        Duration.ofMillis(reserveMillis));
  }

  private static OfflineRunSettings defaults() {
    return new OfflineRunSettings(
        Duration.ofMillis(DEFAULT_TOTAL_BUDGET_MILLIS),
        Duration.ofMillis(DEFAULT_MAX_SEARCH_MILLIS),
        Duration.ofMillis(DEFAULT_RESPONSE_RESERVE_MILLIS));
  }

  private static JsonNode requiredArray(JsonNode parent, String name) {
    JsonNode node = parent.get(name);
    if (node == null || !node.isArray()) {
      throw new IllegalArgumentException(name + " must be an array");
    }
    return node;
  }

  private static JsonNode optionalArray(JsonNode parent, String name) {
    JsonNode node = parent.get(name);
    if (node == null || node.isNull()) {
      return new ObjectMapper().createArrayNode();
    }
    if (!node.isArray()) {
      throw new IllegalArgumentException(name + " must be an array when supplied");
    }
    return node;
  }

  private static String requiredText(JsonNode parent, String name) {
    JsonNode node = parent.get(name);
    if (node == null || !node.isTextual()) {
      throw new IllegalArgumentException(name + " must be a string");
    }
    return node.textValue();
  }

  private static String optionalText(JsonNode parent, String name) {
    JsonNode node = parent.get(name);
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isTextual()) {
      throw new IllegalArgumentException(name + " must be a string when supplied");
    }
    return node.textValue();
  }

  private static int requiredInteger(JsonNode parent, String name) {
    JsonNode node = parent.get(name);
    if (node == null || !node.isIntegralNumber() || !node.canConvertToInt()) {
      throw new IllegalArgumentException(name + " must be an integer");
    }
    return node.intValue();
  }

  private static OptionalInt optionalInteger(JsonNode parent, String name) {
    JsonNode node = parent.get(name);
    if (node == null || node.isNull()) {
      return OptionalInt.empty();
    }
    if (!node.isIntegralNumber() || !node.canConvertToInt()) {
      throw new IllegalArgumentException(name + " must be an integer when supplied");
    }
    return OptionalInt.of(node.intValue());
  }

  private static long optionalLong(JsonNode parent, String name, long fallback) {
    JsonNode node = parent.get(name);
    if (node == null || node.isNull()) {
      return fallback;
    }
    if (!node.isIntegralNumber() || !node.canConvertToLong() || node.longValue() <= 0) {
      throw new IllegalArgumentException(name + " must be a positive integer");
    }
    return node.longValue();
  }

  private static void requireObject(JsonNode node, String name) {
    if (node == null || !node.isObject()) {
      throw new IllegalArgumentException(name + " must be a JSON object");
    }
  }
}
