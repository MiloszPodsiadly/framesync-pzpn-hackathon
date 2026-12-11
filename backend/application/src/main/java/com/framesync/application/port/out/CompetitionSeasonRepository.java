package com.framesync.application.port.out;

import com.framesync.domain.Competition;
import com.framesync.domain.CompetitionSeason;
import com.framesync.domain.Season;
import java.util.List;

public interface CompetitionSeasonRepository {
  List<CompetitionSeasonDetails> findAll();

  record CompetitionSeasonDetails(
      CompetitionSeason competitionSeason, Competition competition, Season season) {}
}
