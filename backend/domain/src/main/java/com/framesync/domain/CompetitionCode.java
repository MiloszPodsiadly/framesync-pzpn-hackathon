package com.framesync.domain;

import java.util.Objects;
import java.util.regex.Pattern;

public record CompetitionCode(String value) {
  private static final Pattern VALID_CODE = Pattern.compile("[A-Z][A-Z0-9_]{1,39}");

  public CompetitionCode {
    Objects.requireNonNull(value, "value");
    if (!VALID_CODE.matcher(value).matches()) {
      throw new IllegalArgumentException(
          "Competition code must be uppercase letters, digits, or underscores");
    }
  }
}
