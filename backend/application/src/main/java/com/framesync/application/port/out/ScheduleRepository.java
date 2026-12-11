package com.framesync.application.port.out;

import com.framesync.domain.Ids.CompetitionSeasonId;
import com.framesync.domain.Ids.ScheduleId;
import com.framesync.domain.Schedule;
import java.util.List;
import java.util.Optional;

public interface ScheduleRepository {
  void save(Schedule schedule);

  List<Schedule> findAllByCompetitionSeasonId(CompetitionSeasonId competitionSeasonId);

  Optional<Schedule> findById(ScheduleId scheduleId);

  Optional<Schedule> findLatestByCompetitionSeasonId(CompetitionSeasonId competitionSeasonId);
}
