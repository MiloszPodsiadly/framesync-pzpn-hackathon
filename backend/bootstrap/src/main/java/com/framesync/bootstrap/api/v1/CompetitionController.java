package com.framesync.bootstrap.api.v1;

import com.framesync.application.port.out.CompetitionCatalogRepository;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.CompetitionResponse;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/competitions")
public class CompetitionController {
  private final CompetitionCatalogRepository competitionCatalogRepository;
  private final ApiResponseMapper responseMapper;

  public CompetitionController(
      CompetitionCatalogRepository competitionCatalogRepository, ApiResponseMapper responseMapper) {
    this.competitionCatalogRepository = competitionCatalogRepository;
    this.responseMapper = responseMapper;
  }

  @GetMapping
  public List<CompetitionResponse> findAll() {
    return responseMapper.competitions(competitionCatalogRepository.findAll());
  }
}
