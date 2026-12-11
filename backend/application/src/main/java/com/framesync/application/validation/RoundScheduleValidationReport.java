package com.framesync.application.validation;

import java.util.List;
import java.util.Objects;

public record RoundScheduleValidationReport(List<String> violations) {
  public RoundScheduleValidationReport {
    Objects.requireNonNull(violations, "violations");
    violations = List.copyOf(violations);
  }

  public boolean isValid() {
    return violations.isEmpty();
  }
}
