package com.rewind;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class DistributedLimiter {

  final JdbcTemplate db;

  DistributedLimiter(JdbcTemplate db) {
    this.db = db;
  }

  public void consume(String bucket, int limit, int seconds) {
    var result = db.queryForList(
      "INSERT INTO rate_limits(bucket,hits,reset_at) VALUES (?,1,clock_timestamp()+(? * interval '1 second')) ON CONFLICT(bucket) DO UPDATE SET hits=CASE WHEN rate_limits.reset_at<=clock_timestamp() THEN 1 ELSE rate_limits.hits+1 END,reset_at=CASE WHEN rate_limits.reset_at<=clock_timestamp() THEN clock_timestamp()+(? * interval '1 second') ELSE rate_limits.reset_at END WHERE rate_limits.reset_at<=clock_timestamp() OR rate_limits.hits<? RETURNING hits",
      bucket,
      seconds,
      seconds,
      limit
    );
    if (result.isEmpty()) {
      Integer retry = db.queryForObject(
        "SELECT GREATEST(1,ceil(extract(epoch FROM reset_at-clock_timestamp()))::int) FROM rate_limits WHERE bucket=?",
        Integer.class,
        bucket
      );
      throw new ApiException(
        429,
        "Too many requests. Please retry after the indicated delay.",
        "RATE_LIMITED",
        retry == null ? seconds : retry
      );
    }
  }

  @Scheduled(fixedDelay = 60000)
  public void clean() {
    db.update(
      "DELETE FROM rate_limits WHERE reset_at<clock_timestamp()-interval '1 minute'"
    );
  }
}
