package com.rewind;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.LongAdder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class SurgeFilter extends OncePerRequestFilter {

  final Semaphore requests, bookings, auth;
  final int maxRequests, maxBookings;
  final LongAdder rejected = new LongAdder(),
    seen = new LongAdder();

  SurgeFilter(
    @Value("${rewind.surge.max-inflight}") int maxRequests,
    @Value("${rewind.surge.max-booking-inflight}") int maxBookings,
    @Value("${rewind.surge.max-auth-inflight}") int maxAuth
  ) {
    auth = new Semaphore(maxAuth);
    this.maxRequests = maxRequests;
    this.maxBookings = maxBookings;
    requests = new Semaphore(maxRequests);
    bookings = new Semaphore(maxBookings);
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !request.getRequestURI().startsWith("/api/");
  }

  @Override
  protected void doFilterInternal(
    HttpServletRequest request,
    HttpServletResponse response,
    FilterChain chain
  ) throws IOException, ServletException {
    seen.increment();
    boolean write =
      "POST".equals(request.getMethod()) &&
      (request.getRequestURI().equals("/api/holds") ||
        request.getRequestURI().startsWith("/api/bookings/") ||
        request.getRequestURI().startsWith("/api/admin/"));
    boolean authRequest =
      request.getRequestURI().equals("/api/auth/login") ||
      request.getRequestURI().equals("/api/auth/register");
    boolean gotAuth = !authRequest || auth.tryAcquire();
    boolean gotRequest = requests.tryAcquire(),
      gotBooking = !write || bookings.tryAcquire();
    if (!gotRequest || !gotBooking || !gotAuth) {
      if (authRequest && gotAuth) auth.release();
      if (gotRequest) requests.release();
      if (write && gotBooking) bookings.release();
      rejected.increment();
      response.setStatus(503);
      response.setContentType("application/json");
      response.setHeader("Retry-After", "2");
      response
        .getWriter()
        .write(
          "{\"message\":\"Traffic is busy. Please retry shortly.\",\"code\":\"SERVER_BUSY\",\"retryAfterSeconds\":2}"
        );
      return;
    }
    try {
      chain.doFilter(request, response);
    } finally {
      requests.release();
      if (write) bookings.release();
      if (authRequest) auth.release();
    }
  }
}
