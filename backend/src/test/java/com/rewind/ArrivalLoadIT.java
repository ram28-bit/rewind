package com.rewind;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(
  webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
  properties = {
    "spring.datasource.url=${SURGE_DATABASE_URL:jdbc:postgresql://127.0.0.1:55432/rewind_surge}",
    "rewind.demo=true",
    "rewind.admin-password=surge-test-admin-password",
  }
)
class ArrivalLoadIT {

  @LocalServerPort
  int port;

  @Autowired
  ObjectMapper json;

  @Test
  @Timeout(180)
  void twoThousandNewVisitorsCanOpenSessionsAndBrowseUnderBackpressure() throws Exception {
    int total = 2000;
    Set<String> sessions = ConcurrentHashMap.newKeySet();
    var errors = new ConcurrentLinkedQueue<String>();
    var codes = new ConcurrentHashMap<Integer, LongAdder>();
    var times = Collections.synchronizedList(new ArrayList<Long>());
    var gate = new CountDownLatch(1);
    AtomicInteger complete = new AtomicInteger();
    long start = System.nanoTime();
    try (
      var client = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(10))
        .build();
      var executor = Executors.newVirtualThreadPerTaskExecutor()
    ) {
      List<Future<?>> tasks = new ArrayList<>();
      for (int i = 0; i < total; i++) tasks.add(
        executor.submit(() -> {
          try {
            gate.await();
            String cookie = null;
            for (String path : List.of("/auth/session", "/events", "/health")) {
              HttpResponse<String> reply = null;
              for (int attempt = 0; attempt < 30; attempt++) {
                var request = HttpRequest.newBuilder(
                  URI.create("http://127.0.0.1:" + port + "/api" + path)
                )
                  .timeout(Duration.ofSeconds(30))
                  .GET();
                if (cookie != null) request.header("Cookie", cookie);
                long before = System.nanoTime();
                reply = client.send(
                  request.build(),
                  HttpResponse.BodyHandlers.ofString()
                );
                times.add(System.nanoTime() - before);
                codes
                  .computeIfAbsent(reply.statusCode(), n -> new LongAdder())
                  .increment();
                if (
                  reply.statusCode() != 503 && reply.statusCode() != 429
                ) break;
                int retry = Integer.parseInt(
                  reply.headers().firstValue("Retry-After").orElse("0")
                );
                assertTrue(retry > 0);
                Thread.sleep(
                  retry * 1000L + ThreadLocalRandom.current().nextInt(100, 1000)
                );
              }
              assertNotNull(reply);
              assertEquals(200, reply.statusCode(), reply.body());
              JsonNode body = json.readTree(reply.body());
              if (path.equals("/auth/session")) {
                assertFalse(body.path("csrf").asText().isBlank());
                cookie = reply
                  .headers()
                  .firstValue("Set-Cookie")
                  .orElseThrow()
                  .split(";", 2)[0];
                sessions.add(cookie);
              } else if (path.equals("/events")) assertTrue(body.isArray());
              else assertEquals("ok", body.path("status").asText());
            }
            complete.incrementAndGet();
          } catch (Throwable failure) {
            errors.add(failure.toString());
          }
        })
      );
      gate.countDown();
      for (var task : tasks) task.get(150, TimeUnit.SECONDS);
    }
    List<Long> sorted;
    synchronized (times) {
      sorted = times.stream().sorted().toList();
    }
    Map<Integer, Long> statuses = new TreeMap<>();
    codes.forEach((code, count) -> statuses.put(code, count.sum()));
    Map<String, Object> report = new LinkedHashMap<>();
    report.put(
      "scenario",
      "2000 simultaneous new anonymous arrivals, distinct server sessions, event browsing, health checks, Retry-After respected"
    );
    report.put("users", total);
    report.put("completed", complete.get());
    report.put("uniqueSessions", sessions.size());
    report.put("apiInstances", 1);
    report.put(
      "seconds",
      Math.round((System.nanoTime() - start) / 1_000_000.0) / 1000.0
    );
    report.put(
      "p95HttpMs",
      sorted.get((int) (sorted.size() * .95)) / 1_000_000.0
    );
    report.put("httpStatuses", statuses);
    report.put("failures", new ArrayList<>(errors));
    Files.writeString(
      Path.of("../arrival-test-results.json"),
      json.writerWithDefaultPrettyPrinter().writeValueAsString(report)
    );
    System.out.println("ARRIVAL_RESULT " + json.writeValueAsString(report));
    assertTrue(errors.isEmpty(), errors.stream().limit(10).toList().toString());
    assertEquals(total, complete.get());
    assertEquals(total, sessions.size());
    assertFalse(codes.containsKey(500));
  }
}
