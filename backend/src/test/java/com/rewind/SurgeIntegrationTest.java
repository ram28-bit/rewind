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
    "rewind.surge.admission-slots=2",
  }
)
class SurgeIntegrationTest {

  @Autowired
  org.springframework.transaction.PlatformTransactionManager transactionManager;

  @Autowired
  JdbcTemplate db;

  @Autowired
  WaitingRoom room;

  @Autowired
  BookingService bookings;

  @Autowired
  DistributedLimiter limiter;

  String event;
  List<UUID> users;

  @BeforeEach
  void fixture() {
    event = "queue-test-" + UUID.randomUUID();
    db.update(
      "INSERT INTO events(id,title,artist,venue,city,starts_at,category,theme) VALUES (?,'Queue test','Test','Test','Test',now()+interval '1 day','Music','aurora')",
      event
    );
    users = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      UUID id = UUID.randomUUID();
      users.add(id);
      db.update(
        "INSERT INTO accounts VALUES (?,'Queue guest',?,'unused-hash','CUSTOMER')",
        id,
        id + "@test.local"
      );
      db.update(
        "INSERT INTO seats(id,event_id,row_label,number,section,price_cents) VALUES (?,?,'A',?,'Main floor',6500)",
        event + "-A" + i,
        event,
        i + 1
      );
    }
  }

  @Test
  void queueIsFifoAndDuplicateJoinsKeepOnePlace() {
    var first = room.join(users.get(0), event);
    room.join(users.get(1), event);
    var third = room.join(users.get(2), event);
    var fourth = room.join(users.get(3), event);
    assertEquals("ADMITTED", first.get("state"));
    assertEquals("WAITING", third.get("state"));
    assertEquals(1L, third.get("position"));
    assertEquals(2L, fourth.get("position"));
    assertEquals(
      third.get("token"),
      room.join(users.get(2), event).get("token")
    );
    room.leave(users.get(0), event);
    var late = room.join(users.get(4), event);
    assertEquals("ADMITTED", room.status(users.get(2), event).get("state"));
    assertEquals(2L, late.get("position"));
    assertEquals(
      2,
      db.queryForObject(
        "SELECT count(*) FROM waiting_room WHERE event_id=? AND state='ADMITTED'",
        Integer.class,
        event
      )
    );
  }

  @Test
  void queuedUsersAndStolenOrCrossEventPassesCannotReserve() {
    var admitted = room.join(users.get(0), event);
    room.join(users.get(1), event);
    var waiting = room.join(users.get(2), event);
    assertEquals(
      428,
      assertThrows(ApiException.class, () ->
        bookings.reserve(
          users.get(2),
          event,
          List.of(event + "-A2"),
          UUID.randomUUID().toString(),
          (UUID) waiting.get("token")
        )
      ).status.value()
    );
    assertThrows(ApiException.class, () ->
      room.require(users.get(2), event, (UUID) admitted.get("token"))
    );
    assertThrows(ApiException.class, () ->
      room.require(users.get(0), "another-event", (UUID) admitted.get("token"))
    );
    assertThrows(ApiException.class, () ->
      bookings.reserve(
        users.get(0),
        event,
        List.of(event + "-A0"),
        UUID.randomUUID().toString(),
        null
      )
    );
    assertEquals(
      0,
      db.queryForObject(
        "SELECT count(*) FROM bookings WHERE event_id=?",
        Integer.class,
        event
      )
    );
  }

  @Test
  void expiredPassCannotBeRevivedAndNextCustomerIsPromoted() {
    var a = room.join(users.get(0), event);
    room.join(users.get(1), event);
    room.join(users.get(2), event);
    db.update(
      "UPDATE waiting_room SET expires_at=clock_timestamp()-interval '1 second' WHERE id=?",
      a.get("token")
    );
    assertEquals("EXPIRED", room.status(users.get(0), event).get("state"));
    assertEquals("ADMITTED", room.status(users.get(2), event).get("state"));
    assertThrows(ApiException.class, () ->
      room.require(users.get(0), event, (UUID) a.get("token"))
    );
    assertEquals("WAITING", room.join(users.get(0), event).get("state"));
  }

  @Test
  void abandonedWaitingPlacesAreRemovedBeforeAdmission() {
    room.join(users.get(0), event);
    room.join(users.get(1), event);
    var abandoned = room.join(users.get(2), event);
    room.join(users.get(3), event);
    db.update(
      "UPDATE waiting_room SET expires_at=clock_timestamp()-interval '1 second' WHERE id=?",
      abandoned.get("token")
    );
    room.leave(users.get(0), event);
    assertEquals("ADMITTED", room.status(users.get(3), event).get("state"));
    assertEquals("EXPIRED", room.status(users.get(2), event).get("state"));
  }

  @Test
  void maximumShoppingWindowCannotBeExtendedByPolling() {
    var a = room.join(users.get(0), event);
    db.update(
      "UPDATE waiting_room SET admitted_at=clock_timestamp()-interval '1 hour' WHERE id=?",
      a.get("token")
    );
    assertEquals("EXPIRED", room.status(users.get(0), event).get("state"));
  }

  @Test
  void successfulHoldReleasesAdmissionAndLostResponseRetryIsIdempotent() {
    var a = room.join(users.get(0), event);
    room.join(users.get(1), event);
    room.join(users.get(2), event);
    String key = UUID.randomUUID().toString();
    var held = bookings.reserve(
      users.get(0),
      event,
      List.of(event + "-A0"),
      key,
      (UUID) a.get("token")
    );
    assertEquals(
      held.get("id"),
      bookings
        .reserve(users.get(0), event, List.of(event + "-A0"), key, null)
        .get("id")
    );
    assertEquals("EXPIRED", room.status(users.get(0), event).get("state"));
    assertEquals("ADMITTED", room.status(users.get(2), event).get("state"));
  }

  @Test
  void queueHasABoundedSize() {
    var small = new WaitingRoom(db, 1, 90, 600, 120, 2);
    new org.springframework.transaction.support.TransactionTemplate(
      transactionManager
    ).execute(status -> small.join(users.get(0), event));
    new org.springframework.transaction.support.TransactionTemplate(
      transactionManager
    ).execute(status -> small.join(users.get(1), event));
    var error = assertThrows(ApiException.class, () ->
      new org.springframework.transaction.support.TransactionTemplate(
        transactionManager
      ).execute(status -> small.join(users.get(2), event))
    );
    assertEquals(503, error.status.value());
    assertEquals("QUEUE_FULL", error.code);
    assertTrue(error.retryAfter > 0);
  }

  @Test
  void concurrentRateLimitsAreSharedBetweenInstancesAndUsersAreIsolated() throws Exception {
    String key = "test-limiter:" + UUID.randomUUID();
    var other = new DistributedLimiter(db);
    var gate = new CountDownLatch(1);
    var outcomes = new ArrayList<Future<Boolean>>();
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      for (int i = 0; i < 64; i++) {
        final var selected = i % 2 == 0 ? limiter : other;
        outcomes.add(
          executor.submit(() -> {
            gate.await();
            try {
              selected.consume(key, 10, 60);
              return true;
            } catch (ApiException e) {
              assertEquals(429, e.status.value());
              assertTrue(e.retryAfter > 0);
              return false;
            }
          })
        );
      }
      gate.countDown();
      int accepted = 0;
      for (var f : outcomes) if (f.get(20, TimeUnit.SECONDS)) accepted++;
      assertEquals(10, accepted);
    }
    other.consume(key + ":other-user", 10, 60);
    db.update(
      "UPDATE rate_limits SET reset_at=clock_timestamp()-interval '1 second' WHERE bucket=?",
      key
    );
    limiter.consume(key, 10, 60);
    assertEquals(
      1,
      db.queryForObject(
        "SELECT hits FROM rate_limits WHERE bucket=?",
        Integer.class,
        key
      )
    );
  }

  @Test
  void twoIndependentQueueServicesRespectTheSameCapacity() throws Exception {
    var other = new WaitingRoom(db, 2, 90, 600, 120, 10000);
    var gate = new CountDownLatch(1);
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var tasks = new ArrayList<Future<?>>();
      for (int i = 0; i < users.size(); i++) {
        final int index = i;
        tasks.add(
          executor.submit(() -> {
            gate.await();
            return new org.springframework.transaction.support.TransactionTemplate(
              transactionManager
            ).execute(status ->
              (index % 2 == 0 ? room : other).join(users.get(index), event)
            );
          })
        );
      }
      gate.countDown();
      for (var task : tasks) task.get(20, TimeUnit.SECONDS);
    }
    assertEquals(
      2,
      db.queryForObject(
        "SELECT count(*) FROM waiting_room WHERE event_id=? AND state='ADMITTED'",
        Integer.class,
        event
      )
    );
    assertEquals(
      6,
      db.queryForObject(
        "SELECT count(*) FROM waiting_room WHERE event_id=? AND state='WAITING'",
        Integer.class,
        event
      )
    );
  }

  @Test
  void queueMutationsFailClosedWithoutATransaction() {
    var unproxied = new WaitingRoom(db, 2, 90, 600, 120, 10000);
    assertThrows(IllegalStateException.class, () ->
      unproxied.join(users.getFirst(), event)
    );
    assertEquals(
      0,
      db.queryForObject(
        "SELECT count(*) FROM waiting_room WHERE event_id=?",
        Integer.class,
        event
      )
    );
  }
}
