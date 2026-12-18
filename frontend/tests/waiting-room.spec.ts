import { test, expect } from "@playwright/test";
import pg from "pg";
import { randomUUID } from "node:crypto";

test("real waiting room keeps a place across reload, rejects bypasses and recovers from a throttled poll", async ({
  page,
  request,
}) => {
  test.setTimeout(45000);
  const health = await (await request.get("/api/health")).json();
  expect(health.demo).toBe(true);
  const db = new pg.Client({
    host: "127.0.0.1",
    port: 55432,
    database: "rewind",
    user: "rewind",
    password: "rewind-local-only",
  });
  await db.connect();
  const event = "browser-queue-" + randomUUID(),
    title = "Waiting room browser test";
  try {
    await db.query(
      "INSERT INTO events(id,title,artist,venue,city,starts_at,category,theme) VALUES ($1,$2,'A queue test','Rewind test studio','Stockholm',now()+interval '1 day','Live music','aurora')",
      [event, title],
    );
    await db.query(
      "INSERT INTO seats(id,event_id,row_label,number,section,price_cents) VALUES ($1,$2,'A',1,'Main floor',6500)",
      [event + "-A01", event],
    );
    await db.query(
      "INSERT INTO admission_events(event_id,capacity) VALUES ($1,1)",
      [event],
    );
    const blockerSession = await (
      await request.get("/api/auth/session")
    ).json();
    const blockerHeaders = { "X-CSRF-Token": blockerSession.csrf };
    expect(
      (
        await request.post("/api/auth/register", {
          headers: blockerHeaders,
          data: {
            name: "Queue blocker",
            email: randomUUID() + "@test.local",
            password: "browser-test-123",
          },
        })
      ).ok(),
    ).toBe(true);
    const blocker = await (
      await request.post(`/api/queue/${event}/join`, {
        headers: blockerHeaders,
        data: {},
      })
    ).json();
    expect(blocker.state).toBe("ADMITTED");
    const viewerSession = await (
      await page.request.get("/api/auth/session")
    ).json();
    const viewerHeaders = { "X-CSRF-Token": viewerSession.csrf };
    expect(
      (
        await page.request.post("/api/auth/register", {
          headers: viewerHeaders,
          data: {
            name: "Queue viewer",
            email: randomUUID() + "@test.local",
            password: "browser-test-123",
          },
        })
      ).ok(),
    ).toBe(true);
    await expect
      .poll(async () => {
        const events = await (await request.get("/api/events")).json();
        return events.some((item: any) => item.id === event);
      })
      .toBe(true);
    const open = async () => {
      await page.goto("/");
      await page.getByLabel("Search events").fill(title);
      await page.locator(".event-card").filter({ hasText: title }).click();
    };
    await open();
    await expect(
      page.getByRole("heading", { name: "You’re in the waiting room." }),
    ).toBeVisible();
    await expect(page.locator(".queue-position>strong")).toHaveText("1");
    const before = await (await page.request.get(`/api/queue/${event}`)).json();
    for (const token of [null, blocker.token]) {
      const bypass = await page.request.post("/api/holds", {
        headers: {
          ...viewerHeaders,
          "Idempotency-Key": randomUUID(),
          ...(token ? { "X-Queue-Token": token } : {}),
        },
        data: { eventId: event, seatIds: [event + "-A01"] },
      });
      expect(bypass.status()).toBe(428);
    }
    expect(
      (
        await db.query(
          "SELECT count(*)::int AS count FROM bookings WHERE event_id=$1",
          [event],
        )
      ).rows[0].count,
    ).toBe(0);
    await page.reload();
    await page.getByLabel("Search events").fill(title);
    await page.locator(".event-card").filter({ hasText: title }).click();
    await expect(page.locator(".queue-position>strong")).toHaveText("1");
    expect(
      (await (await page.request.get(`/api/queue/${event}`)).json()).token,
    ).toBe(before.token);
    await page.screenshot({
      path: "../preview-waiting-room.png",
      fullPage: true,
    });
    let injected = false;
    await page.route(`**/api/queue/${event}`, async (route) => {
      if (!injected) {
        injected = true;
        await route.fulfill({
          status: 429,
          contentType: "application/json",
          headers: { "Retry-After": "1" },
          body: JSON.stringify({
            message: "Too many requests. Your place is saved.",
            code: "RATE_LIMITED",
            retryAfterSeconds: 1,
          }),
        });
      } else await route.continue();
    });
    await expect(page.getByRole("alert")).toContainText(
      "Your place is saved.",
      { timeout: 10000 },
    );
    expect(
      (
        await request.post(`/api/queue/${event}/leave`, {
          headers: blockerHeaders,
          data: {},
        })
      ).ok(),
    ).toBe(true);
    await expect(
      page.getByRole("button", {
        name: "Seat A1, €65, available",
        exact: true,
      }),
    ).toBeVisible({ timeout: 10000 });
    await expect(page.locator(".admission-notice")).toContainText(
      "It’s your turn.",
    );
    await page.screenshot({ path: "../preview-admission.png", fullPage: true });
    await page.getByRole("button", { name: "Leave booking queue" }).click();
    await expect(
      page.getByRole("heading", { name: "Be there for it." }),
    ).toBeVisible();
  } finally {
    await db.query("DELETE FROM waiting_room WHERE event_id=$1", [event]);
    await db.query("DELETE FROM admission_events WHERE event_id=$1", [event]);
    await db.query("DELETE FROM seats WHERE event_id=$1", [event]);
    await db.query("DELETE FROM events WHERE id=$1", [event]);
    await db.end();
  }
});

test("booking rate limits return 429 with Retry-After without allocating seats", async ({
  request,
}) => {
  const session = await (await request.get("/api/auth/session")).json();
  const headers = { "X-CSRF-Token": session.csrf };
  expect(
    (
      await request.post("/api/auth/register", {
        headers,
        data: {
          name: "Rate limit test",
          email: randomUUID() + "@test.local",
          password: "browser-test-123",
        },
      })
    ).ok(),
  ).toBe(true);
  for (let n = 0; n < 12; n++) {
    const denied = await request.post("/api/holds", {
      headers: { ...headers, "Idempotency-Key": randomUUID() },
      data: { eventId: "northern-lights", seatIds: ["northern-lights-H15"] },
    });
    expect(denied.status()).toBe(428);
  }
  const limited = await request.post("/api/holds", {
    headers: { ...headers, "Idempotency-Key": randomUUID() },
    data: { eventId: "northern-lights", seatIds: ["northern-lights-H15"] },
  });
  expect(limited.status()).toBe(429);
  expect(Number(limited.headers()["retry-after"])).toBeGreaterThan(0);
  const own = await (await request.get("/api/bookings")).json();
  expect(own).toHaveLength(0);
});
