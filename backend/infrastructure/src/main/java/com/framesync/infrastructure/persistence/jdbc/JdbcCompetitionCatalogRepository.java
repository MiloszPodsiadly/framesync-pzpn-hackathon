package com.framesync.infrastructure.persistence.jdbc;

import com.framesync.application.port.out.CompetitionCatalogRepository;
import com.framesync.domain.Competition;
import com.framesync.domain.CompetitionCode;
import com.framesync.domain.CompetitionDataStatus;
import com.framesync.domain.CompetitionType;
import com.framesync.domain.Ids.CompetitionId;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcCompetitionCatalogRepository implements CompetitionCatalogRepository {
  private static final String FIND_ALL =
      """
      SELECT competition_id, code, name, competition_type, data_status
      FROM framesync.competitions
      ORDER BY code
      """;

  private final JdbcClient jdbcClient;

  public JdbcCompetitionCatalogRepository(JdbcClient jdbcClient) {
    this.jdbcClient = jdbcClient;
  }

  @Override
  @Transactional(readOnly = true)
  public List<Competition> findAll() {
    return jdbcClient
        .sql(FIND_ALL)
        .query(
            (resultSet, rowNumber) ->
                new Competition(
                    new CompetitionId(resultSet.getString("competition_id")),
                    new CompetitionCode(resultSet.getString("code")),
                    resultSet.getString("name"),
                    CompetitionType.valueOf(resultSet.getString("competition_type")),
                    CompetitionDataStatus.valueOf(resultSet.getString("data_status"))))
        .list();
  }
}
