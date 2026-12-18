package com.rewind;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
public class Errors {

  @ExceptionHandler(ApiException.class)
  ResponseEntity<?> api(ApiException e) {
    var response = ResponseEntity.status(e.status);
    if (e.retryAfter > 0) response.header(
      "Retry-After",
      Integer.toString(e.retryAfter)
    );
    return response.body(
      Map.of(
        "message",
        e.getMessage(),
        "code",
        e.code,
        "retryAfterSeconds",
        e.retryAfter
      )
    );
  }

  @ExceptionHandler({
    org.springframework.jdbc.CannotGetJdbcConnectionException.class,
    org.springframework.dao.DataAccessResourceFailureException.class,
    org.springframework.dao.QueryTimeoutException.class,
  })
  ResponseEntity<?> unavailable(Exception e) {
    return ResponseEntity.status(503)
      .header("Retry-After", "2")
      .body(
        Map.of(
          "message",
          "The service is busy. Keep your place and retry shortly.",
          "code",
          "SERVER_BUSY",
          "retryAfterSeconds",
          2
        )
      );
  }

  @ExceptionHandler({
    MethodArgumentNotValidException.class,
    org.springframework.http.converter.HttpMessageNotReadableException.class,
    IllegalArgumentException.class,
  })
  ResponseEntity<?> invalid(Exception e) {
    return ResponseEntity.badRequest().body(
      Map.of("message", "Check the submitted values and try again.")
    );
  }

  @ExceptionHandler(org.springframework.dao.ConcurrencyFailureException.class)
  ResponseEntity<?> busy(Exception e) {
    return ResponseEntity.status(409).body(
      Map.of("message", "These seats are being updated. Refresh and try again.")
    );
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<?> unknown(Exception e) {
    org.slf4j.LoggerFactory.getLogger(Errors.class).error("Request failed", e);
    return ResponseEntity.internalServerError().body(
      Map.of(
        "message",
        "The request could not be completed. Refresh before trying again."
      )
    );
  }
}
