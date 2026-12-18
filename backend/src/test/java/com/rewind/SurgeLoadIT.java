package com.rewind;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;

/** Explicitly run with mvn -Dtest=SurgeLoadIT test. Uses only rewind_surge. */
@SpringBootTest(
  webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
  properties = {
    "spring.datasource.url=${SURGE_DATABASE_URL:jdbc:postgresql://127.0.0.1:55432/rewind_surge}",
    "rewind.demo=true",
    "rewind.admin-password=surge-test-admin-password",
  }
)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SurgeLoadIT {

  @LocalServerPort
  int port;

  @Autowired
  JdbcTemplate db;

  @Autowired
  ObjectMapper json;

  @Autowired
  JdbcIndexedSessionRepository sessions;

  ConfigurableApplicationContext second;
  int secondPort;
  final List<Long> requestNanos = Collections.synchronizedList(
    new ArrayList<>()
  );
  final ConcurrentMap<Integer, LongAdder> codes = new ConcurrentHashMap<>();
  final LongAdder retries = new LongAdder();
  final HttpClient client = HttpClient.newBuilder()
    .version(HttpClient.Version.HTTP_1_1)
    .connectTimeout(Duration.ofSeconds(10))
    .build();

  record Customer(UUID id, String cookie, String csrf, int index) {}

  record Reply(int status, JsonNode body, int retryAfter) {}

  @BeforeAll
  void secondNode() {
    String url = System.getenv().getOrDefault(
      "SURGE_DATABASE_URL",
      "jdbc:postgresql://127.0.0.1:55432/rewind_surge"
    );
    assertTrue(
      url.endsWith("/rewind_surge"),
      "Load test must use isolated rewind_surge database"
    );
    second = new SpringApplicationBuilder(RewindApplication.class).run(
      "--server.port=0",
      "--spring.datasource.url=" + url,
      "--rewind.demo=true",
      "--rewind.admin-password=surge-test-admin-password"
    );
    secondPort = ((ServletWebServerApplicationContext) second)
      .getWebServer()
      .getPort();
  }

  @AfterAll
  void close() {
    if (second != null) second.close();
    client.close();
  }

  Customer customer(int index) {
    UUID id = UUID.randomUUID();
    db.update(
      "INSERT INTO accounts VALUES (?,'Surge test guest',?,'unused-hash','CUSTOMER')",
      id,
      id + "@test.local"
    );
    String csrf = UUID.randomUUID().toString();
    String sessionId = seedSession(sessions, id, csrf);
    return new Customer(id, "REWIND_SESSION=" + sessionId, csrf, index);
  }

  <S extends org.springframework.session.Session> String seedSession(
    org.springframework.session.SessionRepository<S> repository,
    UUID id,
    String csrf
  ) {
    S session = repository.createSession();
    session.setAttribute("user", id.toString());
    session.setAttribute("role", "CUSTOMER");
    session.setAttribute("csrf", csrf);
    session.setMaxInactiveInterval(Duration.ofMinutes(30));
    repository.save(session);
    return session.getId();
  }

  String event(String suffix, int seatCount) {
    String id = "surge-" + suffix + "-" + UUID.randomUUID();
    db.update(
      "INSERT INTO events(id,title,artist,venue,city,starts_at,category,theme) VALUES (?,'Isolated surge test','Test','Test','Test',now()+interval '1 day','Music','aurora')",
      id
    );
    db.update(
      "INSERT INTO admission_events(event_id,capacity) VALUES (?,40)",
      id
    );
    db.update(
      "INSERT INTO seats(id,event_id,row_label,number,section,price_cents) SELECT ?||'-'||n::text,?,'T',n,'Main floor',6500 FROM generate_series(0,?) n",
      id,
      id,
      seatCount - 1
    );
    return id;
  }

  Reply request(
    Customer c,
    String method,
    String path,
    Object payload,
    String key,
    String token,
    int node
  ) throws Exception {
    var builder = HttpRequest.newBuilder(
      URI.create(
        "http://127.0.0.1:" +
          (node % 2 == 0 ? port : secondPort) +
          "/api" +
          path
      )
    )
      .timeout(Duration.ofSeconds(30))
      .header("Cookie", c.cookie())
      .header("Content-Type", "application/json")
      .header("X-CSRF-Token", c.csrf());
    if (key != null) builder.header("Idempotency-Key", key);
    if (token != null) builder.header("X-Queue-Token", token);
    builder.method(
      method,
      payload == null
        ? HttpRequest.BodyPublishers.noBody()
        : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))
    );
    long start = System.nanoTime();
    var response = client.send(
      builder.build(),
      HttpResponse.BodyHandlers.ofString()
    );
    requestNanos.add(System.nanoTime() - start);
    codes
      .computeIfAbsent(response.statusCode(), n -> new LongAdder())
      .increment();
    return new Reply(
      response.statusCode(),
      json.readTree(response.body()),
      Integer.parseInt(response.headers().firstValue("Retry-After").orElse("0"))
    );
  }

  Reply retry(
    Customer c,
    String method,
    String path,
    Object body,
    String key,
    String token,
    int node
  ) throws Exception {
    for (int attempt = 0; attempt < 40; attempt++) {
      var r = request(c, method, path, body, key, token, node + attempt);
      if (r.status() != 429 && r.status() != 503) return r;
      assertTrue(r.retryAfter() > 0, "Backpressure must provide Retry-After");
      retries.increment();
      Thread.sleep(
        r.retryAfter() * 1000L + ThreadLocalRandom.current().nextInt(100, 700)
      );
    }
    throw new AssertionError("Retry budget exhausted: " + path);
  }

  @Test
  @Timeout(600)
  void twoThousandDistinctUsersQueueReserveAndConfirmAcrossTwoNodes() throws Exception {
    int total = Integer.getInteger("surge.users", 2000);
    assertTrue(total >= 1000, "Use at least 1,000 users for a surge run");
    String event = event("buyers", total);
    var customers = new ArrayList<Customer>();
    for (int i = 0; i < total; i++) customers.add(customer(i));
    // Cross-node sessions and admission enforcement are verified before the burst.
    var cross = retry(
      customers.getFirst(),
      "GET",
      "/auth/session",
      null,
      null,
      null,
      1
    );
    assertEquals(
      customers.getFirst().id().toString(),
      cross.body().path("user").path("id").asText()
    );
    var bypass = retry(
      customers.getFirst(),
      "POST",
      "/holds",
      Map.of("eventId", event, "seatIds", List.of(event + "-0")),
      UUID.randomUUID().toString(),
      null,
      0
    );
    assertEquals(428, bypass.status());
    AtomicInteger completed = new AtomicInteger(),
      peakAdmitted = new AtomicInteger(),
      peakWaiting = new AtomicInteger();
    var failures = new ConcurrentLinkedQueue<String>();
    var gate = new CountDownLatch(1);
    var monitor = Executors.newSingleThreadScheduledExecutor();
    monitor.scheduleAtFixedRate(
      () -> {
        try {
          var counts = db.queryForMap(
            "SELECT count(*) FILTER(WHERE state='ADMITTED' AND expires_at>clock_timestamp()) AS admitted,count(*) FILTER(WHERE state='WAITING' AND expires_at>clock_timestamp()) AS waiting FROM waiting_room WHERE event_id=?",
            event
          );
          peakAdmitted.accumulateAndGet(
            ((Number) counts.get("admitted")).intValue(),
            Math::max
          );
          peakWaiting.accumulateAndGet(
            ((Number) counts.get("waiting")).intValue(),
            Math::max
          );
        } catch (Exception ignored) {}
      },
      0,
      50,
      TimeUnit.MILLISECONDS
    );
    long start = System.nanoTime();
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      List<Future<?>> tasks = new ArrayList<>();
      for (Customer customer : customers)
        tasks.add(
          executor.submit(() -> {
            try {
              gate.await();
              var q = retry(
                customer,
                "POST",
                "/queue/" + event + "/join",
                Map.of(),
                null,
                null,
                customer.index()
              );
              assertEquals(200, q.status(), q.body().toString());
              while (q.body().path("state").asText().equals("WAITING")) {
                Thread.sleep(
                  q.body().path("pollAfterSeconds").asLong() * 1000 +
                    ThreadLocalRandom.current().nextInt(100, 1000)
                );
                q = retry(
                  customer,
                  "GET",
                  "/queue/" + event,
                  null,
                  null,
                  null,
                  customer.index() + 1
                );
                assertEquals(200, q.status(), q.body().toString());
              }
              assertEquals(
                "ADMITTED",
                q.body().path("state").asText(),
                q.body().toString()
              );
              String token = q.body().path("token").asText();
              String key = UUID.randomUUID().toString();
              var body = Map.of(
                "eventId",
                event,
                "seatIds",
                List.of(event + "-" + customer.index())
              );
              var held = retry(
                customer,
                "POST",
                "/holds",
                body,
                key,
                token,
                customer.index() + 1
              );
              assertEquals(200, held.status(), held.body().toString());
              String id = held.body().path("id").asText();
              // A lost-response retry is sent to the other node after its queue pass was consumed.
              if (customer.index() % 50 == 0) {
                var duplicate = retry(
                  customer,
                  "POST",
                  "/holds",
                  body,
                  key,
                  null,
                  customer.index()
                );
                assertEquals(200, duplicate.status());
                assertEquals(id, duplicate.body().path("id").asText());
              }
              var paid = retry(
                customer,
                "POST",
                "/bookings/" + id + "/confirm",
                Map.of(),
                null,
                null,
                customer.index()
              );
              assertEquals(200, paid.status(), paid.body().toString());
              assertEquals("CONFIRMED", paid.body().path("status").asText());
              int done = completed.incrementAndGet();
              if (done % 100 == 0) System.out.println(
                "SURGE_PROGRESS " +
                  done +
                  "/" +
                  total +
                  " confirmed; peak waiting=" +
                  peakWaiting.get()
              );
            } catch (Throwable failure) {
              failures.add(customer.index() + ": " + failure);
            }
          })
        );
      gate.countDown();
      for (var task : tasks) task.get(540, TimeUnit.SECONDS);
    } finally {
      monitor.shutdownNow();
    }
    double seconds = (System.nanoTime() - start) / 1_000_000_000.0;
    int confirmed = db.queryForObject(
      "SELECT count(*) FROM bookings WHERE event_id=? AND status='CONFIRMED'",
      Integer.class,
      event
    );
    int owned = db.queryForObject(
      "SELECT count(*) FROM seats WHERE event_id=? AND booking_id IS NOT NULL",
      Integer.class,
      event
    );
    int duplicates = db.queryForObject(
      "SELECT count(*) FROM (SELECT bs.seat_id FROM booking_seats bs JOIN bookings b ON b.id=bs.booking_id WHERE b.event_id=? AND b.status IN ('HELD','CONFIRMED') GROUP BY bs.seat_id HAVING count(*)>1) conflicts",
      Integer.class,
      event
    );
    List<Long> latencies;
    synchronized (requestNanos) {
      latencies = requestNanos.stream().sorted().toList();
    }
    Map<String, Object> report = new LinkedHashMap<>();
    report.put(
      "scenario",
      "Distinct authenticated users, simultaneous start, FIFO queue, unique seats, demo confirmation, two API instances"
    );
    report.put("users", total);
    report.put("apiInstances", 2);
    report.put("admissionCapacity", 40);
    report.put("completed", completed.get());
    report.put("confirmedInDatabase", confirmed);
    report.put("ownedSeats", owned);
    report.put("duplicateActiveAllocations", duplicates);
    report.put("peakAdmitted", peakAdmitted.get());
    report.put("peakWaiting", peakWaiting.get());
    report.put("seconds", Math.round(seconds * 1000) / 1000.0);
    report.put(
      "p95HttpMs",
      latencies.get((int) (latencies.size() * .95)) / 1_000_000.0
    );
    report.put("retries", retries.sum());
    Map<Integer, Long> statuses = new TreeMap<>();
    codes.forEach((code, count) -> statuses.put(code, count.sum()));
    report.put("httpStatuses", statuses);
    report.put("failures", new ArrayList<>(failures));
    report.put(
      "sessions",
      "Pre-authenticated isolated fixtures; login/password hashing is not part of this workload"
    );
    Files.writeString(
      Path.of("../surge-test-results.json"),
      json.writerWithDefaultPrettyPrinter().writeValueAsString(report)
    );
    System.out.println("SURGE_RESULT " + json.writeValueAsString(report));
    assertTrue(
      failures.isEmpty(),
      failures.stream().limit(10).toList().toString()
    );
    assertEquals(total, completed.get());
    assertEquals(total, confirmed);
    assertEquals(total, owned);
    assertEquals(0, duplicates);
    assertTrue(peakAdmitted.get() <= 40);
    assertTrue(peakWaiting.get() > 0);
    assertFalse(codes.containsKey(500));
  }

  @Test
  void rateLimitsReturn429AndRetryAfterAcrossBothNodes() throws Exception {
    Customer user = customer(900000);
    String event = event("limits", 1);
    for (int i = 0; i < 30; i++) assertEquals(
      200,
      request(
        user,
        "POST",
        "/queue/" + event + "/join",
        Map.of(),
        null,
        null,
        i
      ).status()
    );
    var limited = request(
      user,
      "POST",
      "/queue/" + event + "/join",
      Map.of(),
      null,
      null,
      1
    );
    assertEquals(429, limited.status());
    assertTrue(limited.retryAfter() > 0);
    assertEquals(
      200,
      request(
        customer(900001),
        "POST",
        "/queue/" + event + "/join",
        Map.of(),
        null,
        null,
        0
      ).status()
    );
  }

  @Test
  void sessionsAndQueuePositionsSurviveAnApiNodeRestart() throws Exception {
    Customer first = customer(900002),
      waiting = customer(900003);
    String event = event("restart", 2);
    db.update("UPDATE admission_events SET capacity=1 WHERE event_id=?", event);
    assertEquals(
      "ADMITTED",
      request(
        first,
        "POST",
        "/queue/" + event + "/join",
        Map.of(),
        null,
        null,
        0
      )
        .body()
        .path("state")
        .asText()
    );
    var before = request(
      waiting,
      "POST",
      "/queue/" + event + "/join",
      Map.of(),
      null,
      null,
      1
    );
    assertEquals("WAITING", before.body().path("state").asText());
    second.close();
    secondNode();
    var after = request(waiting, "GET", "/queue/" + event, null, null, null, 1);
    assertEquals(200, after.status());
    assertEquals(before.body().path("token"), after.body().path("token"));
    assertEquals("WAITING", after.body().path("state").asText());
    assertEquals(1, after.body().path("position").asInt());
  }
}
