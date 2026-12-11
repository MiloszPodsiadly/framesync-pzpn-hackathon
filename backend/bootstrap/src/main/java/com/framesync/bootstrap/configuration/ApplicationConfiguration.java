package com.framesync.bootstrap.configuration;

import com.framesync.application.port.in.GenerateSchedule;
import com.framesync.application.port.out.PlanningProblemRepository;
import com.framesync.application.port.out.ScheduleRepository;
import com.framesync.application.port.out.ScheduleSolver;
import com.framesync.application.usecase.GenerateScheduleUseCase;
import com.framesync.application.validation.ScheduleValidator;
import com.framesync.scheduling.CpSatScheduleSolver;
import com.framesync.scheduling.SolverOptions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ApplicationConfiguration {
  @Bean
  ScheduleSolver scheduleSolver() {
    return new CpSatScheduleSolver(SolverOptions.demoDefaults());
  }

  @Bean
  ScheduleValidator scheduleValidator() {
    return new ScheduleValidator();
  }

  @Bean
  GenerateSchedule generateSchedule(
      PlanningProblemRepository planningProblemRepository,
      ScheduleSolver scheduleSolver,
      ScheduleValidator scheduleValidator,
      ScheduleRepository scheduleRepository) {
    return new GenerateScheduleUseCase(
        planningProblemRepository, scheduleSolver, scheduleValidator, scheduleRepository);
  }
}
