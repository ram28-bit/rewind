import { test, expect } from "@playwright/test";

test("India filters events and keeps INR and IST through checkout", async ({
  page,
}) => {
  await page.goto("/");
  await page.getByLabel("Filter by city").selectOption("country:India");
  await expect(page.locator(".event-card")).toHaveCount(3);
  await expect(page.locator(".featured")).toContainText("Mumbai Nights");
  await expect(page.locator(".featured")).toContainText("₹1,200");
  await expect(page.locator(".feature-meta")).toContainText("19:00 IST");
  await page.getByLabel("Filter by city").selectOption("Bengaluru");
  await expect(page.locator(".event-card")).toHaveCount(1);
  await expect(page.locator(".featured")).toContainText("Bengaluru Sessions");
  await page.getByLabel("Filter by city").selectOption("country:India");
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await page.getByRole("button", { name: "Guest experience" }).click();
  await expect(page.getByRole("dialog")).toHaveCount(0);
  await page.getByRole("button", { name: "Find your seat" }).click();
  await page
    .getByRole("button", { name: "Seat H1, ₹1,200, available", exact: true })
    .click();
  await expect(page.locator(".seat-legend")).toContainText(
    "Front row · ₹3,500",
  );
  await page
    .getByRole("button", { name: "Reserve my seat", exact: true })
    .click();
  await expect(page.getByRole("dialog")).toContainText("₹1,200");
  await expect(page.getByRole("dialog")).toContainText("19:00 IST");
  await page.getByRole("button", { name: "Confirm demo booking" }).click();
  const ticket = page
    .locator(".ticket-card")
    .filter({ hasText: "Mumbai Nights" })
    .first();
  await expect(ticket).toContainText("₹1,200");
  await expect(ticket).toContainText("19:00 IST");
  await ticket
    .getByRole("button", { name: "Cancel booking", exact: true })
    .click();
  await page
    .getByRole("dialog")
    .getByRole("button", { name: "Cancel booking", exact: true })
    .click();
  await expect(page.getByRole("dialog")).toHaveCount(0);
});

test("customer can register, reserve, confirm, inspect and cancel a booking", async ({
  page,
}) => {
  const errors: string[] = [];
  page.on("pageerror", (e) => errors.push(e.message));
  await page.goto("/");
  await expect(
    page.getByRole("heading", { name: "Be there for it." }),
  ).toBeVisible();
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await page
    .getByRole("button", { name: "New here? Create an account" })
    .click();
  await page.getByLabel("Your name").fill("Browser Test");
  await page
    .getByLabel("Email address")
    .fill(`browser-${Date.now()}@test.local`);
  await page.getByLabel("Password", { exact: true }).fill("browser-test-123");
  await page
    .getByRole("button", { name: "Create account", exact: true })
    .click();
  await expect(page.getByRole("dialog")).toHaveCount(0);
  await page.getByRole("button", { name: "Find your seat" }).click();
  await page
    .getByRole("button", { name: "Seat H3, €45, available", exact: true })
    .click();
  await page
    .getByRole("button", { name: "Seat H4, €45, available", exact: true })
    .click();
  await page
    .getByRole("button", { name: "Reserve my seats", exact: true })
    .click();
  await expect(
    page.getByRole("dialog", { name: "Make it a date." }),
  ).toBeVisible();
  await page.getByRole("button", { name: "Confirm demo booking" }).click();
  await expect(
    page.getByRole("heading", { name: "Good times ahead." }),
  ).toBeVisible();
  await expect(page.locator(".ticket-card")).toHaveCount(1);
  await expect(page.locator(".ticket-card")).toContainText("H3, H4");
  await page.getByRole("button", { name: "View booking" }).click();
  await expect(page.getByRole("dialog")).toContainText(
    "Demo checkout completed",
  );
  await page.getByRole("button", { name: "Close dialog" }).click();
  await page
    .getByRole("button", { name: "Cancel booking", exact: true })
    .click();
  await page
    .getByRole("dialog")
    .getByRole("button", { name: "Cancel booking", exact: true })
    .click();
  await page.getByRole("button", { name: "Past & cancelled" }).click();
  await expect(page.locator(".ticket-card .status")).toHaveText("Cancelled");
  expect(errors).toEqual([]);
});

test("operator previews conflicts and restores only eligible bookings", async ({
  page,
  request,
}) => {
  await page.goto("/");
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await page.getByRole("button", { name: "Operator", exact: true }).click();
  await expect(page.getByRole("dialog")).toHaveCount(0);
  const customerSession = await (await request.get("/api/auth/session")).json();
  const customerHeaders = { "X-CSRF-Token": customerSession.csrf };
  await request.post("/api/auth/register", {
    headers: customerHeaders,
    data: {
      name: "Recovery Test",
      email: `recovery-${Date.now()}@test.local`,
      password: "recovery-test-123",
    },
  });
  const seats = await (await request.get("/api/events/blue-hour/seats")).json();
  const chosen = seats.filter((s: any) => s.status === "AVAILABLE").slice(-3);
  const ids = [];
  for (const seat of chosen) {
    const admission = await (
      await request.post("/api/queue/blue-hour/join", {
        headers: customerHeaders,
        data: {},
      })
    ).json();
    const held = await (
      await request.post("/api/holds", {
        headers: {
          ...customerHeaders,
          "Idempotency-Key": crypto.randomUUID(),
          "X-Queue-Token": admission.token,
        },
        data: { eventId: "blue-hour", seatIds: [seat.id] },
      })
    ).json();
    ids.push(held.id);
    await request.post(`/api/bookings/${held.id}/confirm`, {
      headers: customerHeaders,
      data: {},
    });
  }
  const operatorSession = await (
    await page.request.get("/api/auth/session")
  ).json();
  const cancellation = await page.request.post("/api/admin/cancellations", {
    headers: { "X-CSRF-Token": operatorSession.csrf },
    data: { bookingIds: ids },
  });
  expect(cancellation.ok()).toBe(true);
  const resaleAdmission = await (
    await request.post("/api/queue/blue-hour/join", {
      headers: customerHeaders,
      data: {},
    })
  ).json();
  await request.post("/api/holds", {
    headers: {
      ...customerHeaders,
      "Idempotency-Key": crypto.randomUUID(),
      "X-Queue-Token": resaleAdmission.token,
    },
    data: { eventId: "blue-hour", seatIds: [chosen[0].id] },
  });
  await page.getByRole("button", { name: /Recovery studio/ }).click();
  await page
    .locator(".operation")
    .filter({ hasText: "3 bookings cancelled" })
    .first()
    .click();
  await expect(page.locator(".preview-summary")).toContainText(
    "2 ready to restore",
  );
  await expect(page.locator(".preview-summary")).toContainText("1 conflict");
  await expect(page.locator(".preview-item.blocked input")).toBeDisabled();
  await page.getByRole("button", { name: "Restore 2 bookings" }).click();
  await expect(page.getByRole("status")).toContainText("2 bookings restored");
  await expect(page.locator(".preview-summary")).toContainText(
    "0 ready to restore",
  );
  await expect(page.locator(".preview-summary")).toContainText("1 conflict");
});

test("customer sessions cannot access operator APIs and CSRF is enforced", async ({
  request,
}) => {
  const session = await request.get("/api/auth/session");
  const body = await session.json();
  const noCsrf = await request.post("/api/holds", {
    data: { eventId: "northern-lights", seatIds: ["northern-lights-H10"] },
  });
  expect(noCsrf.status()).toBe(403);
  const login = await request.post("/api/auth/login", {
    headers: { "X-CSRF-Token": body.csrf },
    data: { email: "alex@rewind.local", password: "local-customer-123" },
  });
  expect(login.status()).toBe(200);
  const denied = await request.get("/api/admin/operations");
  expect(denied.status()).toBe(403);
  const all = await request.get("/api/bookings");
  const bookings = await all.json();
  expect(bookings.length).toBeGreaterThan(0);
});

test("mobile discovery has no horizontal overflow and navigation works", async ({
  page,
}) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/");
  await expect(
    page.getByRole("heading", { name: "Be there for it." }),
  ).toBeVisible();
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= window.innerWidth,
    ),
  ).toBe(true);
  await page.getByRole("button", { name: "Open navigation" }).click();
  await page.getByRole("button", { name: "My tickets", exact: true }).click();
  await expect(
    page.getByRole("heading", { name: "Good times ahead." }),
  ).toBeVisible();
  await page.getByRole("button", { name: "Explore events" }).click();
  await page.getByRole("button", { name: "Find your seat" }).click();
  await expect(
    page.getByRole("button", { name: "Sign in to join" }),
  ).toBeVisible();
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= window.innerWidth,
    ),
  ).toBe(true);
});
