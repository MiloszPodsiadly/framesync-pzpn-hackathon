package com.framesync.application.usecase;

import com.framesync.application.port.in.GenerateSchedule;
import com.framesync.application.port.out.PlanningProblemRepository;
import com.framesync.application.port.out.ScheduleRepository;
import com.framesync.application.port.out.ScheduleSolver;
import com.framesync.application.validation.ScheduleValidator;
import com.framesync.domain.Ids.ScheduleId;
import com.framesync.domain.PlanningProblem;
import com.framesync.domain.Schedule;
import com.framesync.domain.SchedulingResult;
import com.framesync.domain.ValidationReport;
import com.framesync.domain.VenueUnavailability;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

public final class GenerateScheduleUseCase implements GenerateSchedule {
  private static final AtomicBoolean GENERATION_IN_PROGRESS = new AtomicBoolean();

  private final PlanningProblemRepository planningProblemRepository;
  private final ScheduleSolver scheduleSolver;
  private final ScheduleValidator scheduleValidator;
  private final ScheduleRepository scheduleRepository;
  private final Clock clock;
  private final Supplier<ScheduleId> scheduleIdSupplier;

  public GenerateScheduleUseCase(
      PlanningProblemRepository planningProblemRepository,
      ScheduleSolver scheduleSolver,
      ScheduleValidator scheduleValidator,
      ScheduleRepository scheduleRepository) {
    this(
        planningProblemRepository,
        scheduleSolver,
        scheduleValidator,
        scheduleRepository,
        Clock.systemUTC(),
        () -> new ScheduleId("schedule:" + UUID.randomUUID()));
  }

  GenerateScheduleUseCase(
      PlanningProblemRepository planningProblemRepository,
      ScheduleSolver scheduleSolver,
      ScheduleValidator scheduleValidator,
      ScheduleRepository scheduleRepository,
      Clock clock,
      Supplier<ScheduleId> scheduleIdSupplier) {
    this.planningProblemRepository = planningProblemRepository;
    this.scheduleSolver = scheduleSolver;
    this.scheduleValidator = scheduleValidator;
    this.scheduleRepository = scheduleRepository;
    this.clock = clock;
    this.scheduleIdSupplier = scheduleIdSupplier;
  }

  @Override
  public GenerateScheduleResult execute(GenerateScheduleCommand command) {
    if (!GENERATION_IN_PROGRESS.compareAndSet(false, true)) {
      throw new ScheduleGenerationInProgressException();
    }
    try {
      PlanningProblem baseProblem =
          planningProblemRepository
              .findByCompetitionSeasonId(command.competitionSeasonId())
              .orElseThrow(
                  () ->
                      new PlanningProblemNotFoundException(command.competitionSeasonId().value()));
      PlanningProblem planningProblem =
          withAdditionalUnavailabilities(baseProblem, command.additionalVenueUnavailabilities());

      SchedulingResult result = scheduleSolver.solve(planningProblem);
      if (!result.status().hasSolution()) {
        throw new ScheduleGenerationRejectedException(result);
      }

      ValidationReport validationReport =
          scheduleValidator.validate(planningProblem, result.assignments());
      if (!validationReport.isValid()) {
        throw new ScheduleValidationRejectedException(result, validationReport);
      }

      Schedule schedule =
          new Schedule(
              scheduleIdSupplier.get(),
              planningProblem.competitionSeason().id(),
              clock.instant(),
              result.assignments(),
              result.status(),
              result.candidateCount(),
              result.solverDuration());
      scheduleRepository.save(schedule);
      return new GenerateScheduleResult(schedule, result, validationReport);
    } finally {
      GENERATION_IN_PROGRESS.set(false);
    }
  }

  private static PlanningProblem withAdditionalUnavailabilities(
      PlanningProblem source, List<VenueUnavailability> additionalUnavailabilities) {
    if (additionalUnavailabilities.isEmpty()) {
      return source;
    }
    List<VenueUnavailability> allUnavailabilities = new ArrayList<>(source.venueUnavailabilities());
    allUnavailabilities.addAll(additionalUnavailabilities);
    return new PlanningProblem(
        source.competition(),
        source.season(),
        source.competitionSeason(),
        source.clubs(),
        source.teams(),
        source.participations(),
        source.venues(),
        source.teamVenues(),
        source.rounds(),
        source.roundWindows(),
        source.fixtures(),
        allUnavailabilities,
        source.matchDuration());
  }
}
