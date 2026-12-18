package com.rewind;

import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class Auth {

  final JdbcTemplate db;
  final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
  final DistributedLimiter limiter;

  @Value("${rewind.demo-login-enabled}")
  boolean demoLoginEnabled;

  @Value("${rewind.surge.auth-ip-per-minute}")
  int authIpLimit;

  @Value("${rewind.surge.auth-account-per-minute}")
  int authAccountLimit;

  Auth(JdbcTemplate db, DistributedLimiter limiter) {
    this.db = db;
    this.limiter = limiter;
  }

  public static UUID user(HttpSession session) {
    Object id = session.getAttribute("user");
    if (id == null) throw new ApiException(401, "Sign in to continue.");
    return UUID.fromString(id.toString());
  }

  public static UUID admin(HttpSession session) {
    UUID id = user(session);
    if (!"ADMIN".equals(session.getAttribute("role"))) throw new ApiException(
      403,
      "This action is available to operators only."
    );
    return id;
  }

  Map<String, Object> identity(HttpSession s) {
    if (s.getAttribute("csrf") == null) s.setAttribute(
      "csrf",
      UUID.randomUUID().toString()
    );
    Map<String, Object> out = new HashMap<>();
    out.put("csrf", s.getAttribute("csrf"));
    out.put(
      "user",
      s.getAttribute("user") == null
        ? null
        : db.queryForMap(
            "SELECT id,name,email,role FROM accounts WHERE id=?",
            user(s)
          )
    );
    return out;
  }

  @GetMapping("/session")
  Map<String, Object> session(HttpSession s) {
    return identity(s);
  }

  record Credentials(
    @NotBlank @Email @Size(max = 254) String email,
    @NotBlank @Size(min = 8, max = 72) String password
  ) {}

  record Registration(
    @NotBlank @Size(max = 80) String name,
    @NotBlank @Email @Size(max = 254) String email,
    @NotBlank @Size(min = 8, max = 72) String password
  ) {}

  void throttle(String ip, String email) {
    limiter.consume("auth-ip:" + ip, authIpLimit, 60);
    limiter.consume(
      "auth-account:" + email.trim().toLowerCase(Locale.ROOT),
      authAccountLimit,
      60
    );
  }

  @PostMapping("/login")
  Map<String, Object> login(
    @Valid @RequestBody Credentials c,
    HttpServletRequest request
  ) {
    throttle(request.getRemoteAddr(), c.email());
    if (
      !demoLoginEnabled &&
      c.email().trim().equalsIgnoreCase("alex@rewind.local")
    ) throw new ApiException(401, "Email or password is incorrect.");
    List<Map<String, Object>> rows = db.queryForList(
      "SELECT * FROM accounts WHERE email=?",
      c.email().trim().toLowerCase(Locale.ROOT)
    );
    if (
      rows.isEmpty() ||
      !encoder.matches(c.password(), rows.getFirst().get("password").toString())
    ) throw new ApiException(401, "Email or password is incorrect.");
    request.changeSessionId();
    HttpSession s = request.getSession();
    s.setAttribute("user", rows.getFirst().get("id").toString());
    s.setAttribute("role", rows.getFirst().get("role"));
    return identity(s);
  }

  @PostMapping("/register")
  Map<String, Object> register(
    @Valid @RequestBody Registration c,
    HttpServletRequest request
  ) {
    throttle(request.getRemoteAddr(), c.email());
    UUID id = UUID.randomUUID();
    try {
      db.update(
        "INSERT INTO accounts VALUES (?,?,?,?, 'CUSTOMER')",
        id,
        c.name().trim(),
        c.email().trim().toLowerCase(Locale.ROOT),
        encoder.encode(c.password())
      );
    } catch (org.springframework.dao.DuplicateKeyException e) {
      throw new ApiException(409, "An account with that email already exists.");
    }
    request.changeSessionId();
    HttpSession s = request.getSession();
    s.setAttribute("user", id.toString());
    s.setAttribute("role", "CUSTOMER");
    return identity(s);
  }

  @PostMapping("/logout")
  Map<String, Object> logout(HttpSession s) {
    s.invalidate();
    return Map.of("ok", true);
  }
}

@Component
class ApiGuard implements WebMvcConfigurer, HandlerInterceptor {

  final DistributedLimiter limiter;

  @Value("${rewind.surge.booking-per-minute}")
  int bookingLimit;

  @Value("${rewind.surge.queue-per-minute}")
  int queueLimit;

  @Value("${rewind.surge.read-per-minute}")
  int readLimit;

  @Value("${rewind.surge.public-per-minute}")
  int publicLimit;

  ApiGuard(DistributedLimiter limiter) {
    this.limiter = limiter;
  }

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(this).addPathPatterns("/api/**");
  }

  @Override
  public boolean preHandle(
    HttpServletRequest request,
    HttpServletResponse response,
    Object handler
  ) {
    response.setHeader("X-Content-Type-Options", "nosniff");
    response.setHeader("Cache-Control", "no-store");
    if (!Set.of("GET", "HEAD", "OPTIONS").contains(request.getMethod())) {
      HttpSession s = request.getSession(false);
      String token = request.getHeader("X-CSRF-Token");
      if (
        s == null || token == null || !token.equals(s.getAttribute("csrf"))
      ) throw new ApiException(
        403,
        "Your session has expired. Refresh and try again."
      );
    }
    String path = request.getRequestURI();
    if (!path.equals("/api/health")) {
      HttpSession session = request.getSession(false);
      Object user = session == null ? null : session.getAttribute("user");
      String scope = path.startsWith("/api/queue/")
        ? "queue"
        : Set.of("GET", "HEAD", "OPTIONS").contains(request.getMethod())
          ? "read"
          : "write";
      if (user != null) limiter.consume(
        scope + ":" + user,
        scope.equals("queue")
          ? queueLimit
          : scope.equals("read")
            ? readLimit
            : bookingLimit,
        60
      );
      else if (
        !path.equals("/api/auth/login") && !path.equals("/api/auth/register")
      ) limiter.consume("public:" + request.getRemoteAddr(), publicLimit, 60);
    }
    return true;
  }
}
