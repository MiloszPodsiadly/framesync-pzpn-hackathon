package com.framesync.offline.official;

import static com.framesync.offline.official.OfficialCompetitionRequest.*;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Parser matching the published validator's input rules without depending on the Python package.
 */
public final class OfficialRequestParser {
  private static final Set<String> RULE_CODES = ruleCodes();
  private static final ObjectMapper OBJECT_MAPPER =
      new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);

  public OfficialCompetitionRequest parse(byte[] input) {
    JsonNode root;
    try {
      root = OBJECT_MAPPER.readTree(input);
    } catch (IOException | RuntimeException exception) {
      return invalid("input is not valid UTF-8 JSON");
    }
    if (root == null || !root.isObject()) {
      return invalid("top level must be a JSON object");
    }
    return new Parser(root).parse();
  }

  private static OfficialCompetitionRequest invalid(String problem) {
    return new OfficialCompetitionRequest(
        List.of(),
        1,
        false,
        3,
        OptionalInt.empty(),
        List.of(),
        List.of(),
        List.of(),
        List.of(),
        List.of(),
        List.of(),
        List.of(),
        List.of(),
        List.of(),
        List.of(),
        null,
        null,
        List.of(),
        Map.of(),
        List.of(problem),
        List.of());
  }

  private static Set<String> ruleCodes() {
    Set<String> codes = new HashSet<>(Set.of("H1", "H2", "H3", "H4", "H5", "H6", "MIRROR"));
    for (int code = 1; code <= 32; code++) {
      codes.add("K" + code);
    }
    for (int code = 1; code <= 6; code++) {
      codes.add("L" + code);
    }
    return Set.copyOf(codes);
  }

  private static final class Parser {
    private static final List<String> RESOURCE_FIELDS =
        List.of("referees", "team_cities", "allowed_times", "latest_kickoff");

    private final JsonNode root;
    private final List<String> problems = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();
    private final Map<String, String> seenIds = new HashMap<>();
    private List<String> teams = List.of();
    private Set<String> teamSet = Set.of();
    private int legs = 1;
    private boolean allowByes;
    private int maxStreak = 3;
    private OptionalInt maxBreaksPerTeam = OptionalInt.empty();
    private String mode;

    private Parser(JsonNode root) {
      this.root = root;
    }

    private OfficialCompetitionRequest parse() {
      parseSchemaVersion();
      parseTeams();
      parseLegsAndByes();
      parseMode();
      parseStreakAndBreaks();

      List<OfficialTelevisionPick> televisionPicks = parseIdList("tv_picks", this::televisionPick);
      List<OfficialSecurityPair> securityPairs = parseIdList("security_pairs", this::securityPair);
      checkSecurityPairOverlap(securityPairs);
      List<OfficialTeamRounds> homeForbidden = parseIdList("home_forbidden", this::teamRounds);
      List<OfficialTeamRounds> homeRequired = parseIdList("home_required", this::teamRounds);
      List<OfficialPairRounds> forbiddenMatches = parseIdList("forbidden_match", this::pairRounds);
      List<OfficialSeparatedMatches> separatedMatches =
          parseIdList("separated_matches", this::separatedMatches);
      List<OfficialSecurityGroup> securityGroups =
          parseIdList("security_groups", this::securityGroup);
      List<OfficialPair> topMatches = parseTopMatches();
      List<String> scored =
          parseScored(
              televisionPicks,
              securityPairs,
              homeForbidden,
              homeRequired,
              forbiddenMatches,
              separatedMatches,
              securityGroups,
              topMatches);
      List<OfficialTelevisionPick> newTelevisionPicks = List.of();
      Integer playedRounds = null;
      List<OfficialPreviousMatch> previousSchedule = List.of();
      if (scored.contains("K23")) {
        if (!"in_season".equals(mode)) {
          problem("K23 requires mode=in_season");
        }
        if (legs != 1) {
          problem("K23 requires a single leg");
        }
        newTelevisionPicks = parseIdList("new_tv_picks", this::televisionPick);
        playedRounds = parsePlayedRounds();
        previousSchedule = parsePreviousSchedule();
      } else if ("in_season".equals(mode)) {
        problem("mode=in_season requires scored condition K23");
      }
      Map<String, JsonNode> resourceFields = parseResourceFields();

      return new OfficialCompetitionRequest(
          teams,
          legs,
          allowByes,
          maxStreak,
          maxBreaksPerTeam,
          televisionPicks,
          newTelevisionPicks,
          securityPairs,
          homeForbidden,
          homeRequired,
          forbiddenMatches,
          separatedMatches,
          securityGroups,
          topMatches,
          scored,
          mode,
          playedRounds,
          previousSchedule,
          resourceFields,
          problems,
          warnings);
    }

    private void parseSchemaVersion() {
      JsonNode schemaVersion = root.get("schema_version");
      if (schemaVersion != null
          && !schemaVersion.isNull()
          && (!schemaVersion.isTextual() || !schemaVersion.textValue().equals("1.0"))) {
        warnings.add("schema_version is not in the currently supported list [1.0]");
      }
    }

    private void parseTeams() {
      JsonNode node = root.get("teams");
      if (node == null || !node.isArray() || node.size() < 2) {
        problem("'teams' must be a list of at least 2 team names");
        return;
      }
      List<String> parsed = new ArrayList<>();
      for (JsonNode team : node) {
        if (!isName(team)) {
          problem("team names must be non-empty strings");
        } else {
          parsed.add(team.textValue());
        }
      }
      if (!problems.isEmpty()) {
        return;
      }
      if (new HashSet<>(parsed).size() != parsed.size()) {
        problem("duplicate team names");
        return;
      }
      teams = List.copyOf(parsed);
      teamSet = Set.copyOf(teams);
    }

    private void parseLegsAndByes() {
      JsonNode legsNode = root.get("legs");
      if (legsNode != null) {
        Integer value = integer(legsNode);
        if (value == null || (value != 1 && value != 2)) {
          problem("'legs' must be 1 or 2");
        } else {
          legs = value;
        }
      }
      JsonNode byesNode = root.get("allow_byes");
      if (byesNode != null) {
        if (!byesNode.isBoolean()) {
          problem("'allow_byes' must be true or false");
        } else {
          allowByes = byesNode.booleanValue();
        }
      }
      if (problems.isEmpty() && teams.size() % 2 == 1 && !allowByes) {
        problem("odd number of teams without allow_byes");
      }
    }

    private void parseMode() {
      JsonNode modeNode = root.get("mode");
      if (modeNode == null || modeNode.isNull()) {
        return;
      }
      if (!modeNode.isTextual() || !modeNode.textValue().equals("in_season")) {
        problem("unknown mode");
        return;
      }
      mode = modeNode.textValue();
    }

    private void parseStreakAndBreaks() {
      JsonNode streakNode = root.get("max_streak");
      if (streakNode != null) {
        Integer value = integer(streakNode);
        if (value == null || value < 1) {
          problem("'max_streak' must be an integer >= 1");
        } else {
          maxStreak = value;
        }
      }
      JsonNode breaksNode = root.get("max_breaks_per_team");
      if (breaksNode != null) {
        Integer value = integer(breaksNode);
        if (value == null || value < 0) {
          problem("'max_breaks_per_team' must be an integer >= 0");
        } else {
          maxBreaksPerTeam = OptionalInt.of(value);
        }
      }
    }

    private OfficialTelevisionPick televisionPick(JsonNode item, String where, String id) {
      Integer round = round(item.get("round"), where);
      OfficialPair pair = pair(item.get("teams"), where);
      JsonNode homeNode = item.get("home");
      String home = null;
      if (homeNode != null && !homeNode.isNull()) {
        if (!homeNode.isTextual()
            || pair == null
            || (!homeNode.textValue().equals(pair.first())
                && !homeNode.textValue().equals(pair.second()))) {
          problem(where + ": home must be one of the selected teams");
        } else {
          home = homeNode.textValue();
        }
      }
      return round == null || pair == null || !problems.isEmpty()
          ? null
          : new OfficialTelevisionPick(id, round, pair, home);
    }

    private OfficialSecurityPair securityPair(JsonNode item, String where, String id) {
      OfficialPair pair = pair(item.get("teams"), where);
      return pair == null ? null : new OfficialSecurityPair(id, pair);
    }

    private OfficialTeamRounds teamRounds(JsonNode item, String where, String id) {
      String team = knownTeam(item.get("team"), where);
      List<Integer> rounds = rounds(item.get("rounds"), where);
      return team == null || rounds == null ? null : new OfficialTeamRounds(id, team, rounds);
    }

    private OfficialPairRounds pairRounds(JsonNode item, String where, String id) {
      OfficialPair pair = pair(item.get("teams"), where);
      List<Integer> rounds = rounds(item.get("rounds"), where);
      return pair == null || rounds == null ? null : new OfficialPairRounds(id, pair, rounds);
    }

    private OfficialSeparatedMatches separatedMatches(JsonNode item, String where, String id) {
      JsonNode matchesNode = item.get("matches");
      JsonNode gapNode = item.get("min_gap");
      if (matchesNode == null || !matchesNode.isArray() || matchesNode.size() != 2) {
        problem(where + ": 'matches' must be a list of 2 matches");
        return null;
      }
      OfficialPair first = pair(matchesNode.get(0), where);
      OfficialPair second = pair(matchesNode.get(1), where);
      Integer gap = integer(gapNode);
      if (gap == null || gap < 1) {
        problem(where + ": 'min_gap' must be an integer >= 1");
      }
      if (first != null && second != null && canonical(first).equals(canonical(second))) {
        problem(where + ": both matches are the same pair");
      }
      return first == null || second == null || gap == null || gap < 1
          ? null
          : new OfficialSeparatedMatches(id, first, second, gap);
    }

    private OfficialSecurityGroup securityGroup(JsonNode item, String where, String id) {
      JsonNode teamsNode = item.get("teams");
      Integer maximumHome = integer(item.get("max_home"));
      if (teamsNode == null || !teamsNode.isArray() || teamsNode.size() < 3) {
        problem(where + ": 'teams' must be a list of at least 3 teams");
        return null;
      }
      List<String> groupTeams = new ArrayList<>();
      for (JsonNode node : teamsNode) {
        String team = knownTeam(node, where);
        if (team != null) {
          groupTeams.add(team);
        }
      }
      if (new HashSet<>(groupTeams).size() != groupTeams.size()) {
        problem(where + ": repeated team in security group");
        return null;
      }
      if (maximumHome == null || maximumHome < 0) {
        problem(where + ": 'max_home' must be an integer >= 0");
        return null;
      }
      return groupTeams.size() != teamsNode.size()
          ? null
          : new OfficialSecurityGroup(id, groupTeams, maximumHome);
    }

    private List<OfficialPair> parseTopMatches() {
      JsonNode node = root.get("top_matches");
      if (node == null) {
        return List.of();
      }
      if (!node.isArray()) {
        problem("'top_matches' must be a list of pairs");
        return List.of();
      }
      List<OfficialPair> result = new ArrayList<>();
      for (int index = 0; index < node.size(); index++) {
        OfficialPair pair = pair(node.get(index), "top_matches[" + index + "]");
        if (pair != null) {
          result.add(pair);
        }
      }
      return List.copyOf(result);
    }

    private List<String> parseScored(
        List<OfficialTelevisionPick> televisionPicks,
        List<OfficialSecurityPair> securityPairs,
        List<OfficialTeamRounds> homeForbidden,
        List<OfficialTeamRounds> homeRequired,
        List<OfficialPairRounds> forbiddenMatches,
        List<OfficialSeparatedMatches> separatedMatches,
        List<OfficialSecurityGroup> securityGroups,
        List<OfficialPair> topMatches) {
      JsonNode node = root.get("scored");
      if (node == null) {
        return List.of();
      }
      if (!node.isArray()) {
        warnings.add("'scored' must be a list of condition codes");
        return List.of();
      }
      List<String> codes = new ArrayList<>();
      for (JsonNode code : node) {
        if (!code.isTextual()) {
          warnings.add("'scored' must contain only condition codes");
          return List.of();
        }
        if (!RULE_CODES.contains(code.textValue())) {
          warnings.add("'scored' contains an unknown condition code");
        }
        if (!codes.contains(code.textValue())) {
          codes.add(code.textValue());
        }
      }
      if (codes.contains("K5") && codes.contains("K9")) {
        warnings.add("'scored' contains mutually exclusive K5 and K9");
      }
      Map<String, Boolean> exercised = new HashMap<>();
      exercised.put("K1", legs == 2);
      exercised.put("K4", teams.size() % 2 == 1);
      exercised.put("K9", legs == 2);
      exercised.put("K3", teams.size() == 16 || teams.size() == 20 || teams.size() == 24);
      exercised.put("L1", teams.size() == 16 && legs == 1);
      exercised.put("L2", teams.size() == 16 && legs == 2);
      Set<Integer> pickedRounds = new HashSet<>();
      televisionPicks.forEach(pick -> pickedRounds.add(pick.round()));
      int roundCount = roundCount();
      exercised.put(
          "L3", teams.size() == 16 && pickedRounds.size() == roundCount && roundCount > 0);
      exercised.put(
          "L4", teams.size() == 16 && !securityPairs.isEmpty() && !securityGroups.isEmpty());
      exercised.put("L5", teams.size() == 16);
      exercised.put("K7", maxBreaksPerTeam.isPresent());
      exercised.put("K10", !topMatches.isEmpty());
      exercised.put("K13", !homeForbidden.isEmpty());
      exercised.put("K14", !homeRequired.isEmpty());
      exercised.put("K15", !forbiddenMatches.isEmpty());
      exercised.put("K16", !separatedMatches.isEmpty());
      exercised.put("K17", !securityGroups.isEmpty());
      exercised.put("K18", root.has("max_streak"));
      for (String code : codes) {
        if (exercised.containsKey(code) && !exercised.get(code)) {
          warnings.add("'scored' contains a condition that the test data do not exercise: " + code);
        }
      }
      return List.copyOf(codes);
    }

    private Map<String, JsonNode> parseResourceFields() {
      Map<String, JsonNode> fields = new HashMap<>();
      for (String field : RESOURCE_FIELDS) {
        JsonNode node = root.get(field);
        if (node != null) {
          fields.put(field, node.deepCopy());
        }
      }
      return Map.copyOf(fields);
    }

    private Integer parsePlayedRounds() {
      Integer playedRounds = integer(root.get("played_rounds"));
      if (playedRounds == null || playedRounds < 1 || playedRounds >= roundCount()) {
        problem("K23 requires played_rounds between 1 and the final round");
        return null;
      }
      return playedRounds;
    }

    private List<OfficialPreviousMatch> parsePreviousSchedule() {
      JsonNode schedule = root.get("previous_schedule");
      if (schedule == null || !schedule.isArray()) {
        problem("K23 requires previous_schedule to be a list");
        return List.of();
      }
      List<OfficialPreviousMatch> matches = new ArrayList<>();
      Set<OfficialPreviousMatch> unique = new HashSet<>();
      for (int index = 0; index < schedule.size(); index++) {
        JsonNode node = schedule.get(index);
        String where = "previous_schedule[" + index + "]";
        if (!node.isObject()) {
          problem(where + ": expected a match object");
          continue;
        }
        Integer round = round(node.get("round"), where);
        String home = knownTeam(node.get("home"), where);
        String away = knownTeam(node.get("away"), where);
        if (home != null && home.equals(away)) {
          problem(where + ": a team cannot play itself");
        }
        if (round == null || home == null || away == null || home.equals(away)) {
          continue;
        }
        OfficialPreviousMatch match = new OfficialPreviousMatch(round, home, away);
        if (!unique.add(match)) {
          problem(where + ": duplicate previous match");
        } else {
          matches.add(match);
        }
      }
      return List.copyOf(matches);
    }

    private void checkSecurityPairOverlap(List<OfficialSecurityPair> pairs) {
      Map<String, List<String>> idsByTeam = new HashMap<>();
      for (OfficialSecurityPair pair : pairs) {
        idsByTeam
            .computeIfAbsent(pair.teams().first(), ignored -> new ArrayList<>())
            .add(pair.id());
        idsByTeam
            .computeIfAbsent(pair.teams().second(), ignored -> new ArrayList<>())
            .add(pair.id());
      }
      idsByTeam.forEach(
          (team, ids) -> {
            if (ids.size() > 1) {
              warnings.add("team " + team + " belongs to multiple security pairs");
            }
          });
    }

    private <T> List<T> parseIdList(String name, IdItemParser<T> parser) {
      JsonNode node = root.get(name);
      if (node == null) {
        return List.of();
      }
      if (!node.isArray()) {
        problem("'" + name + "' must be a list");
        return List.of();
      }
      List<T> result = new ArrayList<>();
      for (int index = 0; index < node.size(); index++) {
        JsonNode item = node.get(index);
        String where = name + "[" + index + "]";
        if (!item.isObject()) {
          problem(where + ": expected an object");
          continue;
        }
        String id = itemId(item, where, name);
        String details = name + "[" + (id == null ? index : id) + "]";
        T parsed = parser.parse(item, details, id);
        if (id != null && parsed != null) {
          result.add(parsed);
        }
      }
      return List.copyOf(result);
    }

    private String itemId(JsonNode item, String where, String field) {
      JsonNode node = item.get("id");
      if (!isName(node)) {
        problem(where + ": 'id' must be a non-empty string");
        return null;
      }
      String id = node.textValue();
      if (RULE_CODES.contains(id)) {
        problem(where + ": id is a reserved rule code");
        return null;
      }
      String previous = seenIds.putIfAbsent(id, field);
      if (previous != null) {
        problem(where + ": duplicate id (also in " + previous + ")");
        return null;
      }
      return id;
    }

    private OfficialPair pair(JsonNode node, String where) {
      if (node == null || !node.isArray() || node.size() != 2) {
        problem(where + ": expected a list of 2 teams");
        return null;
      }
      String first = knownTeam(node.get(0), where);
      String second = knownTeam(node.get(1), where);
      if (first == null || second == null) {
        return null;
      }
      if (first.equals(second)) {
        problem(where + ": a team cannot play itself");
        return null;
      }
      return new OfficialPair(first, second);
    }

    private List<Integer> rounds(JsonNode node, String where) {
      if (node == null || !node.isArray() || node.isEmpty()) {
        problem(where + ": 'rounds' must be a non-empty list");
        return null;
      }
      LinkedHashSet<Integer> parsed = new LinkedHashSet<>();
      boolean valid = true;
      for (JsonNode roundNode : node) {
        Integer round = round(roundNode, where);
        if (round == null) {
          valid = false;
        } else {
          parsed.add(round);
        }
      }
      return valid ? parsed.stream().sorted().toList() : null;
    }

    private Integer round(JsonNode node, String where) {
      Integer value = integer(node);
      if (value == null || value < 1 || value > roundCount()) {
        problem(where + ": round must be an integer within the season");
        return null;
      }
      return value;
    }

    private String knownTeam(JsonNode node, String where) {
      if (!isName(node)) {
        problem(where + ": team name must be a non-empty string");
        return null;
      }
      String team = node.textValue();
      if (!teamSet.contains(team)) {
        problem(where + ": unknown team");
        return null;
      }
      return team;
    }

    private OfficialPair canonical(OfficialPair pair) {
      return pair.first().compareTo(pair.second()) <= 0
          ? pair
          : new OfficialPair(pair.second(), pair.first());
    }

    private int roundCount() {
      if (teams.isEmpty()) {
        return 0;
      }
      int roundsPerLeg = teams.size() % 2 == 0 ? teams.size() - 1 : teams.size();
      return roundsPerLeg * legs;
    }

    private void problem(String message) {
      problems.add(message);
    }
  }

  @FunctionalInterface
  private interface IdItemParser<T> {
    T parse(JsonNode item, String where, String id);
  }

  private static boolean isName(JsonNode node) {
    return node != null && node.isTextual() && !node.textValue().isEmpty();
  }

  private static Integer integer(JsonNode node) {
    return node != null && node.isIntegralNumber() && node.canConvertToInt()
        ? node.intValue()
        : null;
  }
}
