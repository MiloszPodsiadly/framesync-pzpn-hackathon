package com.framesync.domain;

import com.framesync.domain.Ids.CompetitionSeasonId;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.Ids.TeamVenueId;
import com.framesync.domain.Ids.VenueId;
import java.util.Objects;

public record TeamVenue(
    TeamVenueId id,
    CompetitionSeasonId competitionSeasonId,
    TeamId teamId,
    VenueId venueId,
    VenueRole role) {
  public TeamVenue {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(competitionSeasonId, "competitionSeasonId");
    Objects.requireNonNull(teamId, "teamId");
    Objects.requireNonNull(venueId, "venueId");
    Objects.requireNonNull(role, "role");
  }
}
