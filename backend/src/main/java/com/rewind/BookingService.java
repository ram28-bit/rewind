package com.rewind;

import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BookingService {

  final JdbcTemplate db;
  final int holdSeconds;
  final WaitingRoom room;

  BookingService(
    JdbcTemplate db,
    @Value("${rewind.hold-seconds}") int holdSeconds,
    WaitingRoom room
  ) {
    this.db = db;
    this.holdSeconds = holdSeconds;
    this.room = room;
  }

  static String marks(int n) {
    return String.join(",", Collections.nCopies(n, "?"));
  }

  Map<String, Object> booking(UUID id, boolean lock) {
    var rows = db.queryForList(
      "SELECT * FROM bookings WHERE id=?" + (lock ? " FOR UPDATE" : ""),
      id
    );
    if (rows.isEmpty()) throw new ApiException(404, "Booking not found.");
    return rows.getFirst();
  }

  List<Map<String, Object>> lockedSeats(List<String> ids) {
    return db.queryForList(
      "SELECT * FROM seats WHERE id IN (" +
        marks(ids.size()) +
        ") ORDER BY id FOR UPDATE",
      ids.toArray()
    );
  }

  List<String> seatIds(UUID id) {
    return db.queryForList(
      "SELECT seat_id FROM booking_seats WHERE booking_id=? ORDER BY seat_id",
      String.class,
      id
    );
  }

  void history(UUID id, String kind, String detail) {
    db.update(
      "INSERT INTO history(booking_id,kind,detail) VALUES (?,?,?)",
      id,
      kind,
      detail
    );
  }

  Map<String, Object> detail(UUID id) {
    var b = booking(id, false);
    b.put(
      "seats",
      db.queryForList(
        "SELECT s.id,s.row_label,s.number,s.section,s.price_cents FROM seats s JOIN booking_seats bs ON bs.seat_id=s.id WHERE bs.booking_id=? ORDER BY s.id",
        id
      )
    );
    b.put(
      "history",
      db.queryForList(
        "SELECT kind,created_at,detail FROM history WHERE booking_id=? ORDER BY id DESC",
        id
      )
    );
    b.put(
      "event",
      db.queryForMap("SELECT * FROM events WHERE id=?", b.get("event_id"))
    );
    return b;
  }

  @Transactional
  public Map<String, Object> hold(
    UUID user,
    String event,
    List<String> seatIds,
    String key
  ) {
    return createHold(user, event, seatIds, key, null, false);
  }

  @Transactional
  public Map<String, Object> reserve(
    UUID user,
    String event,
    List<String> seatIds,
    String key,
    UUID token
  ) {
    return createHold(user, event, seatIds, key, token, true);
  }

  private Map<String, Object> createHold(
    UUID user,
    String event,
    List<String> seatIds,
    String key,
    UUID token,
    boolean requireAdmission
  ) {
    if (event == null || event.isBlank()) throw new ApiException(
      400,
      "Choose an event."
    );
    if (
      key == null || key.length() < 8 || key.length() > 100
    ) throw new ApiException(400, "A valid request key is required.");
    if (
      seatIds == null ||
      seatIds.isEmpty() ||
      seatIds.size() > 6 ||
      seatIds.stream().anyMatch(Objects::isNull) ||
      new HashSet<>(seatIds).size() != seatIds.size()
    ) throw new ApiException(
      400,
      "Choose between one and six different seats."
    );
    List<String> ids = seatIds.stream().sorted().toList();
    String fingerprint = event + ":" + String.join(",", ids);
    // Serialize only retries sharing a customer/key; unrelated purchases lock separate seats.
    db.queryForObject(
      "SELECT pg_advisory_xact_lock(hashtextextended(?,0))",
      Object.class,
      user + ":" + key
    );
    var prior = db.queryForList(
      "SELECT * FROM idempotency WHERE user_id=? AND request_key=?",
      user,
      key
    );
    if (!prior.isEmpty()) {
      if (
        !fingerprint.equals(prior.getFirst().get("fingerprint"))
      ) throw new ApiException(
        409,
        "This request key was already used for a different selection."
      );
      return detail((UUID) prior.getFirst().get("booking_id"));
    }
    if (requireAdmission) room.require(user, event, token);
    db.queryForObject(
      "SELECT pg_advisory_xact_lock(hashtextextended(?,0))",
      Object.class,
      "active-holds:" + user
    );
    if (
      db.queryForObject(
        "SELECT count(*) FROM bookings WHERE user_id=? AND status='HELD' AND expires_at>clock_timestamp()",
        Integer.class,
        user
      ) >= 2
    ) throw new ApiException(
      409,
      "Finish or release your existing reservations before holding more seats."
    );
    var eventOpen = db.queryForList(
      "SELECT starts_at>clock_timestamp() FROM events WHERE id=?",
      Boolean.class,
      event
    );
    if (
      eventOpen.isEmpty() || !Boolean.TRUE.equals(eventOpen.getFirst())
    ) throw new ApiException(
      409,
      "This event is no longer available for booking."
    );
    var seats = lockedSeats(ids);
    if (
      seats.size() != ids.size() ||
      seats.stream().anyMatch(s -> !event.equals(s.get("event_id")))
    ) throw new ApiException(
      400,
      "The selected seats do not belong to this event."
    );
    if (
      seats.stream().anyMatch(s -> s.get("booking_id") != null)
    ) throw new ApiException(
      409,
      "Someone else reserved one of these seats. Choose another seat."
    );
    UUID id = UUID.randomUUID();
    int total = seats
      .stream()
      .mapToInt(s -> ((Number) s.get("price_cents")).intValue())
      .sum();
    db.update(
      "INSERT INTO bookings(id,user_id,event_id,status,expires_at,total_cents) VALUES (?,?,?,'HELD',clock_timestamp()+(? * interval '1 second'),?)",
      id,
      user,
      event,
      holdSeconds,
      total
    );
    for (String sid : ids) {
      db.update(
        "UPDATE seats SET booking_id=?,version=version+1 WHERE id=?",
        id,
        sid
      );
      db.update("INSERT INTO booking_seats VALUES (?,?)", id, sid);
    }
    db.update(
      "INSERT INTO idempotency VALUES (?,?,?,?)",
      user,
      key,
      fingerprint,
      id
    );
    history(id, "HELD", "Seats reserved for " + holdSeconds + " seconds.");
    if (requireAdmission) room.consumePass(user, event, token);
    return detail(id);
  }

  @Transactional
  public Map<String, Object> confirm(UUID user, UUID id, boolean demo) {
    var b = booking(id, true);
    if (!user.equals(b.get("user_id"))) throw new ApiException(
      404,
      "Booking not found."
    );
    if ("CONFIRMED".equals(b.get("status"))) return detail(id);
    if (!demo) throw new ApiException(
      503,
      "Live payments are not configured. Contact the organizer."
    );
    if (!"HELD".equals(b.get("status"))) throw new ApiException(
      409,
      "This reservation is no longer active."
    );
    // Use database wall-clock time after acquiring the lock, not the transaction start time.
    boolean valid = Boolean.TRUE.equals(
      db.queryForObject(
        "SELECT expires_at>clock_timestamp() FROM bookings WHERE id=?",
        Boolean.class,
        id
      )
    );
    if (!valid) throw new ApiException(
      409,
      "Your reservation expired. Choose your seats again."
    );
    db.update(
      "UPDATE bookings SET status='CONFIRMED',expires_at=NULL,version=version+1 WHERE id=?",
      id
    );
    history(
      id,
      "CONFIRMED",
      "Demo checkout completed. No payment was collected."
    );
    return detail(id);
  }

  @Transactional
  public Map<String, Object> cancel(
    UUID actor,
    List<UUID> requested,
    boolean operator
  ) {
    if (
      requested == null ||
      requested.isEmpty() ||
      requested.size() > 500 ||
      requested.stream().anyMatch(Objects::isNull)
    ) throw new ApiException(400, "Select between one and 500 bookings.");
    List<UUID> ids = requested.stream().distinct().sorted().toList();
    List<Map<String, Object>> bookings = new ArrayList<>();
    for (UUID id : ids) {
      var b = booking(id, true);
      if (!operator && !actor.equals(b.get("user_id"))) throw new ApiException(
        404,
        "Booking not found."
      );
      if (
        !Set.of("CONFIRMED", "HELD").contains(b.get("status"))
      ) throw new ApiException(409, "Only active bookings can be cancelled.");
      bookings.add(b);
    }
    List<String> all = ids
      .stream()
      .flatMap(id -> seatIds(id).stream())
      .sorted()
      .toList();
    lockedSeats(all);
    UUID op = UUID.randomUUID();
    db.update(
      "INSERT INTO operations(id,kind,actor_id,detail) VALUES (?,'CANCELLED',?,?)",
      op,
      actor,
      ids.size() + " booking" + (ids.size() == 1 ? "" : "s") + " cancelled"
    );
    for (var b : bookings) {
      UUID id = (UUID) b.get("id");
      db.update(
        "UPDATE bookings SET status='CANCELLED',expires_at=NULL,version=version+1 WHERE id=?",
        id
      );
      db.update(
        "INSERT INTO operation_items(operation_id,booking_id,expected_version,previous_status) VALUES (?,?,?,?)",
        op,
        id,
        ((Number) b.get("version")).intValue() + 1,
        b.get("status")
      );
      for (String sid : seatIds(id)) {
        db.update(
          "UPDATE seats SET booking_id=NULL,version=version+1 WHERE id=? AND booking_id=?",
          sid,
          id
        );
        db.update(
          "INSERT INTO operation_seats SELECT ?,id,version FROM seats WHERE id=?",
          op,
          sid
        );
      }
      history(
        id,
        "CANCELLED",
        "Cancelled in operation " + op.toString().substring(0, 8) + "."
      );
    }
    return Map.of("operationId", op, "count", ids.size());
  }

  @Transactional
  public void expire(UUID id) {
    var b = booking(id, true);
    if (!"HELD".equals(b.get("status"))) return;
    if (
      !Boolean.TRUE.equals(
        db.queryForObject(
          "SELECT expires_at<=clock_timestamp() FROM bookings WHERE id=?",
          Boolean.class,
          id
        )
      )
    ) return;
    lockedSeats(seatIds(id));
    db.update(
      "UPDATE seats SET booking_id=NULL,version=version+1 WHERE booking_id=?",
      id
    );
    db.update(
      "UPDATE bookings SET status='EXPIRED',expires_at=NULL,version=version+1 WHERE id=?",
      id
    );
    history(
      id,
      "EXPIRED",
      "The reservation expired and the seats were released."
    );
  }
}
