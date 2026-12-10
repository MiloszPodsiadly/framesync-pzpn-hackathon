package com.framesync.bootstrap.api.v1;

import com.framesync.application.usecase.PlanningProblemNotFoundException;
import com.framesync.application.usecase.ScheduleGenerationInProgressException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {
  @ExceptionHandler({
    MethodArgumentNotValidException.class,
    HttpMessageNotReadableException.class,
    ConstraintViolationException.class,
    IllegalArgumentException.class
  })
  public ResponseEntity<ProblemDetail> badRequest(Exception exception, HttpServletRequest request) {
    return problem(
        HttpStatus.BAD_REQUEST,
        "Bad Request",
        "The request contains missing or invalid values.",
        "invalid_request",
        request);
  }

  @ExceptionHandler({PlanningProblemNotFoundException.class, ScheduleNotFoundException.class})
  public ResponseEntity<ProblemDetail> notFound(
      RuntimeException exception, HttpServletRequest request) {
    return problem(
        HttpStatus.NOT_FOUND,
        "Not Found",
        "The requested competition season or schedule does not exist.",
        "resource_not_found",
        request);
  }

  @ExceptionHandler(ScheduleGenerationInProgressException.class)
  public ResponseEntity<ProblemDetail> generationInProgress(
      ScheduleGenerationInProgressException exception, HttpServletRequest request) {
    return problem(
        HttpStatus.CONFLICT,
        "Schedule Generation In Progress",
        "Another schedule calculation is already running on this backend instance.",
        "generation_in_progress",
        request);
  }

  @ExceptionHandler(ApiRequestRejectedException.class)
  public ResponseEntity<ProblemDetail> requestRejected(
      ApiRequestRejectedException exception, HttpServletRequest request) {
    return problem(
        HttpStatus.UNPROCESSABLE_CONTENT,
        "Unprocessable Entity",
        exception.getMessage(),
        exception.code(),
        request);
  }

  @ExceptionHandler(SolverModelFailureException.class)
  public ResponseEntity<ProblemDetail> internalFailure(
      RuntimeException exception, HttpServletRequest request) {
    return problem(
        HttpStatus.INTERNAL_SERVER_ERROR,
        "Internal Server Error",
        "The request could not be completed.",
        "internal_error",
        request);
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<ProblemDetail> unexpectedFailure(
      Exception exception, HttpServletRequest request) {
    return problem(
        HttpStatus.INTERNAL_SERVER_ERROR,
        "Internal Server Error",
        "The request could not be completed.",
        "internal_error",
        request);
  }

  private static ResponseEntity<ProblemDetail> problem(
      HttpStatus status, String title, String detail, String code, HttpServletRequest request) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setTitle(title);
    problem.setType(URI.create("about:blank"));
    problem.setInstance(URI.create(request.getRequestURI()));
    problem.setProperty("code", code);
    return ResponseEntity.status(status).body(problem);
  }
}
