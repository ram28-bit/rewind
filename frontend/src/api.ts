export type Event = {
  id: string;
  title: string;
  artist: string;
  venue: string;
  city: string;
  country: string;
  currency: string;
  timezone: string;
  starts_at: string;
  category: string;
  theme: string;
  capacity: number;
  available: number;
  from_price: number;
};
export type Seat = {
  id: string;
  row_label: string;
  number: number;
  section: string;
  price_cents: number;
  status: string;
};
export type User = { id: string; name: string; email: string; role: string };
export type Booking = {
  currency: string;
  timezone: string;
  country: string;
  id: string;
  title: string;
  artist: string;
  venue: string;
  starts_at: string;
  status: string;
  expires_at: string | null;
  total_cents: number;
  seat_labels: string;
  customer: string;
  event_id: string;
  created_at: string;
};
export type Operation = {
  id: string;
  kind: string;
  detail: string;
  actor: string;
  created_at: string;
  affected: number;
  restored: number;
  recovered_at: string | null;
};
export type PreviewItem = {
  bookingId: string;
  customer: string;
  event: string;
  seats: string[];
  eligible: boolean;
  reason: string;
  recovered: boolean;
};
export type Preview = { operation: Operation; items: PreviewItem[] };
let csrf = "";
export class RequestError extends Error {
  constructor(
    message: string,
    public status: number,
    public retryAfterSeconds = 0,
    public code = "REQUEST_FAILED",
  ) {
    super(message);
  }
}
async function requestOnce<T = any>(
  path: string,
  method = "GET",
  body?: unknown,
  key?: string,
  queueToken?: string,
): Promise<T> {
  let response: Response;
  try {
    response = await fetch("/api" + path, {
      method,
      credentials: "same-origin",
      headers: {
        "Content-Type": "application/json",
        "X-CSRF-Token": csrf,
        ...(key ? { "Idempotency-Key": key } : {}),
        ...(queueToken ? { "X-Queue-Token": queueToken } : {}),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    throw new RequestError(
      "Connection interrupted. Check My tickets before trying a new reservation.",
      0,
    );
  }
  const data = await response
    .json()
    .catch(() => ({ message: "The server could not be reached. Try again." }));
  if (!response.ok) {
    const retry = Number(
      response.headers.get("Retry-After") || data.retryAfterSeconds || 0,
    );
    throw new RequestError(
      (data.message || "The request could not be completed.") +
        (retry > 0 ? ` Try again in ${retry} seconds.` : ""),
      response.status,
      retry,
      data.code || "REQUEST_FAILED",
    );
  }
  if (data.csrf) csrf = data.csrf;
  return data;
}
export async function api<T = any>(
  path: string,
  method = "GET",
  body?: unknown,
  key?: string,
  queueToken?: string,
): Promise<T> {
  for (let attempt = 0; ; attempt++) {
    try {
      return await requestOnce<T>(path, method, body, key, queueToken);
    } catch (e) {
      if (
        method !== "GET" ||
        !(e instanceof RequestError) ||
        e.status !== 503 ||
        attempt >= 5
      )
        throw e;
      await new Promise((resolve) =>
        setTimeout(
          resolve,
          Math.max(1, e.retryAfterSeconds) * 1000 + Math.random() * 1000,
        ),
      );
    }
  }
}
export const money = (cents: number, currency = "EUR") =>
  new Intl.NumberFormat(currency === "INR" ? "en-IN" : "en-IE", {
    style: "currency",
    currency,
    maximumFractionDigits: 0,
  }).format(cents / 100);
export const date = (
  value: string,
  short = false,
  timezone = "Europe/Stockholm",
) =>
  new Intl.DateTimeFormat("en-GB", {
    timeZone: timezone,
    ...(short
      ? { day: "numeric", month: "short" }
      : { weekday: "short", day: "numeric", month: "short", year: "numeric" }),
  }).format(new Date(value));
export const time = (value: string, timezone = "Europe/Stockholm") =>
  new Intl.DateTimeFormat(timezone === "Asia/Kolkata" ? "en-IN" : "en-GB", {
    hourCycle: "h23",
    hour: "2-digit",
    minute: "2-digit",
    timeZone: timezone,
    timeZoneName: "short",
  }).format(new Date(value));
