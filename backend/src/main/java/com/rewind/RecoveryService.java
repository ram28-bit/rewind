package com.rewind;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RecoveryService {

  final JdbcTemplate db;
  final BookingService service;

  RecoveryService(JdbcTemplate db, BookingService service) {
    this.db = db;
    this.service = service;
  }

  Map<String, Object> operation(UUID id, boolean lock) {
    var rows = db.queryForList(
      "SELECT * FROM operations WHERE id=?" + (lock ? " FOR UPDATE" : ""),
      id
    );
    if (rows.isEmpty()) throw new ApiException(404, "Operation not found.");
    if (
      !"CANCELLED".equals(rows.getFirst().get("kind"))
    ) throw new ApiException(
      400,
      "Only cancellation operations can be recovered."
    );
    return rows.getFirst();
  }

  Map<String, Object> inspect(UUID op, Map<String, Object> item) {
    UUID id = (UUID) item.get("booking_id");
    var b = service.booking(id, false);
    var out = new HashMap<String, Object>();
    out.put("bookingId", id);
    out.put(
      "customer",
      db.queryForObject(
        "SELECT name FROM accounts WHERE id=?",
        String.class,
        b.get("user_id")
      )
    );
    out.put(
      "event",
      db.queryForObject(
        "SELECT title FROM events WHERE id=?",
        String.class,
        b.get("event_id")
      )
    );
    var seats = db.queryForList(
      "SELECT s.id,s.row_label,s.number,s.booking_id,s.version,os.expected_version FROM seats s JOIN booking_seats bs ON bs.seat_id=s.id JOIN operation_seats os ON os.seat_id=s.id AND os.operation_id=? WHERE bs.booking_id=? ORDER BY s.id",
      op,
      id
    );
    out.put(
      "seats",
      seats
        .stream()
        .map(s -> s.get("row_label").toString() + s.get("number"))
        .toList()
    );
    String reason = null;
    if (Boolean.TRUE.equals(item.get("recovered"))) reason = "Already restored";
    else if (!"CONFIRMED".equals(item.get("previous_status"))) reason =
      "An unpaid hold cannot be restored";
    else if (
      !"CANCELLED".equals(b.get("status")) ||
      !b.get("version").equals(item.get("expected_version"))
    ) reason = "Booking changed after cancellation";
    else if (seats.stream().anyMatch(s -> s.get("booking_id") != null)) reason =
      "A seat is now reserved by another booking";
    else if (
      seats
        .stream()
        .anyMatch(s -> !s.get("version").equals(s.get("expected_version")))
    ) reason = "A seat changed after cancellation";
    out.put("eligible", reason == null);
    out.put("reason", reason == null ? "Original seats are available" : reason);
    out.put("recovered", item.get("recovered"));
    return out;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> preview(UUID op) {
    var operation = operation(op, false);
    var items = db.queryForList(
      "SELECT * FROM operation_items WHERE operation_id=? ORDER BY booking_id",
      op
    );
    return Map.of(
      "operation",
      operation,
      "items",
      items
        .stream()
        .map(i -> inspect(op, i))
        .toList()
    );
  }

  @Transactional
  public Map<String, Object> restore(
    UUID actor,
    UUID op,
    List<UUID> requested
  ) {
    operation(op, true);
    if (
      requested == null ||
      requested.isEmpty() ||
      requested.size() > 500 ||
      requested.stream().anyMatch(Objects::isNull)
    ) throw new ApiException(400, "Select the bookings to restore.");
    var ids = requested.stream().distinct().sorted().toList();
    var items = new ArrayList<Map<String, Object>>();
    for (UUID id : ids) {
      var rows = db.queryForList(
        "SELECT * FROM operation_items WHERE operation_id=? AND booking_id=?",
        op,
        id
      );
      if (rows.isEmpty()) throw new ApiException(
        400,
        "The booking does not belong to this operation."
      );
      service.booking(id, true);
      items.add(rows.getFirst());
    }
    service.lockedSeats(
      ids
        .stream()
        .flatMap(id -> service.seatIds(id).stream())
        .sorted()
        .toList()
    );
    // Preview is advisory. Recheck every version while holding all affected row locks.
    for (var item : items) {
      var result = inspect(op, item);
      if (!Boolean.TRUE.equals(result.get("eligible"))) throw new ApiException(
        409,
        result.get("reason") + ". Refresh the preview."
      );
    }
    UUID recovery = UUID.randomUUID();
    db.update(
      "INSERT INTO operations(id,kind,actor_id,detail) VALUES (?,'RESTORED',?,?)",
      recovery,
      actor,
      ids.size() +
        " booking" +
        (ids.size() == 1 ? "" : "s") +
        " restored from " +
        op.toString().substring(0, 8)
    );
    for (UUID id : ids) {
      db.update(
        "UPDATE bookings SET status='CONFIRMED',version=version+1 WHERE id=?",
        id
      );
      for (String sid : service.seatIds(id))
        db.update(
          "UPDATE seats SET booking_id=?,version=version+1 WHERE id=?",
          id,
          sid
        );
      db.update(
        "UPDATE operation_items SET recovered=true WHERE operation_id=? AND booking_id=?",
        op,
        id
      );
      service.history(
        id,
        "RESTORED",
        "Restored by operator. Later bookings were preserved."
      );
    }
    db.update(
      "UPDATE operations SET recovered_at=now() WHERE id=? AND NOT EXISTS(SELECT 1 FROM operation_items WHERE operation_id=? AND recovered=false)",
      op,
      op
    );
    return Map.of("restored", ids.size(), "operationId", recovery);
  }
}
