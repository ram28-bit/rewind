import { chromium } from "../frontend/node_modules/playwright/index.mjs";
import { fileURLToPath } from "node:url";
const browser = await chromium.launch();
const page = await browser.newPage({
  viewport: { width: 1440, height: 1100 },
  deviceScaleFactor: 1,
});
await page.goto("http://127.0.0.1:5173");
await page.getByRole("heading", { name: "Be there for it." }).waitFor();
await page.evaluate(() => document.fonts.ready);
await page.screenshot({
  path: fileURLToPath(new URL("../preview-discover.png", import.meta.url)),
  fullPage: true,
});
await page.getByRole("button", { name: "Sign in", exact: true }).click();
await page.getByRole("button", { name: "Guest experience" }).click();
await page.getByRole("dialog").waitFor({ state: "hidden" });
await page.getByRole("button", { name: "Find your seat" }).click();
await page
  .getByRole("button", { name: "Seat F3, €45, available", exact: true })
  .click();
await page
  .getByRole("button", { name: "Seat F4, €45, available", exact: true })
  .click();
await page.screenshot({
  path: fileURLToPath(new URL("../preview-seats.png", import.meta.url)),
  fullPage: true,
});
await page.getByRole("button", { name: "Sign out" }).click();
await page.getByRole("button", { name: "Sign in", exact: true }).click();
await page.getByRole("button", { name: "Operator", exact: true }).click();
await page.getByRole("dialog").waitFor({ state: "hidden" });
if (await page.getByRole("button", { name: "Dismiss message" }).isVisible())
  await page.getByRole("button", { name: "Dismiss message" }).click();
await page.getByRole("button", { name: /Recovery studio/ }).click();
await page
  .locator(".operation")
  .filter({ hasText: "3 bookings cancelled" })
  .last()
  .click();
await page.getByRole("heading", { name: "3 bookings cancelled" }).waitFor();
await page.screenshot({
  path: fileURLToPath(new URL("../preview-recovery.png", import.meta.url)),
  fullPage: true,
});
await page.setViewportSize({ width: 390, height: 844 });
await page.reload();
await page.getByRole("heading", { name: "Be there for it." }).waitFor();
await page.evaluate(() => document.fonts.ready);
await page.screenshot({
  path: fileURLToPath(new URL("../preview-mobile.png", import.meta.url)),
  fullPage: true,
});
await page.setViewportSize({ width: 1440, height: 1100 });
await page.getByLabel("Filter by city").selectOption("country:India");
await page
  .locator(".featured")
  .getByRole("heading", { name: "Mumbai Nights" })
  .waitFor();
await page.screenshot({
  path: fileURLToPath(new URL("../preview-india.png", import.meta.url)),
  fullPage: true,
});
await browser.close();
console.log("Saved desktop, seat selection, recovery, and mobile previews.");
