package com.framesync.domain;

import com.framesync.domain.Ids.CompetitionId;
import java.util.Objects;

public record Competition(
    CompetitionId id,
    CompetitionCode code,
    String name,
    CompetitionType type,
    CompetitionDataStatus dataStatus) {
  public Competition {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(code, "code");
    name = DomainRules.requireText(name, "name");
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(dataStatus, "dataStatus");
    if (type == CompetitionType.DEMONSTRATION
        && dataStatus == CompetitionDataStatus.REAL_SEASON_DATA_AVAILABLE) {
      throw new IllegalArgumentException(
          "A demonstration competition cannot claim real season data");
    }
  }
}
