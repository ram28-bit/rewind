package com.rewind;

import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WaitingRoom {

  final JdbcTemplate db;
  final int capacity, lease, maxSeconds, waitingLease, maxQueue;

  WaitingRoom(
    JdbcTemplate db,
    @Value("${rewind.surge.admission-slots}") int capacity,
    @Value("${rewind.surge.admission-lease-seconds}") int lease,
    @Value("${rewind.surge.admission-max-seconds}") int maxSeconds,
    @Value("${rewind.surge.waiting-lease-seconds}") int waitingLease,
    @Value("${rewind.surge.max-queue}") int maxQueue
  ) {
    this.db = db;
    this.capacity = capacity;
    this.lease = lease;
    this.maxSeconds = maxSeconds;
    this.waitingLease = waitingLease;
    this.maxQueue = maxQueue;
    if (
      capacity < 1 ||
      lease < 1 ||
      maxSeconds < lease ||
      waitingLease < 5 ||
      maxQueue < capacity
    ) throw new IllegalArgumentException("Invalid waiting-room configuration");
  }

  void lock(String event) {
    if (
      !org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()
    ) throw new IllegalStateException(
      "Waiting-room mutations require an active database transaction"
    );
    if (
      db
        .queryForList(
          "SELECT id FROM events WHERE id=? AND starts_at>clock_timestamp()",
          String.class,
          event
        )
        .isEmpty()
    ) throw new ApiException(404, "This event is not available for booking.");
    db.update(
      "INSERT INTO admission_events(event_id,capacity) VALUES (?,?) ON CONFLICT DO NOTHING",
      event,
      capacity
    );
    db.queryForObject(
      "SELECT capacity FROM admission_events WHERE event_id=? FOR UPDATE",
      Integer.class,
      event
    );
    db.update(
      "DELETE FROM waiting_room WHERE event_id=? AND expires_at<=clock_timestamp()",
      event
    );
  }

  void promote(String event) {
    int slots = db.queryForObject(
      "SELECT capacity-(SELECT count(*) FROM waiting_room WHERE event_id=? AND state='ADMITTED') FROM admission_events WHERE event_id=?",
      Integer.class,
      event,
      event
    );
    if (slots > 0) db.update(
      "UPDATE waiting_room SET state='ADMITTED',admitted_at=clock_timestamp(),expires_at=clock_timestamp()+(? * interval '1 second') WHERE id IN (SELECT id FROM waiting_room WHERE event_id=? AND state='WAITING' AND expires_at>clock_timestamp() ORDER BY ticket LIMIT ?)",
      lease,
      event,
      slots
    );
  }

  Map<String, Object> snapshot(UUID user, String event) {
    var rows = db.queryForList(
      "SELECT * FROM waiting_room WHERE event_id=? AND user_id=?",
      event,
      user
    );
    if (rows.isEmpty()) return Map.of(
      "state",
      "EXPIRED",
      "position",
      0,
      "pollAfterSeconds",
      5
    );
    var row = rows.getFirst();
    boolean admitted = "ADMITTED".equals(row.get("state"));
    long position = admitted
      ? 0
      : db.queryForObject(
          "SELECT count(*) FROM waiting_room WHERE event_id=? AND state='WAITING' AND ticket<=? AND expires_at>clock_timestamp()",
          Long.class,
          event,
          row.get("ticket")
        );
    Map<String, Object> out = new HashMap<>();
    out.put("state", row.get("state"));
    out.put("token", row.get("id"));
    out.put("position", position);
    out.put("expiresAt", row.get("expires_at"));
    out.put(
      "pollAfterSeconds",
      admitted ? 20 : Math.min(20, Math.max(5, position / 20))
    );
    return out;
  }

  @Transactional
  public Map<String, Object> join(UUID user, String event) {
    lock(event);
    var existing = db.queryForList(
      "SELECT id FROM waiting_room WHERE event_id=? AND user_id=?",
      event,
      user
    );
    if (existing.isEmpty()) {
      int count = db.queryForObject(
        "SELECT count(*) FROM waiting_room WHERE event_id=?",
        Integer.class,
        event
      );
      if (count >= maxQueue) throw new ApiException(
        503,
        "The waiting room is full. Please try again shortly.",
        "QUEUE_FULL",
        30
      );
      db.update(
        "INSERT INTO waiting_room(id,event_id,user_id,state,expires_at) VALUES (?,?,?,'WAITING',clock_timestamp()+(? * interval '1 second'))",
        UUID.randomUUID(),
        event,
        user,
        waitingLease
      );
    }
    promote(event);
    return snapshot(user, event);
  }

  @Transactional
  public Map<String, Object> status(UUID user, String event) {
    lock(event);
    db.update(
      "UPDATE waiting_room SET expires_at=CASE WHEN state='WAITING' THEN clock_timestamp()+(? * interval '1 second') ELSE LEAST(clock_timestamp()+(? * interval '1 second'),admitted_at+(? * interval '1 second')) END WHERE event_id=? AND user_id=?",
      waitingLease,
      lease,
      maxSeconds,
      event,
      user
    );
    db.update(
      "DELETE FROM waiting_room WHERE event_id=? AND expires_at<=clock_timestamp()",
      event
    );
    promote(event);
    return snapshot(user, event);
  }

  @Transactional
  public void leave(UUID user, String event) {
    lock(event);
    db.update(
      "DELETE FROM waiting_room WHERE event_id=? AND user_id=?",
      event,
      user
    );
    promote(event);
  }

  public void require(UUID user, String event, UUID token) {
    if (
      token == null ||
      db.queryForObject(
        "SELECT count(*) FROM waiting_room WHERE id=? AND user_id=? AND event_id=? AND state='ADMITTED' AND expires_at>clock_timestamp() AND admitted_at+(? * interval '1 second')>clock_timestamp()",
        Integer.class,
        token,
        user,
        event,
        maxSeconds
      ) != 1
    ) throw new ApiException(
      428,
      "Join the waiting room before reserving seats.",
      "QUEUE_REQUIRED",
      5
    );
  }

  void consumePass(UUID user, String event, UUID token) {
    db.update(
      "DELETE FROM waiting_room WHERE id=? AND user_id=? AND event_id=?",
      token,
      user,
      event
    );
  }
}
