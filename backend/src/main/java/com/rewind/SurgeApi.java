package com.rewind;

import jakarta.servlet.http.HttpSession;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class SurgeApi {

  final WaitingRoom room;
  final SurgeFilter filter;
  final JdbcTemplate db;

  SurgeApi(WaitingRoom room, SurgeFilter filter, JdbcTemplate db) {
    this.room = room;
    this.filter = filter;
    this.db = db;
  }

  @PostMapping("/queue/{event}/join")
  Object join(@PathVariable String event, HttpSession session) {
    return room.join(Auth.user(session), event);
  }

  @GetMapping("/queue/{event}")
  Object status(@PathVariable String event, HttpSession session) {
    return room.status(Auth.user(session), event);
  }

  @PostMapping("/queue/{event}/leave")
  Object leave(@PathVariable String event, HttpSession session) {
    room.leave(Auth.user(session), event);
    return Map.of("ok", true);
  }

  @GetMapping("/admin/surge")
  Object stats(HttpSession session) {
    Auth.admin(session);
    return Map.of(
      "node",
      Map.of(
        "requests",
        filter.seen.sum(),
        "rejected",
        filter.rejected.sum(),
        "inflight",
        filter.maxRequests - filter.requests.availablePermits(),
        "limit",
        filter.maxRequests,
        "bookingLimit",
        filter.maxBookings
      ),
      "events",
      db.queryForList(
        "SELECT a.event_id,e.title,a.capacity,count(w.id) FILTER(WHERE w.state='ADMITTED' AND w.expires_at>clock_timestamp()) AS admitted,count(w.id) FILTER(WHERE w.state='WAITING' AND w.expires_at>clock_timestamp()) AS waiting FROM admission_events a JOIN events e ON e.id=a.event_id LEFT JOIN waiting_room w ON w.event_id=a.event_id GROUP BY a.event_id,e.title,a.capacity ORDER BY e.title"
      )
    );
  }
}
