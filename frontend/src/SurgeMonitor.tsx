import { useEffect, useState } from "react";
import { ShieldCheck, ChevronDown } from "lucide-react";
import { api } from "./api";
type Snapshot = {
  node: {
    inflight: number;
    limit: number;
    bookingLimit: number;
    rejected: number;
  };
  events: {
    event_id: string;
    title: string;
    capacity: number;
    admitted: number;
    waiting: number;
  }[];
};
export function SurgeMonitor() {
  const [data, setData] = useState<Snapshot | null>(null),
    [error, setError] = useState("");
  useEffect(() => {
    let alive = true;
    async function load() {
      try {
        const next = await api<Snapshot>("/admin/surge");
        if (alive) {
          setData(next);
          setError("");
        }
      } catch (e) {
        if (alive) setError((e as Error).message);
      }
    }
    load();
    const timer = setInterval(load, 10000);
    return () => {
      alive = false;
      clearInterval(timer);
    };
  }, []);
  const waiting =
    data?.events.reduce((sum, e) => sum + Number(e.waiting), 0) || 0;
  return (
    <details className="surge-monitor">
      <summary>
        <ShieldCheck size={18} />
        <strong>Surge protection</strong>
        <span>
          {data
            ? `${waiting.toLocaleString()} waiting across events`
            : "Connecting to booking traffic"}
          <ChevronDown size={16} />
        </span>
      </summary>
      <div className="surge-monitor-body">
        <p>
          Visitors wait in order. Booking places open as reservations finish or
          idle passes expire.
        </p>
        {error && (
          <p className="inline-error" role="alert">
            {error}
          </p>
        )}
        {data && (
          <>
            <div className="table-scroll">
              <table>
                <thead>
                  <tr>
                    <th>Experience</th>
                    <th>Booking places</th>
                    <th>Waiting</th>
                  </tr>
                </thead>
                <tbody>
                  {data.events.map((event) => (
                    <tr key={event.event_id}>
                      <td>{event.title}</td>
                      <td>
                        {event.admitted} / {event.capacity}
                      </td>
                      <td>{Number(event.waiting).toLocaleString()}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              {data.events.length === 0 && (
                <p>No one has joined an event queue yet.</p>
              )}
            </div>
            <div className="surge-node-stats">
              <span>
                {data.node.inflight} / {data.node.limit} active requests
              </span>
              <span>
                {data.node.bookingLimit} simultaneous booking requests allowed
              </span>
              <span>
                {data.node.rejected.toLocaleString()} requests asked to retry
              </span>
            </div>
            <small>
              Request counters belong to the responding API instance. Queue
              counts are shared across instances.
            </small>
          </>
        )}
      </div>
    </details>
  );
}
