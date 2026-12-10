package com.framesync.application.port.out;

import com.framesync.domain.PlanningProblem;
import com.framesync.domain.SchedulingResult;

public interface ScheduleSolver {
  SchedulingResult solve(PlanningProblem planningProblem);
}
