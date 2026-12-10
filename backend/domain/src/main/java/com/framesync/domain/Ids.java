package com.framesync.domain;

import java.util.Objects;

public final class Ids {
  private Ids() {}

  private static String requireId(String value, String type) {
    Objects.requireNonNull(value, type + " value");
    if (value.isBlank() || value.chars().anyMatch(Character::isISOControl)) {
      throw new IllegalArgumentException(
          type + " value must be non-blank and contain no control characters");
    }
    return value;
  }

  public record CompetitionId(String value) {
    public CompetitionId {
      value = requireId(value, "CompetitionId");
    }
  }

  public record SeasonId(String value) {
    public SeasonId {
      value = requireId(value, "SeasonId");
    }
  }

  public record CompetitionSeasonId(String value) {
    public CompetitionSeasonId {
      value = requireId(value, "CompetitionSeasonId");
    }
  }

  public record ClubId(String value) {
    public ClubId {
      value = requireId(value, "ClubId");
    }
  }

  public record TeamId(String value) {
    public TeamId {
      value = requireId(value, "TeamId");
    }
  }

  public record ParticipationId(String value) {
    public ParticipationId {
      value = requireId(value, "ParticipationId");
    }
  }

  public record VenueId(String value) {
    public VenueId {
      value = requireId(value, "VenueId");
    }
  }

  public record TeamVenueId(String value) {
    public TeamVenueId {
      value = requireId(value, "TeamVenueId");
    }
  }

  public record RoundId(String value) {
    public RoundId {
      value = requireId(value, "RoundId");
    }
  }

  public record FixtureId(String value) {
    public FixtureId {
      value = requireId(value, "FixtureId");
    }
  }

  public record ScheduleId(String value) {
    public ScheduleId {
      value = requireId(value, "ScheduleId");
    }
  }

  public record VenueUnavailabilityId(String value) {
    public VenueUnavailabilityId {
      value = requireId(value, "VenueUnavailabilityId");
    }
  }
}
