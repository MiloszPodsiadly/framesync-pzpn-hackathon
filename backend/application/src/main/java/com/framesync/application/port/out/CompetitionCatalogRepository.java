package com.framesync.application.port.out;

import com.framesync.domain.Competition;
import java.util.List;

public interface CompetitionCatalogRepository {
  List<Competition> findAll();
}
