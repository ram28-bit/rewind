package com.rewind;

import com.github.benmanes.caffeine.cache.*;
import java.time.Duration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
class Catalog {

  final JdbcTemplate db;
  final Cache<String, Object> cache = Caffeine.newBuilder()
    .maximumSize(512)
    .expireAfterWrite(Duration.ofSeconds(1))
    .build();

  Catalog(JdbcTemplate db) {
    this.db = db;
  }

  Object events() {
    return cache.get("events", key ->
      db.queryForList(
        "SELECT e.*,count(s.id) AS capacity,count(s.id) FILTER(WHERE s.booking_id IS NULL) AS available,min(s.price_cents) AS from_price FROM events e JOIN seats s ON s.event_id=e.id GROUP BY e.id ORDER BY e.starts_at"
      )
    );
  }

  Object seats(String id) {
    return cache.get("seats:" + id, key ->
      db.queryForList(
        "SELECT s.id,s.row_label,s.number,s.section,s.price_cents,COALESCE(b.status,'AVAILABLE') AS status FROM seats s LEFT JOIN bookings b ON b.id=s.booking_id WHERE s.event_id=? ORDER BY s.row_label,s.number",
        id
      )
    );
  }

  void checkHealth() {
    cache.get("health", key -> {
      db.queryForObject("SELECT 1", Integer.class);
      return true;
    });
  }
}
