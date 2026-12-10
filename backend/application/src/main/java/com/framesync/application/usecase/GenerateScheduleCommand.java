package com.framesync.application.usecase;

import com.framesync.domain.Ids.CompetitionSeasonId;
import com.framesync.domain.VenueUnavailability;
import java.util.List;
import java.util.Objects;

public record GenerateScheduleCommand(
    CompetitionSeasonId competitionSeasonId,
    List<VenueUnavailability> additionalVenueUnavailabilities) {
  public static final int MAX_ADDITIONAL_VENUE_UNAVAILABILITIES = 32;

  public GenerateScheduleCommand {
    Objects.requireNonNull(competitionSeasonId, "competitionSeasonId");
    Objects.requireNonNull(additionalVenueUnavailabilities, "additionalVenueUnavailabilities");
    additionalVenueUnavailabilities = List.copyOf(additionalVenueUnavailabilities);
    if (additionalVenueUnavailabilities.size() > MAX_ADDITIONAL_VENUE_UNAVAILABILITIES) {
      throw new IllegalArgumentException(
          "At most "
              + MAX_ADDITIONAL_VENUE_UNAVAILABILITIES
              + " venue unavailability intervals may be submitted");
    }
  }
}
