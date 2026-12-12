package com.framesync.offline.official;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class OfficialRequestParserTest {
  private final OfficialRequestParser parser = new OfficialRequestParser();

  @Test
  void preservesExactNamesAndDecodesAllSevenHardConstraintLists() throws Exception {
    String input =
        """
        {
          "schema_version": "2.0",
          "teams": ["007", " Żółć ", "C", "D", "E", "F", "G", "H"],
          "legs": 1,
          "tv_picks": [{"id":"tv-1","round":1,"teams":["007"," Żółć "],"home":" Żółć "}],
          "security_pairs": [
            {"id":"safe-1","teams":["007","C"]},
            {"id":"safe-2","teams":["007","D"]}
          ],
          "home_forbidden": [{"id":"no-home","team":"C","rounds":[2,1,1]}],
          "home_required": [{"id":"must-home","team":"D","rounds":[3]}],
          "forbidden_match": [{"id":"no-match","teams":["E","F"],"rounds":[4]}],
          "separated_matches": [{"id":"apart","matches":[["C","D"],["E","F"]],"min_gap":2}],
          "security_groups": [{"id":"group","teams":["C","D","E"],"max_home":2}],
          "top_matches": [["007","G"]],
          "scored": ["K5", "K5", "K99"],
          "referees": [{"id":"ref-1","city":"Town","unavailable_rounds":[2]}],
          "team_cities": {"007":"Town"},
          "allowed_times": ["15:00"],
          "latest_kickoff": {"007":{"2":"16:00"}}
        }
        """;

    OfficialCompetitionRequest request = parser.parse(input.getBytes(StandardCharsets.UTF_8));

    assertThat(request.isValid()).isTrue();
    assertThat(request.teams()).containsExactly("007", " Żółć ", "C", "D", "E", "F", "G", "H");
    assertThat(request.televisionPicks())
        .containsExactly(
            new OfficialCompetitionRequest.OfficialTelevisionPick(
                "tv-1", 1, new OfficialCompetitionRequest.OfficialPair("007", " Żółć "), " Żółć "));
    assertThat(request.securityPairs()).hasSize(2);
    assertThat(request.homeForbidden().getFirst().rounds()).containsExactly(1, 2);
    assertThat(request.homeRequired()).hasSize(1);
    assertThat(request.forbiddenMatches()).hasSize(1);
    assertThat(request.separatedMatches().getFirst().minimumGap()).isEqualTo(2);
    assertThat(request.securityGroups().getFirst().maximumHome()).isEqualTo(2);
    assertThat(request.topMatches())
        .containsExactly(new OfficialCompetitionRequest.OfficialPair("007", "G"));
    assertThat(request.scored()).containsExactly("K5", "K99");
    assertThat(request.warnings())
        .anyMatch(warning -> warning.contains("schema_version"))
        .anyMatch(warning -> warning.contains("multiple security pairs"))
        .anyMatch(warning -> warning.contains("unknown condition code"));
    assertThat(request.problems()).isEmpty();
    JsonNode referees = request.resourceFields().get("referees");
    assertThat(referees.isArray()).isTrue();
    assertThat(referees.get(0).path("id").asText()).isEqualTo("ref-1");
  }

  @Test
  void treatsSchemaVersionAndScoredMetadataIssuesAsWarnings() {
    OfficialCompetitionRequest request =
        parse(
            """
            {"schema_version":"99.0","teams":["A","B"],"legs":1,"scored":[true]}
            """);

    assertThat(request.isValid()).isTrue();
    assertThat(request.warnings()).isNotEmpty();
  }

  @Test
  void reportsOddLeagueWithoutByesAsInvalidButAcceptsItWhenByesAreEnabled() {
    OfficialCompetitionRequest invalid = parse("{\"teams\":[\"A\",\"B\",\"C\"]}");
    OfficialCompetitionRequest valid = parse("{\"teams\":[\"A\",\"B\",\"C\"],\"allow_byes\":true}");

    assertThat(invalid.isValid()).isFalse();
    assertThat(invalid.problems()).anyMatch(problem -> problem.contains("allow_byes"));
    assertThat(valid.isValid()).isTrue();
    assertThat(valid.allowByes()).isTrue();
  }

  @Test
  void recognizesK3ForEveryOfficialLeagueSize() {
    for (int teamCount : new int[] {16, 20, 24}) {
      String teams =
          IntStream.range(0, teamCount)
              .mapToObj(index -> "\"Team " + index + "\"")
              .collect(Collectors.joining(","));

      OfficialCompetitionRequest request = parse("{\"teams\":[" + teams + "],\"scored\":[\"K3\"]}");

      assertThat(request.isValid()).isTrue();
      assertThat(request.warnings()).noneMatch(warning -> warning.contains("K3"));
    }
  }

  @Test
  void parsesK23RepairFieldsAndKeepsNewRestrictionsSeparateFromTheOldRules() {
    OfficialCompetitionRequest request = parse(validRepairInput());

    assertThat(request.isValid()).isTrue();
    assertThat(request.mode()).isEqualTo("in_season");
    assertThat(request.playedRounds()).isEqualTo(1);
    assertThat(request.previousSchedule()).hasSize(6);
    assertThat(request.televisionPicks()).hasSize(1);
    assertThat(request.newTelevisionPicks()).hasSize(1);
    assertThat(request.homeForbidden()).hasSize(1);
    assertThat(request.problems()).isEmpty();
  }

  @Test
  void rejectsK23WithoutRepairModeOrAValidPlayedPrefixAndRejectsDuplicateOldMatches() {
    String valid = validRepairInput();
    OfficialCompetitionRequest missingMode = parse(valid.replace("\"mode\": \"in_season\",", ""));
    OfficialCompetitionRequest multipleLegs = parse(valid.replace("\"legs\": 1", "\"legs\": 2"));
    OfficialCompetitionRequest emptyPrefix =
        parse(valid.replace("\"played_rounds\": 1", "\"played_rounds\": 0"));
    OfficialCompetitionRequest duplicatePreviousMatch =
        parse(
            valid.replace(
                "{\"round\":3,\"home\":\"B\",\"away\":\"C\"}",
                "{\"round\":3,\"home\":\"B\",\"away\":\"C\"},"
                    + "{\"round\":3,\"home\":\"B\",\"away\":\"C\"}"));

    assertThat(missingMode.problems()).anyMatch(problem -> problem.contains("mode=in_season"));
    assertThat(multipleLegs.problems()).anyMatch(problem -> problem.contains("single leg"));
    assertThat(emptyPrefix.problems()).anyMatch(problem -> problem.contains("played_rounds"));
    assertThat(duplicatePreviousMatch.problems())
        .anyMatch(problem -> problem.contains("duplicate previous match"));
  }

  @Test
  void rejectsBooleanIntegersDuplicateAndReservedConditionIds() {
    OfficialCompetitionRequest booleanLegs = parse("{\"teams\":[\"A\",\"B\"],\"legs\":true}");
    OfficialCompetitionRequest duplicateIds =
        parse(
            """
            {"teams":["A","B"],"tv_picks":[{"id":"same","round":1,"teams":["A","B"]}],
             "security_pairs":[{"id":"same","teams":["A","B"]}]}
            """);
    OfficialCompetitionRequest reservedId =
        parse(
            """
            {"teams":["A","B"],"tv_picks":[{"id":"K5","round":1,"teams":["A","B"]}]}
            """);

    assertThat(booleanLegs.isValid()).isFalse();
    assertThat(duplicateIds.problems()).anyMatch(problem -> problem.contains("duplicate id"));
    assertThat(reservedId.problems()).anyMatch(problem -> problem.contains("reserved rule code"));
  }

  @Test
  void rejectsDuplicateJsonKeysInsteadOfSilentlyOverwritingThem() {
    OfficialCompetitionRequest request =
        parser.parse(
            "{\"teams\":[\"A\",\"B\"],\"legs\":1,\"legs\":2}".getBytes(StandardCharsets.UTF_8));

    assertThat(request.isValid()).isFalse();
    assertThat(request.problems()).hasSize(1);
  }

  private OfficialCompetitionRequest parse(String json) {
    return parser.parse(json.getBytes(StandardCharsets.UTF_8));
  }

  private static String validRepairInput() {
    return """
        {
          "teams": ["A", "B", "C", "D"],
          "legs": 1,
          "scored": ["K23"],
          "mode": "in_season",
          "played_rounds": 1,
          "tv_picks": [{"id":"old-tv","round":2,"teams":["A","C"],"home":"A"}],
          "new_tv_picks": [{"id":"new-tv","round":3,"teams":["B","C"],"home":"B"}],
          "home_forbidden": [{"id":"closure","team":"A","rounds":[2]}],
          "previous_schedule": [
            {"round":1,"home":"A","away":"B"},
            {"round":1,"home":"C","away":"D"},
            {"round":2,"home":"A","away":"C"},
            {"round":2,"home":"B","away":"D"},
            {"round":3,"home":"A","away":"D"},
            {"round":3,"home":"B","away":"C"}
          ]
        }
        """;
  }
}
