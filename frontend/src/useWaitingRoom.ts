import { useCallback, useEffect, useState } from "react";
import { api, RequestError, type User } from "./api";
export type QueueStatus = {
  state: "WAITING" | "ADMITTED" | "EXPIRED";
  token?: string;
  position: number;
  expiresAt?: string;
  pollAfterSeconds: number;
};
export function useWaitingRoom(eventId: string, user: User | null) {
  const [status, setStatus] = useState<QueueStatus | null>(null),
    [error, setError] = useState(""),
    [paused, setPaused] = useState(false),
    [generation, setGeneration] = useState(0),
    [retryAt, setRetryAt] = useState(0);
  useEffect(() => {
    setStatus(null);
    setError("");
    setRetryAt(0);
    if (!user || paused) return;
    let active = true;
    let timer: ReturnType<typeof setTimeout>;
    let joined = false;
    async function poll() {
      try {
        const next = await api<QueueStatus>(
          `/queue/${eventId}${joined ? "" : "/join"}`,
          joined ? "GET" : "POST",
          joined ? undefined : {},
        );
        if (!active) return;
        joined = true;
        setStatus(next);
        setError("");
        setRetryAt(0);
        if (next.state !== "EXPIRED")
          timer = setTimeout(
            poll,
            next.pollAfterSeconds * 1000 + Math.random() * 1000,
          );
      } catch (e) {
        if (!active) return;
        setError((e as Error).message);
        if (e instanceof RequestError && [401, 403, 404].includes(e.status))
          return;
        const seconds = Math.max(
          2,
          e instanceof RequestError ? e.retryAfterSeconds : 5,
        );
        setRetryAt(Date.now() + seconds * 1000);
        timer = setTimeout(poll, seconds * 1000 + Math.random() * 1000);
      }
    }
    poll();
    return () => {
      active = false;
      clearTimeout(timer);
    };
  }, [eventId, user, paused, generation]);
  const rejoin = useCallback(() => {
    setPaused(false);
    setGeneration((n) => n + 1);
  }, []);
  const finish = useCallback(() => {
    setPaused(true);
    setStatus(null);
  }, []);
  return { status, error, paused, retryAt, rejoin, finish };
}
