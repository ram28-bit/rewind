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
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(
  webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
  properties = {
    "spring.datasource.url=${SURGE_DATABASE_URL:jdbc:postgresql://127.0.0.1:55432/rewind_surge}",
    "rewind.demo=true",
    "rewind.admin-password=surge-test-admin-password",
  }
)
class AuthenticationLoadIT {

  @LocalServerPort
  int port;

  @Autowired
  JdbcTemplate db;

  @Autowired
  ObjectMapper json;

  @Test
  @Timeout(240)
  void twoThousandExistingAccountsCanSignInDuringABurst() throws Exception {
    int total = 2000;
    String hash = db.queryForObject(
      "SELECT password FROM accounts WHERE email='alex@rewind.local'",
      String.class
    );
    List<String> emails = new ArrayList<>();
    for (int n = 0; n < total; n++) {
      UUID id = UUID.randomUUID();
      String email = id + "@test.local";
      emails.add(email);
      db.update(
        "INSERT INTO accounts VALUES (?,'Login load test',?,?,'CUSTOMER')",
        id,
        email,
        hash
      );
    }
    var codes = new ConcurrentHashMap<Integer, LongAdder>();
    var errors = new ConcurrentLinkedQueue<String>();
    var times = Collections.synchronizedList(new ArrayList<Long>());
    Set<String> sessions = ConcurrentHashMap.newKeySet();
    AtomicInteger complete = new AtomicInteger();
    var gate = new CountDownLatch(1);
    try (
      var client = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(10))
        .build();
      var executor = Executors.newVirtualThreadPerTaskExecutor()
    ) {
      // Benchmark-range forwarded addresses simulate distinct upstream client IPs, not an IP-limit bypass in the application.
      var probe = client.send(
        HttpRequest.newBuilder(
          URI.create("http://127.0.0.1:" + port + "/api/auth/session")
        )
          .header("X-Forwarded-For", "198.19.255.254")
          .GET()
          .build(),
        HttpResponse.BodyHandlers.ofString()
      );
      assertEquals(200, probe.statusCode());
      assertEquals(
        1,
        db.queryForObject(
          "SELECT count(*) FROM rate_limits WHERE bucket='public:198.19.255.254'",
          Integer.class
        ),
        "Trusted proxy client-IP handling must be active in this fixture"
      );
      long start = System.nanoTime();
      List<Future<?>> tasks = new ArrayList<>();
      for (int n = 0; n < total; n++) {
        final int index = n;
        tasks.add(
          executor.submit(() -> {
            try {
              gate.await();
              String ip = "198.18." + index / 256 + "." + (index % 256),
                cookie = null,
                csrf = null;
              for (String step : List.of("/auth/session", "/auth/login")) {
                HttpResponse<String> reply = null;
                for (int attempt = 0; attempt < 60; attempt++) {
                  var request = HttpRequest.newBuilder(
                    URI.create("http://127.0.0.1:" + port + "/api" + step)
                  )
                    .timeout(Duration.ofSeconds(30))
                    .header("X-Forwarded-For", ip);
                  if (cookie != null) request.header("Cookie", cookie);
                  if (step.equals("/auth/login")) request
                    .header("Content-Type", "application/json")
                    .header("X-CSRF-Token", csrf)
                    .POST(
                      HttpRequest.BodyPublishers.ofString(
                        json.writeValueAsString(
                          Map.of(
                            "email",
                            emails.get(index),
                            "password",
                            "local-customer-123"
                          )
                        )
                      )
                    );
                  else request.GET();
                  long before = System.nanoTime();
                  reply = client.send(
                    request.build(),
                    HttpResponse.BodyHandlers.ofString()
                  );
                  times.add(System.nanoTime() - before);
                  codes
                    .computeIfAbsent(reply.statusCode(), key -> new LongAdder())
                    .increment();
                  if (
                    reply.statusCode() != 503 && reply.statusCode() != 429
                  ) break;
                  int retry = Integer.parseInt(
                    reply.headers().firstValue("Retry-After").orElse("0")
                  );
                  assertTrue(retry > 0);
                  Thread.sleep(
                    retry * 1000L +
                      ThreadLocalRandom.current().nextInt(100, 1000)
                  );
                }
                assertNotNull(reply);
                assertEquals(200, reply.statusCode(), reply.body());
                var body = json.readTree(reply.body());
                cookie = reply
                  .headers()
                  .firstValue("Set-Cookie")
                  .orElseThrow()
                  .split(";", 2)[0];
                csrf = body.path("csrf").asText();
                if (step.equals("/auth/login")) {
                  assertEquals(
                    emails.get(index),
                    body.path("user").path("email").asText()
                  );
                  sessions.add(cookie);
                }
              }
              int done = complete.incrementAndGet();
              if (done % 250 == 0) System.out.println(
                "AUTH_PROGRESS " + done + "/" + total + " signed in"
              );
            } catch (Throwable failure) {
              errors.add(index + ": " + failure);
            }
          })
        );
      }
      gate.countDown();
      for (var task : tasks) task.get(210, TimeUnit.SECONDS);
      List<Long> sorted;
      synchronized (times) {
        sorted = times.stream().sorted().toList();
      }
      Map<Integer, Long> statuses = new TreeMap<>();
      codes.forEach((code, count) -> statuses.put(code, count.sum()));
      Map<String, Object> report = new LinkedHashMap<>();
      report.put(
        "scenario",
        "2000 existing accounts sign in simultaneously with real BCrypt verification, distinct simulated trusted-proxy client IPs, and Retry-After backoff"
      );
      report.put("users", total);
      report.put("completed", complete.get());
      report.put("uniqueAuthenticatedSessions", sessions.size());
      report.put("apiInstances", 1);
      report.put("authConcurrencyLimit", 8);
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
      report.put(
        "fixtures",
        "Existing account records share a test BCrypt hash; actual password comparisons run through HTTP. Initial registration/hash generation is excluded. Client IPs use benchmark-range X-Forwarded-For on trusted loopback."
      );
      Files.writeString(
        Path.of("../authentication-test-results.json"),
        json.writerWithDefaultPrettyPrinter().writeValueAsString(report)
      );
      System.out.println("AUTH_RESULT " + json.writeValueAsString(report));
      assertTrue(
        errors.isEmpty(),
        errors.stream().limit(10).toList().toString()
      );
      assertEquals(total, complete.get());
      assertEquals(total, sessions.size());
      assertFalse(codes.containsKey(500));
    }
  }
}
