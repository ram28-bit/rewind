package com.rewind;

import jakarta.servlet.http.HttpSession;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class Api {

  final JdbcTemplate db;
  final Catalog catalog;
  final BookingService bookings;
  final RecoveryService recovery;
  final boolean demo;
  final boolean demoLoginEnabled;
  final ApplicationAvailability availability;

  Api(
    JdbcTemplate db,
    BookingService bookings,
    RecoveryService recovery,
    @Value("${rewind.demo}") boolean demo,
    @Value("${rewind.demo-login-enabled}") boolean demoLoginEnabled,
    ApplicationAvailability availability,
    Catalog catalog
  ) {
    this.db = db;
    this.bookings = bookings;
    this.recovery = recovery;
    this.demo = demo;
    this.demoLoginEnabled = demoLoginEnabled;
    this.availability = availability;
    this.catalog = catalog;
  }

  @GetMapping("/health")
  Map<String, Object> health() {
    if (
      availability.getReadinessState() != ReadinessState.ACCEPTING_TRAFFIC
    ) throw new ApiException(
      503,
      "The application is starting. Try again shortly."
    );
    catalog.checkHealth();
    return Map.of(
      "status",
      "ok",
      "demo",
      demo,
      "demoLoginEnabled",
      demo && demoLoginEnabled
    );
  }

  @GetMapping("/events")
  Object events() {
    return catalog.events();
  }

  @GetMapping("/events/{id}/seats")
  Object seats(@PathVariable String id) {
    return catalog.seats(id);
  }

  @GetMapping("/bookings")
  Object mine(HttpSession s) {
    return list(Auth.user(s), false);
  }

  Object list(UUID user, boolean admin) {
    return db.queryForList(
      "SELECT b.*,e.title,e.artist,e.venue,e.starts_at,e.currency,e.timezone,e.country,a.name AS customer,(SELECT string_agg(s.row_label||s.number::text, ', ' ORDER BY s.id) FROM booking_seats bs JOIN seats s ON s.id=bs.seat_id WHERE bs.booking_id=b.id) AS seat_labels FROM bookings b JOIN events e ON e.id=b.event_id JOIN accounts a ON a.id=b.user_id " +
        (admin ? "" : " WHERE b.user_id=?") +
        " ORDER BY b.created_at DESC LIMIT 500",
      admin ? new Object[] {} : new Object[] { user }
    );
  }

  @GetMapping("/bookings/{id}")
  Object detail(@PathVariable UUID id, HttpSession s) {
    UUID user = Auth.user(s);
    var b = bookings.booking(id, false);
    if (
      !user.equals(b.get("user_id")) && !"ADMIN".equals(s.getAttribute("role"))
    ) throw new ApiException(404, "Booking not found.");
    return bookings.detail(id);
  }

  record Hold(String eventId, List<String> seatIds) {}

  record Batch(List<UUID> bookingIds) {}

  @PostMapping("/holds")
  Object hold(
    @RequestBody Hold body,
    @RequestHeader(value = "Idempotency-Key", required = false) String key,
    @RequestHeader(value = "X-Queue-Token", required = false) UUID token,
    HttpSession s
  ) {
    return bookings.reserve(
      Auth.user(s),
      body.eventId(),
      body.seatIds(),
      key,
      token
    );
  }

  @PostMapping("/bookings/{id}/confirm")
  Object confirm(@PathVariable UUID id, HttpSession s) {
    return bookings.confirm(Auth.user(s), id, demo);
  }

  @PostMapping("/bookings/{id}/cancel")
  Object cancel(@PathVariable UUID id, HttpSession s) {
    return bookings.cancel(Auth.user(s), List.of(id), false);
  }

  @GetMapping("/admin/bookings")
  Object all(HttpSession s) {
    return list(Auth.admin(s), true);
  }

  @GetMapping("/admin/operations")
  Object operations(HttpSession s) {
    Auth.admin(s);
    return db.queryForList(
      "SELECT o.*,a.name AS actor,(SELECT count(*) FROM operation_items i WHERE i.operation_id=o.id) AS affected,(SELECT count(*) FROM operation_items i WHERE i.operation_id=o.id AND i.recovered) AS restored FROM operations o LEFT JOIN accounts a ON a.id=o.actor_id ORDER BY o.created_at DESC LIMIT 100"
    );
  }

  @GetMapping("/admin/stats")
  Object stats(HttpSession s) {
    Auth.admin(s);
    return db.queryForMap(
      "SELECT (SELECT count(*) FROM seats) AS capacity,(SELECT count(*) FROM seats WHERE booking_id IS NULL) AS available,(SELECT count(*) FROM seats s JOIN bookings b ON b.id=s.booking_id WHERE b.status='HELD') AS held,(SELECT count(*) FROM seats s JOIN bookings b ON b.id=s.booking_id WHERE b.status='CONFIRMED') AS sold,(SELECT count(*) FROM events) AS event_count,(SELECT count(*) FROM operations WHERE kind='CANCELLED' AND recovered_at IS NULL) AS incidents"
    );
  }

  @PostMapping("/admin/cancellations")
  Object cancelBatch(@RequestBody Batch b, HttpSession s) {
    return bookings.cancel(Auth.admin(s), b.bookingIds(), true);
  }

  @GetMapping("/admin/operations/{id}/preview")
  Object preview(@PathVariable UUID id, HttpSession s) {
    Auth.admin(s);
    return recovery.preview(id);
  }

  @PostMapping("/admin/operations/{id}/restore")
  Object restore(@PathVariable UUID id, @RequestBody Batch b, HttpSession s) {
    return recovery.restore(Auth.admin(s), id, b.bookingIds());
  }
}
