package com.framesync.offline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class OfflineRequestParserTest {
  private final OfflineRequestParser parser = new OfflineRequestParser();

  @Test
  void parsesRoundOnlyInputAndUsesBoundedLocalDefaults() throws Exception {
    String json =
        """
        {
          "protocolVersion": 1,
          "format": "SINGLE",
          "teams": ["opaque/A", "opaque/B"],
          "rounds": [1],
          "maximumHomeAwayStreak": 3
        }
        """;

    OfflineRequest request = parser.parse(json.getBytes(StandardCharsets.UTF_8));

    assertThat(request.problem().teamIds())
        .extracting(team -> team.value())
        .containsExactly("opaque/A", "opaque/B");
    assertThat(request.runSettings().maxSearchTime()).hasSeconds(45);
    assertThat(request.runSettings().totalBudget()).hasSeconds(60);
    assertThat(request.runSettings().responseReserve()).hasSeconds(10);
  }

  @Test
  void rejectsUnsupportedProtocolVersionsAndMalformedReferences() {
    String unsupported =
        """
        {"protocolVersion": 2, "format":"SINGLE", "teams":[], "rounds":[], "maximumHomeAwayStreak":3}
        """;
    assertThatThrownBy(() -> parser.parse(unsupported.getBytes(StandardCharsets.UTF_8)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("protocolVersion 1");

    String unknownPickTeam =
        """
        {
          "protocolVersion": 1,
          "format": "SINGLE",
          "teams": ["team-A", "team-B"],
          "rounds": [1],
          "televisionPicks": [{"firstTeamId":"team-A", "secondTeamId":"unknown", "roundNumber":1}],
          "maximumHomeAwayStreak": 3
        }
        """;
    assertThatThrownBy(() -> parser.parse(unknownPickTeam.getBytes(StandardCharsets.UTF_8)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("unknown team");
  }
}
