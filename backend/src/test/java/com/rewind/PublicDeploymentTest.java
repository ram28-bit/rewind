package com.rewind;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

@SpringBootTest(
  webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
  properties = {
    "spring.datasource.url=jdbc:postgresql://127.0.0.1:55432/rewind_render_test",
    "rewind.demo=true",
    "rewind.demo-login-enabled=false",
    "rewind.admin-password=public-deployment-test-password",
    "server.servlet.session.cookie.secure=true",
  }
)
class PublicDeploymentTest {

  @LocalServerPort
  int port;

  @Autowired
  JdbcTemplate db;

  @Autowired
  ObjectMapper json;

  HttpClient client;
  String cookie, csrf;

  @BeforeEach
  void session() throws Exception {
    client = HttpClient.newHttpClient();
    var response = client.send(
      HttpRequest.newBuilder(
        URI.create("http://127.0.0.1:" + port + "/api/auth/session")
      )
        .GET()
        .build(),
      HttpResponse.BodyHandlers.ofString()
    );
    assertEquals(200, response.statusCode());
    String header = response.headers().firstValue("Set-Cookie").orElseThrow();
    assertTrue(header.contains("Secure"));
    assertTrue(header.contains("HttpOnly"));
    assertTrue(header.contains("SameSite=Strict"));
    cookie = header.split(";", 2)[0];
    csrf = json.readTree(response.body()).path("csrf").asText();
  }

  @AfterEach
  void close() {
    client.close();
  }

  HttpResponse<String> send(
    String path,
    String method,
    Object body,
    String token
  ) throws Exception {
    var request = HttpRequest.newBuilder(
      URI.create("http://127.0.0.1:" + port + "/api" + path)
    )
      .header("Cookie", cookie)
      .header("X-CSRF-Token", csrf)
      .header("Content-Type", "application/json");
    if (token != null) request.header("X-Queue-Token", token);
    if (path.equals("/holds")) request.header(
      "Idempotency-Key",
      UUID.randomUUID().toString()
    );
    request.method(
      method,
      body == null
        ? HttpRequest.BodyPublishers.noBody()
        : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))
    );
    var response = client.send(
      request.build(),
      HttpResponse.BodyHandlers.ofString()
    );
    response
      .headers()
      .firstValue("Set-Cookie")
      .ifPresent(value -> cookie = value.split(";", 2)[0]);
    return response;
  }

  @Test
  void publicDemoDisablesSharedLoginsAndKeepsSecurityHeaders() throws Exception {
    var response = send("/health", "GET", null, null);
    assertEquals(200, response.statusCode());
    var health = json.readTree(response.body());
    assertTrue(health.path("demo").asBoolean());
    assertFalse(health.path("demoLoginEnabled").asBoolean());
    assertEquals(
      "nosniff",
      response.headers().firstValue("X-Content-Type-Options").orElseThrow()
    );
    assertEquals(
      "DENY",
      response.headers().firstValue("X-Frame-Options").orElseThrow()
    );
    assertTrue(
      response
        .headers()
        .firstValue("Content-Security-Policy")
        .orElseThrow()
        .contains("frame-ancestors 'none'")
    );
  }

  @Test
  void staleKnownCustomerCredentialsCannotBeUsedInPublicMode() throws Exception {
    UUID id = UUID.randomUUID();
    db.update(
      "INSERT INTO accounts VALUES (?,'Stale demo guest','alex@rewind.local',?,'CUSTOMER')",
      id,
      new BCryptPasswordEncoder().encode("local-customer-123")
    );
    try {
      assertEquals(
        401,
        send(
          "/auth/login",
          "POST",
          Map.of(
            "email",
            "alex@rewind.local",
            "password",
            "local-customer-123"
          ),
          null
        ).statusCode()
      );
    } finally {
      db.update("DELETE FROM accounts WHERE id=?", id);
    }
  }

  @Test
  void newCustomersCanReserveAndCompleteDemoCheckoutInPublicMode() throws Exception {
    var account = send(
      "/auth/register",
      "POST",
      Map.of(
        "name",
        "Public preview guest",
        "email",
        UUID.randomUUID() + "@test.local",
        "password",
        "preview-test-123"
      ),
      null
    );
    assertEquals(200, account.statusCode());
    assertEquals(
      "CUSTOMER",
      json.readTree(account.body()).path("user").path("role").asText()
    );
    String event = "northern-lights";
    var seats = json.readTree(
      send("/events/" + event + "/seats", "GET", null, null).body()
    );
    String seat = null;
    for (JsonNode candidate : seats)
      if (candidate.path("status").asText().equals("AVAILABLE")) {
        seat = candidate.path("id").asText();
        break;
      }
    assertNotNull(seat);
    var admission = send("/queue/" + event + "/join", "POST", Map.of(), null);
    assertEquals(200, admission.statusCode());
    String token = json.readTree(admission.body()).path("token").asText();
    var held = send(
      "/holds",
      "POST",
      Map.of("eventId", event, "seatIds", List.of(seat)),
      token
    );
    assertEquals(200, held.statusCode());
    String id = json.readTree(held.body()).path("id").asText();
    var confirmed = send(
      "/bookings/" + id + "/confirm",
      "POST",
      Map.of(),
      null
    );
    assertEquals(200, confirmed.statusCode());
    assertEquals(
      "CONFIRMED",
      json.readTree(confirmed.body()).path("status").asText()
    );
  }
}
