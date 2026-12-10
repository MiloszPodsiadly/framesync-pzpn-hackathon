package com.framesync.bootstrap.api.v1;

import com.framesync.application.port.out.CompetitionSeasonRepository;
import com.framesync.application.port.out.PlanningProblemRepository;
import com.framesync.application.port.out.ScheduleRepository;
import com.framesync.application.usecase.PlanningProblemNotFoundException;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.CompetitionSeasonResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.PlanningInputResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.ScheduleSummaryResponse;
import com.framesync.domain.Ids.CompetitionSeasonId;
import com.framesync.domain.PlanningProblem;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/competition-seasons")
public class CompetitionSeasonController {
  private final CompetitionSeasonRepository competitionSeasonRepository;
  private final PlanningProblemRepository planningProblemRepository;
  private final ScheduleRepository scheduleRepository;
  private final ApiResponseMapper responseMapper;

  public CompetitionSeasonController(
      CompetitionSeasonRepository competitionSeasonRepository,
      PlanningProblemRepository planningProblemRepository,
      ScheduleRepository scheduleRepository,
      ApiResponseMapper responseMapper) {
    this.competitionSeasonRepository = competitionSeasonRepository;
    this.planningProblemRepository = planningProblemRepository;
    this.scheduleRepository = scheduleRepository;
    this.responseMapper = responseMapper;
  }

  @GetMapping
  public List<CompetitionSeasonResponse> findAll() {
    return responseMapper.competitionSeasons(competitionSeasonRepository.findAll());
  }

  @GetMapping("/{competitionSeasonId}/planning-input")
  public PlanningInputResponse findPlanningInput(@PathVariable String competitionSeasonId) {
    PlanningProblem problem = requirePlanningProblem(competitionSeasonId);
    return responseMapper.planningInput(problem);
  }

  @GetMapping("/{competitionSeasonId}/schedules")
  public List<ScheduleSummaryResponse> findSchedules(@PathVariable String competitionSeasonId) {
    CompetitionSeasonId editionId = new CompetitionSeasonId(competitionSeasonId);
    boolean exists =
        competitionSeasonRepository.findAll().stream()
            .anyMatch(details -> details.competitionSeason().id().equals(editionId));
    if (!exists) {
      throw new PlanningProblemNotFoundException(competitionSeasonId);
    }
    return responseMapper.scheduleSummaries(
        scheduleRepository.findAllByCompetitionSeasonId(editionId));
  }

  private PlanningProblem requirePlanningProblem(String competitionSeasonId) {
    CompetitionSeasonId editionId = new CompetitionSeasonId(competitionSeasonId);
    return planningProblemRepository
        .findByCompetitionSeasonId(editionId)
        .orElseThrow(() -> new PlanningProblemNotFoundException(competitionSeasonId));
  }
}
