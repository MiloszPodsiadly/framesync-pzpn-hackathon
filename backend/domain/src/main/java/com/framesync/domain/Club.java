package com.framesync.domain;

import com.framesync.domain.Ids.ClubId;
import java.util.Objects;

public record Club(ClubId id, String name, DataProvenance provenance) {
  public Club {
    Objects.requireNonNull(id, "id");
    name = DomainRules.requireText(name, "name");
    Objects.requireNonNull(provenance, "provenance");
  }
}
