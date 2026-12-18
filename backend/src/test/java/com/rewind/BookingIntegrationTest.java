package com.rewind;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(
  properties = {
    "spring.datasource.url=${TEST_DATABASE_URL:jdbc:postgresql://127.0.0.1:55432/rewind_test}",
    "rewind.demo=false",
    "rewind.admin-password=test-admin-password",
  }
)
class BookingIntegrationTest {

  @Autowired
  BookingService service;

  @Autowired
  RecoveryService recovery;

  @Autowired
  JdbcTemplate db;

  UUID user, other;
  String event;
  List<String> seats;

  @BeforeEach
  void fixture() {
    user = UUID.randomUUID();
    other = UUID.randomUUID();
    event = "test-" + UUID.randomUUID();
    for (UUID id : List.of(user, other))
      db.update(
        "INSERT INTO accounts VALUES (?,?,?,?,'CUSTOMER')",
        id,
        "Test guest",
        id + "@test.local",
        "unused-hash"
      );
    db.update(
      "INSERT INTO events(id,title,artist,venue,city,starts_at,category,theme) VALUES (?, 'Test show','Test artist','Test venue','Test city',now()+interval '1 day','Music','aurora')",
      event
    );
    seats = new ArrayList<>();
    for (int n = 1; n <= 4; n++) {
      String id = event + "-A" + n;
      seats.add(id);
      db.update(
        "INSERT INTO seats(id,event_id,row_label,number,section,price_cents) VALUES (?,?,'A',?,'Main floor',6500)",
        id,
        event,
        n
      );
    }
  }

  UUID hold(UUID who, int seat) {
    return (UUID) service
      .hold(who, event, List.of(seats.get(seat)), UUID.randomUUID().toString())
      .get("id");
  }

  UUID confirmed(int seat) {
    UUID id = hold(user, seat);
    service.confirm(user, id, true);
    return id;
  }

  UUID cancel(UUID... ids) {
    return (UUID) service.cancel(user, List.of(ids), false).get("operationId");
  }

  @Test
  void simultaneousReservationsHaveExactlyOneWinner() throws Exception {
    int count = 1000;
    var start = new CountDownLatch(1);
    var results = new ArrayList<Future<Boolean>>();
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      for (int i = 0; i < count; i++) results.add(
        executor.submit(() -> {
          start.await();
          try {
            hold(user, 0);
            return true;
          } catch (ApiException e) {
            assertEquals(409, e.status.value());
            return false;
          }
        })
      );
      start.countDown();
      int winners = 0;
      for (var result : results)
        if (result.get(30, TimeUnit.SECONDS)) winners++;
      assertEquals(1, winners);
      assertEquals(
        1,
        db.queryForObject(
          "SELECT count(*) FROM booking_seats WHERE seat_id=?",
          Integer.class,
          seats.getFirst()
        )
      );
    }
  }

  @Test
  void concurrentRetriesReturnOneBooking() throws Exception {
    String key = UUID.randomUUID().toString();
    var start = new CountDownLatch(1);
    var ids = new HashSet<UUID>();
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var futures = new ArrayList<Future<UUID>>();
      for (int i = 0; i < 16; i++) futures.add(
        executor.submit(() -> {
          start.await();
          return (UUID) service
            .hold(user, event, List.of(seats.getFirst()), key)
            .get("id");
        })
      );
      start.countDown();
      for (var f : futures) ids.add(f.get(30, TimeUnit.SECONDS));
      assertEquals(1, ids.size());
    }
    ApiException error = assertThrows(ApiException.class, () ->
      service.hold(user, event, List.of(seats.get(1)), key)
    );
    assertEquals(409, error.status.value());
  }

  @Test
  void multipleSeatsAreReservedAtomically() {
    hold(other, 1);
    assertThrows(ApiException.class, () ->
      service.hold(
        user,
        event,
        seats.subList(0, 2),
        UUID.randomUUID().toString()
      )
    );
    assertNull(
      db.queryForObject(
        "SELECT booking_id FROM seats WHERE id=?",
        UUID.class,
        seats.getFirst()
      )
    );
    assertNotNull(hold(user, 0));
  }

  @Test
  void expiredReservationCannotConfirmAndIsReleased() {
    UUID id = hold(user, 0);
    db.update(
      "UPDATE bookings SET expires_at=clock_timestamp()-interval '1 second' WHERE id=?",
      id
    );
    assertThrows(ApiException.class, () -> service.confirm(user, id, true));
    service.expire(id);
    assertEquals("EXPIRED", service.booking(id, false).get("status"));
    assertNull(
      db.queryForObject(
        "SELECT booking_id FROM seats WHERE id=?",
        UUID.class,
        seats.getFirst()
      )
    );
    assertNotNull(hold(other, 0));
  }

  @Test
  void backgroundWorkerAutomaticallyReleasesExpiredSeats() throws Exception {
    UUID id = hold(user, 0);
    db.update(
      "UPDATE bookings SET expires_at=clock_timestamp()-interval '1 second' WHERE id=?",
      id
    );
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (
        !"EXPIRED".equals(service.booking(id, false).get("status")) &&
        System.nanoTime() < deadline
      )
      Thread.sleep(50);
    assertEquals("EXPIRED", service.booking(id, false).get("status"));
    assertNotNull(hold(other, 0));
  }

  @Test
  void confirmationIsIdempotentAndOwnerProtected() {
    UUID id = hold(user, 0);
    assertThrows(ApiException.class, () -> service.confirm(other, id, true));
    service.confirm(user, id, true);
    service.confirm(user, id, true);
    assertEquals(
      1,
      db.queryForObject(
        "SELECT count(*) FROM history WHERE booking_id=? AND kind='CONFIRMED'",
        Integer.class,
        id
      )
    );
    assertThrows(ApiException.class, () ->
      service.cancel(other, List.of(id), false)
    );
  }

  @Test
  void safeRecoveryPreservesUnrelatedBooking() {
    UUID original = confirmed(0);
    UUID op = cancel(original);
    UUID later = hold(other, 1);
    service.confirm(other, later, true);
    assertEquals(1, ((List<?>) recovery.preview(op).get("items")).size());
    recovery.restore(user, op, List.of(original));
    assertEquals("CONFIRMED", service.booking(original, false).get("status"));
    assertEquals(
      later,
      db.queryForObject(
        "SELECT booking_id FROM seats WHERE id=?",
        UUID.class,
        seats.get(1)
      )
    );
    assertThrows(ApiException.class, () ->
      recovery.restore(user, op, List.of(original))
    );
  }

  @Test
  void conflictingRecoveryIsAtomicAndNeverStealsASeat() {
    UUID first = confirmed(0),
      second = confirmed(1);
    UUID op = cancel(first, second);
    UUID later = hold(other, 0);
    service.confirm(other, later, true);
    assertThrows(ApiException.class, () ->
      recovery.restore(user, op, List.of(first, second))
    );
    assertEquals("CANCELLED", service.booking(second, false).get("status"));
    assertEquals(
      later,
      db.queryForObject(
        "SELECT booking_id FROM seats WHERE id=?",
        UUID.class,
        seats.getFirst()
      )
    );
    recovery.restore(user, op, List.of(second));
    assertEquals("CONFIRMED", service.booking(second, false).get("status"));
  }

  @Test
  void changesAfterPreviewInvalidateRecoveryEvenIfSeatIsFreeAgain() {
    UUID original = confirmed(0);
    UUID op = cancel(original);
    recovery.preview(op);
    UUID later = hold(other, 0);
    service.cancel(other, List.of(later), false);
    assertNull(
      db.queryForObject(
        "SELECT booking_id FROM seats WHERE id=?",
        UUID.class,
        seats.getFirst()
      )
    );
    assertThrows(ApiException.class, () ->
      recovery.restore(user, op, List.of(original))
    );
  }

  @Test
  void recoveryAndNewReservationCannotBothWin() throws Exception {
    UUID original = confirmed(0);
    UUID op = cancel(original);
    var gate = new CountDownLatch(1);
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      Future<Boolean> restore = executor.submit(() -> {
        gate.await();
        try {
          recovery.restore(user, op, List.of(original));
          return true;
        } catch (ApiException e) {
          return false;
        }
      });
      Future<Boolean> reserve = executor.submit(() -> {
        gate.await();
        try {
          hold(other, 0);
          return true;
        } catch (ApiException e) {
          return false;
        }
      });
      gate.countDown();
      assertNotEquals(
        restore.get(30, TimeUnit.SECONDS),
        reserve.get(30, TimeUnit.SECONDS)
      );
    }
  }

  @Test
  void unpaidHoldsAreNeverRestoredAsPaidBookings() {
    UUID id = hold(user, 0),
      op = cancel(id);
    assertThrows(ApiException.class, () ->
      recovery.restore(user, op, List.of(id))
    );
  }
}
