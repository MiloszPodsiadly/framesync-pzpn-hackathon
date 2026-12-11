package com.framesync.application.port.out;

import com.framesync.domain.Ids.CompetitionSeasonId;
import com.framesync.domain.PlanningProblem;
import java.util.Optional;

public interface PlanningProblemRepository {
  Optional<PlanningProblem> findByCompetitionSeasonId(CompetitionSeasonId competitionSeasonId);
}
