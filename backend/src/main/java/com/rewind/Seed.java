package com.rewind;

import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class Seed implements ApplicationRunner {

  final JdbcTemplate db;
  final BookingService service;
  final boolean demo;
  final boolean demoLoginEnabled;
  final String password;

  Seed(
    JdbcTemplate db,
    BookingService service,
    @Value("${rewind.demo}") boolean demo,
    @Value("${rewind.admin-password}") String password,
    @Value("${rewind.demo-login-enabled}") boolean demoLoginEnabled
  ) {
    this.db = db;
    this.service = service;
    this.demo = demo;
    this.demoLoginEnabled = demoLoginEnabled;
    this.password = password;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    db.queryForObject("SELECT pg_advisory_xact_lock(726394)", Object.class);
    if (
      (!demo || !demoLoginEnabled) && "local-admin-change-me".equals(password)
    ) throw new IllegalStateException(
      "Set ADMIN_PASSWORD before disabling local demo logins."
    );
    var encoder = new BCryptPasswordEncoder();
    UUID bootstrapAdmin = UUID.randomUUID();
    db.update(
      "INSERT INTO accounts VALUES (?,?,?,?,'ADMIN') ON CONFLICT(email) DO UPDATE SET password=EXCLUDED.password,role='ADMIN'",
      bootstrapAdmin,
      "Rewind operator",
      "operator@rewind.local",
      encoder.encode(password)
    );
    UUID admin = db.queryForObject(
      "SELECT id FROM accounts WHERE email='operator@rewind.local'",
      UUID.class
    );
    if (db.queryForObject("SELECT count(*) FROM events", Integer.class) > 0) {
      seedIndia();
      return;
    }
    String[][] events = {
      {
        "northern-lights",
        "Northern Lights",
        "An evening with The Aurora Collective",
        "The Glasshouse",
        "Stockholm",
        "2027-03-20T19:30:00Z",
        "Live music",
        "aurora",
      },
      {
        "blue-hour",
        "The Blue Hour",
        "Maya Ellis Quartet",
        "Studio 04",
        "Stockholm",
        "2027-04-04T18:00:00Z",
        "Jazz",
        "blue",
      },
      {
        "after-hours",
        "After Hours",
        "A night with the next wave",
        "The Foundry",
        "Gothenburg",
        "2027-04-17T20:00:00Z",
        "Electronic",
        "orange",
      },
    };
    for (String[] e : events) {
      db.update(
        "INSERT INTO events(id,title,artist,venue,city,starts_at,category,theme) VALUES (?,?,?,?,?,?::timestamptz,?,?)",
        (Object[]) e
      );
      for (char row = 'A'; row <= 'H'; row++) for (int n = 1; n <= 16; n++) {
        String section =
          row <= 'B' ? "Front row" : row <= 'E' ? "Main floor" : "Upper circle";
        int price = row <= 'B' ? 9500 : row <= 'E' ? 6500 : 4500;
        db.update(
          "INSERT INTO seats(id,event_id,row_label,number,section,price_cents) VALUES (?,?,?,?,?,?)",
          e[0] + "-" + row + String.format("%02d", n),
          e[0],
          "" + row,
          n,
          section,
          price
        );
      }
    }
    seedIndia();
    if (!demo || !demoLoginEnabled) return;
    UUID customer = UUID.randomUUID();
    db.update(
      "INSERT INTO accounts VALUES (?,?,?,?,'CUSTOMER')",
      customer,
      "Alex Morgan",
      "alex@rewind.local",
      encoder.encode("local-customer-123")
    );
    List<UUID> incident = new ArrayList<>();
    int[] starts = { 1, 5, 9, 13 };
    for (String event : List.of(
      "northern-lights",
      "blue-hour",
      "after-hours"
    )) {
      for (char row = 'A'; row <= 'D'; row++) for (int n : starts) {
        var held = service.hold(
          customer,
          event,
          List.of(
            event + "-" + row + String.format("%02d", n),
            event + "-" + row + String.format("%02d", n + 1)
          ),
          UUID.randomUUID().toString()
        );
        UUID id = (UUID) held.get("id");
        service.confirm(customer, id, true);
        if (
          event.equals("northern-lights") && row == 'A' && n != 13
        ) incident.add(id);
      }
    }
    service.cancel(admin, incident, true);
    var resale = service.hold(
      customer,
      "northern-lights",
      List.of("northern-lights-A01", "northern-lights-A02"),
      UUID.randomUUID().toString()
    );
    service.confirm(customer, (UUID) resale.get("id"), true);
  }

  private void seedIndia() {
    String[][] india = {
      {
        "mumbai-nights",
        "Mumbai Nights",
        "An evening with The Monsoon Collective",
        "Rewind Hall",
        "Mumbai",
        "2027-03-27T13:30:00Z",
        "Live music",
        "orange",
      },
      {
        "bengaluru-sessions",
        "Bengaluru Sessions",
        "The Midnight Circuit",
        "Pulse House",
        "Bengaluru",
        "2027-04-10T13:00:00Z",
        "Electronic",
        "aurora",
      },
      {
        "delhi-jazz-evening",
        "Delhi Jazz Evening",
        "The Indigo Quartet",
        "Arclight Studio",
        "New Delhi",
        "2027-04-24T12:30:00Z",
        "Jazz",
        "blue",
      },
    };
    for (String[] e : india) {
      int added = db.update(
        "INSERT INTO events(id,title,artist,venue,city,starts_at,category,theme,country,currency,timezone) VALUES (?,?,?,?,?,?::timestamptz,?,?,'India','INR','Asia/Kolkata') ON CONFLICT(id) DO NOTHING",
        (Object[]) e
      );
      if (added == 0) continue;
      for (char row = 'A'; row <= 'H'; row++) for (int n = 1; n <= 16; n++) {
        String section =
          row <= 'B' ? "Front row" : row <= 'E' ? "Main floor" : "Upper circle";
        int price = row <= 'B' ? 350000 : row <= 'E' ? 200000 : 120000;
        db.update(
          "INSERT INTO seats(id,event_id,row_label,number,section,price_cents) VALUES (?,?,?,?,?,?)",
          e[0] + "-" + row + String.format("%02d", n),
          e[0],
          "" + row,
          n,
          section,
          price
        );
      }
    }
  }
}
