package com.framesync.domain;

import com.framesync.domain.Ids.ClubId;
import com.framesync.domain.Ids.TeamId;
import java.util.Objects;

public record Team(TeamId id, ClubId clubId, String name, TeamCategory category) {
  public Team {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(clubId, "clubId");
    name = DomainRules.requireText(name, "name");
    Objects.requireNonNull(category, "category");
  }
}
