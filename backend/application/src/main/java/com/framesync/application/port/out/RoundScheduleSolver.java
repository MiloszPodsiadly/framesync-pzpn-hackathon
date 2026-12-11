package com.framesync.application.port.out;

import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundSchedulingResult;

public interface RoundScheduleSolver {
  RoundSchedulingResult solve(RoundOnlyProblem problem);

  default RoundSchedulingResult solve(RoundOnlyProblem problem, RoundScheduleDeadline deadline) {
    return solve(problem);
  }
}
