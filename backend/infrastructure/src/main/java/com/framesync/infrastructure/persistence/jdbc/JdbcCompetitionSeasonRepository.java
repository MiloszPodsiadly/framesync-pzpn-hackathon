package com.framesync.infrastructure.persistence.jdbc;

import com.framesync.application.port.out.CompetitionSeasonRepository;
import com.framesync.domain.Competition;
import com.framesync.domain.CompetitionCode;
import com.framesync.domain.CompetitionDataStatus;
import com.framesync.domain.CompetitionSeason;
import com.framesync.domain.CompetitionType;
import com.framesync.domain.DataProvenance;
import com.framesync.domain.Ids.CompetitionId;
import com.framesync.domain.Ids.CompetitionSeasonId;
import com.framesync.domain.Ids.SeasonId;
import com.framesync.domain.Season;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcCompetitionSeasonRepository implements CompetitionSeasonRepository {
  private static final String FIND_ALL =
      """
      SELECT cs.competition_season_id, cs.competition_id, cs.season_id,
             c.code, c.name AS competition_name, c.competition_type, c.data_status,
             s.name AS season_name, s.starts_on, s.ends_on, s.business_zone, s.provenance
      FROM framesync.competition_seasons cs
      JOIN framesync.competitions c ON c.competition_id = cs.competition_id
      JOIN framesync.seasons s ON s.season_id = cs.season_id
      ORDER BY c.code, s.starts_on DESC, cs.competition_season_id
      """;

  private final JdbcClient jdbcClient;

  public JdbcCompetitionSeasonRepository(JdbcClient jdbcClient) {
    this.jdbcClient = jdbcClient;
  }

  @Override
  @Transactional(readOnly = true)
  public List<CompetitionSeasonDetails> findAll() {
    return jdbcClient
        .sql(FIND_ALL)
        .query(
            (resultSet, rowNumber) -> {
              CompetitionId competitionId =
                  new CompetitionId(resultSet.getString("competition_id"));
              SeasonId seasonId = new SeasonId(resultSet.getString("season_id"));
              return new CompetitionSeasonDetails(
                  new CompetitionSeason(
                      new CompetitionSeasonId(resultSet.getString("competition_season_id")),
                      competitionId,
                      seasonId),
                  new Competition(
                      competitionId,
                      new CompetitionCode(resultSet.getString("code")),
                      resultSet.getString("competition_name"),
                      CompetitionType.valueOf(resultSet.getString("competition_type")),
                      CompetitionDataStatus.valueOf(resultSet.getString("data_status"))),
                  new Season(
                      seasonId,
                      resultSet.getString("season_name"),
                      resultSet.getObject("starts_on", LocalDate.class),
                      resultSet.getObject("ends_on", LocalDate.class),
                      ZoneId.of(resultSet.getString("business_zone")),
                      DataProvenance.valueOf(resultSet.getString("provenance"))));
            })
        .list();
  }
}
