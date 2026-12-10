package com.framesync.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.framesync.application.port.out.PlanningProblemRepository;
import com.framesync.application.port.out.ScheduleRepository;
import com.framesync.application.port.out.ScheduleSolver;
import com.framesync.application.testing.ValidDemoSchedule;
import com.framesync.application.validation.ScheduleValidator;
import com.framesync.domain.Ids.ScheduleId;
import com.framesync.domain.Ids.VenueUnavailabilityId;
import com.framesync.domain.PlanningProblem;
import com.framesync.domain.Schedule;
import com.framesync.domain.SchedulingResult;
import com.framesync.domain.SolverStatus;
import com.framesync.domain.TimeInterval;
import com.framesync.domain.VenueUnavailability;
import com.framesync.domain.testing.PlanningProblemTestFactory;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class GenerateScheduleUseCaseTest {
  private static final Instant CREATED_AT = Instant.parse("2026-12-10T12:00:00Z");
  private static final Clock CLOCK = Clock.fixed(CREATED_AT, ZoneOffset.UTC);

  @Test
  void validatesThenSavesACompleteScheduleWithAStableEditionScopedInput() {
    PlanningProblem problem = PlanningProblemTestFactory.forEvenTeamCount(4);
    List<Schedule> saved = new ArrayList<>();
    List<PlanningProblem> solverInputs = new ArrayList<>();
    GenerateScheduleUseCase useCase =
        useCase(
            problem,
            input -> {
              solverInputs.add(input);
              return feasibleResult(ValidDemoSchedule.assignments(input));
            },
            saved,
            () -> new ScheduleId("schedule:first"));
    VenueUnavailability extraBlock =
        new VenueUnavailability(
            new VenueUnavailabilityId("block:request"),
            problem.venues().getFirst().id(),
            new TimeInterval(CREATED_AT, CREATED_AT.plusSeconds(600)));

    GenerateScheduleResult result =
        useCase.execute(
            new GenerateScheduleCommand(problem.competitionSeason().id(), List.of(extraBlock)));

    assertThat(result.schedule().id().value()).isEqualTo("schedule:first");
    assertThat(result.schedule().createdAt()).isEqualTo(CREATED_AT);
    assertThat(result.schedule().assignments()).hasSize(12);
    assertThat(result.validationReport().isValid()).isTrue();
    assertThat(saved).containsExactly(result.schedule());
    assertThat(solverInputs).hasSize(1);
    assertThat(solverInputs.getFirst().venueUnavailabilities()).contains(extraBlock);
  }

  @Test
  void doesNotSaveWhenTheSolverHasNoSolution() {
    PlanningProblem problem = PlanningProblemTestFactory.forEvenTeamCount(4);
    List<Schedule> saved = new ArrayList<>();
    SchedulingResult infeasible =
        new SchedulingResult(
            SolverStatus.INFEASIBLE, List.of(), 0, Duration.ofMillis(3), List.of("blocked"));
    GenerateScheduleUseCase useCase =
        useCase(problem, ignored -> infeasible, saved, () -> new ScheduleId("schedule:never"));

    assertThatThrownBy(
            () ->
                useCase.execute(
                    new GenerateScheduleCommand(problem.competitionSeason().id(), List.of())))
        .isInstanceOf(ScheduleGenerationRejectedException.class)
        .satisfies(
            exception ->
                assertThat(
                        ((ScheduleGenerationRejectedException) exception)
                            .schedulingResult()
                            .status())
                    .isEqualTo(SolverStatus.INFEASIBLE));
    assertThat(saved).isEmpty();
  }

  @Test
  void rejectsAFeasibleButInvalidFakeSolverResultWithoutReplacingExistingSchedules() {
    PlanningProblem problem = PlanningProblemTestFactory.forEvenTeamCount(4);
    List<Schedule> saved = new ArrayList<>();
    Schedule prior =
        new Schedule(
            new ScheduleId("schedule:previous"),
            problem.competitionSeason().id(),
            CREATED_AT.minusSeconds(30),
            ValidDemoSchedule.assignments(problem),
            SolverStatus.OPTIMAL,
            288,
            Duration.ofMillis(20));
    saved.add(prior);
    List<com.framesync.domain.MatchAssignment> invalidAssignments =
        new ArrayList<>(ValidDemoSchedule.assignments(problem));
    var first = invalidAssignments.getFirst();
    invalidAssignments.set(
        0,
        new com.framesync.domain.MatchAssignment(
            first.fixtureId(),
            first.roundId(),
            first.kickoff(),
            problem.venues().stream()
                .map(com.framesync.domain.Venue::id)
                .filter(venueId -> !venueId.equals(first.venueId()))
                .findFirst()
                .orElseThrow(),
            first.occupiedDuration()));
    GenerateScheduleUseCase useCase =
        useCase(
            problem,
            ignored -> feasibleResult(invalidAssignments),
            saved,
            () -> new ScheduleId("schedule:rejected"));

    assertThatThrownBy(
            () ->
                useCase.execute(
                    new GenerateScheduleCommand(problem.competitionSeason().id(), List.of())))
        .isInstanceOf(ScheduleValidationRejectedException.class)
        .satisfies(
            exception ->
                assertThat(
                        ((ScheduleValidationRejectedException) exception)
                            .validationReport()
                            .violations())
                    .anySatisfy(
                        violation -> assertThat(violation.ruleCode()).isEqualTo("VENUE_INVALID")));
    assertThat(saved).containsExactly(prior);
  }

  @Test
  void releasesTheConcurrencyGuardWhenTheSolverThrows() {
    PlanningProblem problem = PlanningProblemTestFactory.forEvenTeamCount(4);
    AtomicInteger calls = new AtomicInteger();
    List<Schedule> saved = new ArrayList<>();
    GenerateScheduleUseCase useCase =
        useCase(
            problem,
            ignored -> {
              if (calls.getAndIncrement() == 0) {
                throw new IllegalStateException("solver failure");
              }
              return feasibleResult(ValidDemoSchedule.assignments(problem));
            },
            saved,
            () -> new ScheduleId("schedule:retry"));
    GenerateScheduleCommand command =
        new GenerateScheduleCommand(problem.competitionSeason().id(), List.of());

    assertThatThrownBy(() -> useCase.execute(command))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("solver failure");
    assertThat(useCase.execute(command).schedule().id().value()).isEqualTo("schedule:retry");
    assertThat(saved).hasSize(1);
  }

  @Test
  void rejectsConcurrentRequestsWhileOneSolveIsActive() throws Exception {
    PlanningProblem problem = PlanningProblemTestFactory.forEvenTeamCount(4);
    CountDownLatch solverStarted = new CountDownLatch(1);
    CountDownLatch allowSolverToFinish = new CountDownLatch(1);
    List<Schedule> saved = new ArrayList<>();
    ScheduleSolver solver =
        ignored -> {
          solverStarted.countDown();
          try {
            if (!allowSolverToFinish.await(5, TimeUnit.SECONDS)) {
              throw new IllegalStateException("test did not release the solver");
            }
          } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("solver test was interrupted", interrupted);
          }
          return feasibleResult(ValidDemoSchedule.assignments(problem));
        };
    GenerateScheduleUseCase useCase =
        useCase(problem, solver, saved, () -> new ScheduleId("schedule:concurrent"));
    GenerateScheduleCommand command =
        new GenerateScheduleCommand(problem.competitionSeason().id(), List.of());
    FutureTask<GenerateScheduleResult> firstCall = new FutureTask<>(() -> useCase.execute(command));
    Thread worker = new Thread(firstCall, "framesync-schedule-generation-test");
    worker.start();
    assertThat(solverStarted.await(5, TimeUnit.SECONDS)).isTrue();

    assertThatThrownBy(() -> useCase.execute(command))
        .isInstanceOf(ScheduleGenerationInProgressException.class);

    allowSolverToFinish.countDown();
    assertThat(firstCall.get(5, TimeUnit.SECONDS).schedule().assignments()).hasSize(12);
    assertThat(saved).hasSize(1);
  }

  @Test
  void enforcesTheAdditionalUnavailabilityInputLimit() {
    PlanningProblem problem = PlanningProblemTestFactory.forEvenTeamCount(4);
    List<VenueUnavailability> tooMany =
        java.util.stream.IntStream.rangeClosed(
                0, GenerateScheduleCommand.MAX_ADDITIONAL_VENUE_UNAVAILABILITIES)
            .mapToObj(
                index ->
                    new VenueUnavailability(
                        new VenueUnavailabilityId("block:" + index),
                        problem.venues().getFirst().id(),
                        new TimeInterval(
                            CREATED_AT.plusSeconds(index), CREATED_AT.plusSeconds(index + 1))))
            .toList();

    assertThatThrownBy(() -> new GenerateScheduleCommand(problem.competitionSeason().id(), tooMany))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("At most");
  }

  private static GenerateScheduleUseCase useCase(
      PlanningProblem problem,
      ScheduleSolver solver,
      List<Schedule> saved,
      java.util.function.Supplier<ScheduleId> ids) {
    PlanningProblemRepository planningRepository =
        editionId ->
            editionId.equals(problem.competitionSeason().id())
                ? Optional.of(problem)
                : Optional.empty();
    ScheduleRepository scheduleRepository =
        new ScheduleRepository() {
          @Override
          public void save(Schedule schedule) {
            saved.add(schedule);
          }

          @Override
          public List<Schedule> findAllByCompetitionSeasonId(
              com.framesync.domain.Ids.CompetitionSeasonId competitionSeasonId) {
            return saved.stream()
                .filter(schedule -> schedule.competitionSeasonId().equals(competitionSeasonId))
                .toList()
                .reversed();
          }

          @Override
          public Optional<Schedule> findById(ScheduleId scheduleId) {
            return saved.stream().filter(schedule -> schedule.id().equals(scheduleId)).findFirst();
          }

          @Override
          public Optional<Schedule> findLatestByCompetitionSeasonId(
              com.framesync.domain.Ids.CompetitionSeasonId competitionSeasonId) {
            return saved.stream()
                .filter(schedule -> schedule.competitionSeasonId().equals(competitionSeasonId))
                .reduce((first, second) -> second);
          }
        };
    return new GenerateScheduleUseCase(
        planningRepository, solver, new ScheduleValidator(), scheduleRepository, CLOCK, ids);
  }

  private static SchedulingResult feasibleResult(
      List<com.framesync.domain.MatchAssignment> assignments) {
    return new SchedulingResult(
        SolverStatus.FEASIBLE,
        assignments,
        288,
        Duration.ofMillis(20),
        List.of("fake solver result for use case validation"));
  }
}
