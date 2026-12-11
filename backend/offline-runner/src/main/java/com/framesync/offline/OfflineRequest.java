package com.framesync.offline;

import com.framesync.domain.RoundOnlyProblem;
import java.util.Objects;

public record OfflineRequest(RoundOnlyProblem problem, OfflineRunSettings runSettings) {
  public OfflineRequest {
    Objects.requireNonNull(problem, "problem");
    Objects.requireNonNull(runSettings, "runSettings");
  }
}
