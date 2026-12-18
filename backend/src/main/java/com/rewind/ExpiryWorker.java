package com.rewind;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class ExpiryWorker {

  final JdbcTemplate db;
  final BookingService service;

  ExpiryWorker(JdbcTemplate db, BookingService service) {
    this.db = db;
    this.service = service;
  }

  @Scheduled(fixedDelay = 1000)
  public void run() {
    for (UUID id : db.queryForList(
      "SELECT id FROM bookings WHERE status='HELD' AND expires_at<=clock_timestamp() ORDER BY expires_at LIMIT 100",
      UUID.class
    )) {
      try {
        service.expire(id);
      } catch (org.springframework.dao.ConcurrencyFailureException e) {
        org.slf4j.LoggerFactory.getLogger(getClass()).warn(
          "Expiry will retry booking {}",
          id
        );
      }
    }
  }
}
