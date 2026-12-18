package com.rewind;

import org.springframework.http.HttpStatus;

public class ApiException extends RuntimeException {

  final HttpStatus status;
  final String code;
  final int retryAfter;

  public ApiException(int status, String message) {
    this(status, message, "REQUEST_FAILED", 0);
  }

  public ApiException(int status, String message, String code, int retryAfter) {
    super(message);
    this.status = HttpStatus.valueOf(status);
    this.code = code;
    this.retryAfter = retryAfter;
  }
}
