package com.framesync.bootstrap.api.v1;

import com.framesync.application.port.in.GenerateSchedule;
import com.framesync.application.port.out.PlanningProblemRepository;
import com.framesync.application.port.out.ScheduleRepository;
import com.framesync.application.usecase.GenerateScheduleCommand;
import com.framesync.application.usecase.GenerateScheduleResult;
import com.framesync.application.usecase.PlanningProblemNotFoundException;
import com.framesync.application.usecase.ScheduleGenerationRejectedException;
import com.framesync.application.usecase.ScheduleValidationRejectedException;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.GenerateScheduleRequest;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.GenerateScheduleResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.ScheduleDetailsResponse;
import com.framesync.domain.CompetitionType;
import com.framesync.domain.Ids.CompetitionSeasonId;
import com.framesync.domain.Ids.ScheduleId;
import com.framesync.domain.Ids.VenueId;
import com.framesync.domain.Ids.VenueUnavailabilityId;
import com.framesync.domain.PlanningProblem;
import com.framesync.domain.SchedulingResult;
import com.framesync.domain.TimeInterval;
import com.framesync.domain.VenueUnavailability;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/api/v1")
public class ScheduleController {
  private final GenerateSchedule generateSchedule;
  private final PlanningProblemRepository planningProblemRepository;
  private final ScheduleRepository scheduleRepository;
  private final ApiResponseMapper responseMapper;

  public ScheduleController(
      GenerateSchedule generateSchedule,
      PlanningProblemRepository planningProblemRepository,
      ScheduleRepository scheduleRepository,
      ApiResponseMapper responseMapper) {
    this.generateSchedule = generateSchedule;
    this.planningProblemRepository = planningProblemRepository;
    this.scheduleRepository = scheduleRepository;
    this.responseMapper = responseMapper;
  }

  @PostMapping("/schedules/generate")
  public ResponseEntity<GenerateScheduleResponse> generate(
      @Valid @RequestBody GenerateScheduleRequest request) {
    CompetitionSeasonId editionId = new CompetitionSeasonId(request.competitionSeasonId());
    PlanningProblem problem =
        planningProblemRepository
            .findByCompetitionSeasonId(editionId)
            .orElseThrow(() -> new PlanningProblemNotFoundException(request.competitionSeasonId()));
    if (problem.competition().type() != CompetitionType.DEMONSTRATION) {
      throw new ApiRequestRejectedException(
          "demo_only", "Schedule generation is available only for the demonstration competition.");
    }

    List<VenueUnavailability> blocks = toVenueUnavailabilities(problem, request);
    try {
      GenerateScheduleResult result =
          generateSchedule.execute(new GenerateScheduleCommand(editionId, blocks));
      GenerateScheduleResponse response =
          responseMapper.generated(
              result.schedule(), result.schedulingResult(), result.validationReport(), problem);
      URI location =
          ServletUriComponentsBuilder.fromCurrentContextPath()
              .path("/api/v1/schedules/{scheduleId}")
              .buildAndExpand(result.schedule().id().value())
              .toUri();
      return ResponseEntity.created(location).body(response);
    } catch (ScheduleGenerationRejectedException rejected) {
      SchedulingResult result = rejected.schedulingResult();
      if (result.status() == com.framesync.domain.SolverStatus.MODEL_INVALID) {
        throw new SolverModelFailureException();
      }
      return ResponseEntity.ok(responseMapper.noSchedule(result));
    } catch (ScheduleValidationRejectedException invalidSolverOutput) {
      throw new SolverModelFailureException();
    }
  }

  @GetMapping("/schedules/{scheduleId}")
  public ScheduleDetailsResponse findSchedule(@PathVariable String scheduleId) {
    if (scheduleId.length() > 180) {
      throw new IllegalArgumentException("Schedule ID is too long");
    }
    ScheduleId id = new ScheduleId(scheduleId);
    var schedule =
        scheduleRepository
            .findById(id)
            .orElseThrow(() -> new ScheduleNotFoundException(scheduleId));
    PlanningProblem problem =
        planningProblemRepository
            .findByCompetitionSeasonId(schedule.competitionSeasonId())
            .orElseThrow(
                () -> new PlanningProblemNotFoundException(schedule.competitionSeasonId().value()));
    return responseMapper.scheduleDetails(schedule, problem);
  }

  private List<VenueUnavailability> toVenueUnavailabilities(
      PlanningProblem problem, GenerateScheduleRequest request) {
    Set<VenueId> knownVenueIds = new HashSet<>();
    problem.venues().forEach(venue -> knownVenueIds.add(venue.id()));
    Instant earliestAllowed =
        problem.roundWindows().stream()
            .map(window -> window.startsAt())
            .min(Instant::compareTo)
            .orElseThrow();
    Instant latestAllowed =
        problem.roundWindows().stream()
            .map(window -> window.endsAt())
            .max(Instant::compareTo)
            .orElseThrow();
    List<com.framesync.bootstrap.api.v1.dto.ApiDtos.VenueUnavailabilityRequest> requestedBlocks =
        request.venueUnavailability();
    for (var requested : requestedBlocks) {
      VenueId venueId = new VenueId(requested.venueId());
      if (!knownVenueIds.contains(venueId)) {
        throw new ApiRequestRejectedException(
            "unknown_venue", "Venue must belong to the selected demonstration season.");
      }
      Instant start = requested.start().toInstant();
      Instant end = requested.end().toInstant();
      if (start.isBefore(earliestAllowed) || end.isAfter(latestAllowed)) {
        throw new ApiRequestRejectedException(
            "interval_out_of_range",
            "Venue unavailability must fall within the configured round schedule window.");
      }
    }
    return java.util.stream.IntStream.range(0, requestedBlocks.size())
        .mapToObj(
            index -> {
              var requested = requestedBlocks.get(index);
              return new VenueUnavailability(
                  new VenueUnavailabilityId("request-block:" + index),
                  new VenueId(requested.venueId()),
                  new TimeInterval(requested.start().toInstant(), requested.end().toInstant()));
            })
        .toList();
  }
}
