import React, { useCallback, useEffect, useRef, useState } from "react";
import { createRoot } from "react-dom/client";
import {
  ArrowDownLeft,
  ArrowLeft,
  ArrowRight,
  ArrowUpRight,
  Check,
  CheckCheck,
  ChevronDown,
  ChevronRight,
  CircleHelp,
  Clock3,
  Compass,
  History,
  LayoutGrid,
  LoaderCircle,
  LockKeyhole,
  LogOut,
  MapPin,
  Menu,
  Music2,
  RotateCcw,
  Search,
  ShieldCheck,
  Sparkles,
  Ticket,
  TriangleAlert,
  Users,
  X,
} from "lucide-react";
import {
  api,
  RequestError,
  money,
  date,
  time,
  type Event,
  type Seat,
  type User,
  type Booking,
  type Operation,
  type Preview,
} from "./api";
import "@fontsource-variable/dm-sans";
import "@fontsource-variable/manrope";
import "./styles.css";
import { useWaitingRoom } from "./useWaitingRoom";
import { SurgeMonitor } from "./SurgeMonitor";

type View = "discover" | "tickets" | "recovery";
type Hold = {
  id: string;
  expires_at: string;
  total_cents: number;
  seats: Seat[];
  event: Event;
  status: string;
};
function Logo() {
  return (
    <span className="brand">
      <span className="brand-symbol">
        <span />
        <span />
      </span>
      rewind<span className="brand-dot">.</span>
    </span>
  );
}
function Art({
  theme = "aurora",
  large = false,
  label,
}: {
  theme?: string;
  large?: boolean;
  label?: string;
}) {
  return (
    <div
      className={`event-art ${theme} ${large ? "large" : ""}`}
      aria-hidden="true"
    >
      <svg viewBox="0 0 640 400" preserveAspectRatio="xMidYMid slice">
        <defs>
          <linearGradient id={`sky-${theme}`} x2="0" y2="1">
            <stop
              stopColor={
                theme === "blue"
                  ? "#013230"
                  : theme === "orange"
                    ? "#FF6A1F"
                    : "#013230"
              }
            />
            <stop
              offset="1"
              stopColor={
                theme === "blue"
                  ? "#3E7165"
                  : theme === "orange"
                    ? "#A73F17"
                    : "#6C9B85"
              }
            />
          </linearGradient>
          <linearGradient id={`ribbon-${theme}`} x2=".8" y2="1">
            <stop
              stopColor={
                theme === "blue"
                  ? "#FF6A1F"
                  : theme === "orange"
                    ? "#F3EBDD"
                    : "#F3EBDD"
              }
            />
            <stop
              offset="1"
              stopColor={
                theme === "blue"
                  ? "#013230"
                  : theme === "orange"
                    ? "#FF6A1F"
                    : "#FF6A1F"
              }
              stopOpacity="0"
            />
          </linearGradient>
        </defs>
        <rect width="640" height="400" fill={`url(#sky-${theme})`} />
        {theme === "aurora" ? (
          <>
            <circle cx="482" cy="90" r="37" fill="#F3EBDD" />
            <path
              d="M-50 150 Q140 -130 350 140 T740 45 L740 180 Q480 340 300 180 T-50 310Z"
              fill={`url(#ribbon-${theme})`}
              opacity=".8"
            />
            <path
              d="M-80 120 Q130 -50 320 155 T700 80"
              fill="none"
              stroke="#FF6A1F"
              strokeWidth="3"
              opacity=".45"
            />
            <path
              d="M0 335 83 274 154 329 242 246 359 323 446 264 535 311 640 263V400H0Z"
              fill="#1C594E"
            />
            <path
              d="M0 363 142 318 226 363 391 304 518 362 640 320V400H0Z"
              fill="#013230"
            />
            {[55, 95, 160, 278, 333, 413, 563, 605].map((x, i) => (
              <circle
                key={x}
                cx={x}
                cy={38 + ((i * 29) % 170)}
                r="1.5"
                fill="#F3EBDD"
              />
            ))}
          </>
        ) : theme === "blue" ? (
          <>
            <circle
              cx="400"
              cy="200"
              r="145"
              fill="none"
              stroke="#F3EBDD"
              strokeWidth="1"
            />
            <circle
              cx="400"
              cy="200"
              r="110"
              fill="none"
              stroke="#F3EBDD"
              strokeWidth="1"
            />
            <circle
              cx="400"
              cy="200"
              r="73"
              fill="none"
              stroke="#F3EBDD"
              strokeWidth="1"
            />
            <path
              d="M265 55v225q-80-30-80 22 0 55 80 20 24-10 24-43V128l106-24v142q-80-26-80 25 0 50 80 17 24-10 24-43V25Z"
              fill="#FF6A1F"
              opacity=".9"
            />
          </>
        ) : (
          <>
            {Array.from({ length: 9 }, (_, i) => (
              <ellipse
                key={i}
                cx="320"
                cy="200"
                rx={45 + i * 32}
                ry={170 - i * 13}
                transform={`rotate(${i * 14} 320 200)`}
                fill="none"
                stroke="#F3EBDD"
                strokeWidth="2"
                opacity={0.3 + i * 0.06}
              />
            ))}
            <circle cx="320" cy="200" r="35" fill="#F3EBDD" />
          </>
        )}
      </svg>
      <span className="art-stamp">
        {label ??
          (theme === "aurora"
            ? "THE AURORA COLLECTIVE"
            : theme === "blue"
              ? "MAYA ELLIS QUARTET"
              : "THE NEXT WAVE")}
      </span>
    </div>
  );
}
function Modal({
  title,
  onClose,
  children,
  wide = false,
}: {
  title: string;
  onClose: () => void;
  children: React.ReactNode;
  wide?: boolean;
}) {
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const prior = document.activeElement as HTMLElement;
    ref.current?.focus();
    const old = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    const key = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
      if (e.key === "Tab" && ref.current) {
        const els = Array.from(
          ref.current.querySelectorAll<HTMLElement>(
            'button:not(:disabled),input,select,a[href],[tabindex="0"]',
          ),
        ).filter((el) => el.offsetParent !== null);
        if (!els.length) {
          e.preventDefault();
          return;
        }
        const first = els[0],
          last = els[els.length - 1];
        if (
          e.shiftKey &&
          (document.activeElement === first ||
            document.activeElement === ref.current)
        ) {
          last.focus();
          e.preventDefault();
        } else if (!e.shiftKey && document.activeElement === last) {
          first.focus();
          e.preventDefault();
        }
      }
    };
    document.addEventListener("keydown", key);
    return () => {
      document.body.style.overflow = old;
      document.removeEventListener("keydown", key);
      prior?.focus();
    };
  }, [onClose]);
  return (
    <div
      className="modal-backdrop"
      onMouseDown={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
    >
      <div
        className={`modal ${wide ? "modal-wide" : ""}`}
        ref={ref}
        tabIndex={-1}
        role="dialog"
        aria-modal="true"
        aria-label={title}
      >
        <div className="modal-title">
          <h2>{title}</h2>
          <button
            className="icon-button"
            aria-label="Close dialog"
            onClick={onClose}
          >
            <X size={20} />
          </button>
        </div>
        {children}
      </div>
    </div>
  );
}
function AuthModal({
  onClose,
  onSuccess,
  demo,
}: {
  onClose: () => void;
  onSuccess: (user: User) => void;
  demo: boolean;
}) {
  const [register, setRegister] = useState(false),
    [email, setEmail] = useState(""),
    [password, setPassword] = useState(""),
    [name, setName] = useState(""),
    [error, setError] = useState(""),
    [busy, setBusy] = useState(false);
  async function login(e?: React.FormEvent, demo?: "customer" | "operator") {
    e?.preventDefault();
    setBusy(true);
    setError("");
    try {
      const result = await api(
        "/auth/" + (register && !demo ? "register" : "login"),
        "POST",
        demo
          ? {
              email:
                demo === "customer"
                  ? "alex@rewind.local"
                  : "operator@rewind.local",
              password:
                demo === "customer"
                  ? "local-customer-123"
                  : "local-admin-change-me",
            }
          : { email, password, ...(register ? { name } : {}) },
      );
      onSuccess(result.user);
      onClose();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }
  return (
    <Modal
      title={register ? "Make yourself at home" : "Welcome back"}
      onClose={onClose}
    >
      <p className="muted">
        {register
          ? "Your next great evening starts here."
          : "Sign in to book a seat or manage your tickets."}
      </p>
      <form onSubmit={login}>
        {register && (
          <label>
            Your name
            <input
              autoComplete="name"
              required
              maxLength={80}
              value={name}
              onChange={(e) => setName(e.target.value)}
            />
          </label>
        )}
        <label>
          Email address
          <input
            type="email"
            autoComplete="email"
            required
            maxLength={254}
            value={email}
            onChange={(e) => setEmail(e.target.value)}
          />
        </label>
        <label>
          Password
          <input
            type="password"
            autoComplete={register ? "new-password" : "current-password"}
            minLength={8}
            maxLength={72}
            required
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />
        </label>
        {error && (
          <p className="inline-error" role="alert">
            {error}
          </p>
        )}
        <button className="button primary full" disabled={busy}>
          {busy ? <LoaderCircle className="spin" size={17} /> : null}
          {register ? "Create account" : "Sign in"}
          <ArrowRight size={17} />
        </button>
      </form>
      <button
        className="text-button full"
        onClick={() => {
          setRegister(!register);
          setError("");
        }}
      >
        {register
          ? "Already have an account? Sign in"
          : "New here? Create an account"}
      </button>
      {demo && (
        <div className="demo-login">
          <span>Just exploring? Try a local demo account.</span>
          <div>
            <button
              className="button secondary"
              disabled={busy}
              onClick={() => login(undefined, "customer")}
            >
              <Ticket size={16} />
              Guest experience
            </button>
            <button
              className="button secondary"
              disabled={busy}
              onClick={() => login(undefined, "operator")}
            >
              <ShieldCheck size={16} />
              Operator
            </button>
          </div>
          <small>Demo accounts contain sample bookings only.</small>
        </div>
      )}
    </Modal>
  );
}
function App() {
  const [view, setView] = useState<View>("discover"),
    [user, setUser] = useState<User | null>(null),
    [events, setEvents] = useState<Event[]>([]),
    [loading, setLoading] = useState(true),
    [error, setError] = useState(""),
    [toast, setToast] = useState(""),
    [auth, setAuth] = useState(false),
    [help, setHelp] = useState(false),
    [mobile, setMobile] = useState(false),
    [chosen, setChosen] = useState<Event | null>(null),
    [hold, setHold] = useState<Hold | null>(null),
    [query, setQuery] = useState(""),
    [category, setCategory] = useState("All events"),
    [city, setCity] = useState(""),
    [refresh, setRefresh] = useState(0),
    [demo, setDemo] = useState(true),
    [demoLoginEnabled, setDemoLoginEnabled] = useState(false);
  const notify = useCallback((message: string) => {
    setToast(message);
    setRefresh((r) => r + 1);
  }, []);
  const closeAuth = useCallback(() => setAuth(false), []),
    closeHelp = useCallback(() => setHelp(false), []);
  const init = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      const [session, items, health] = await Promise.all([
        api("/auth/session"),
        api<Event[]>("/events"),
        api("/health"),
      ]);
      setUser(session.user);
      setEvents(items);
      setDemo(health.demo);
      setDemoLoginEnabled(health.demoLoginEnabled ?? health.demo);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setLoading(false);
    }
  }, []);
  useEffect(() => {
    init();
  }, [init]);
  useEffect(() => {
    if (!toast) return;
    const t = setTimeout(() => setToast(""), 6000);
    return () => clearTimeout(t);
  }, [toast]);
  useEffect(() => {
    if (!loading && !error)
      api<Event[]>("/events")
        .then(setEvents)
        .catch(() => {});
  }, [refresh, loading, error]);
  function navigate(v: View) {
    setChosen(null);
    setView(v);
    setMobile(false);
  }
  async function logout() {
    try {
      await api("/auth/logout", "POST");
      await api("/auth/session");
      setUser(null);
      setHold(null);
      navigate("discover");
      notify("You’re signed out.");
    } catch (e) {
      notify((e as Error).message);
    }
  }
  const locationEvents = events.filter(
    (e) =>
      city === "all" ||
      (city.startsWith("country:")
        ? e.country === city.slice(8)
        : city
          ? e.city === city
          : e.country === "Sweden"),
  );
  const featured = locationEvents[0];
  const filtered = locationEvents.filter(
    (e) =>
      (category === "All events" || e.category === category) &&
      [e.title, e.artist, e.city, e.venue]
        .join(" ")
        .toLowerCase()
        .includes(query.toLowerCase()),
  );
  return (
    <div className="app-shell">
      <aside className={`sidebar ${mobile ? "sidebar-open" : ""}`}>
        <a
          className="brand-link"
          href="#"
          onClick={(e) => {
            e.preventDefault();
            navigate("discover");
          }}
          aria-label="Rewind home"
        >
          <Logo />
        </a>
        <div className="workspace-label">Your next good memory</div>
        <nav>
          <button
            className={view === "discover" ? "active" : ""}
            onClick={() => navigate("discover")}
          >
            <Compass size={20} />
            Discover
            <ChevronRight className="nav-chevron" size={16} />
          </button>
          <button
            className={view === "tickets" ? "active" : ""}
            onClick={() => navigate("tickets")}
          >
            <Ticket size={20} />
            My tickets
          </button>
          <div className="nav-rule" />
          <span className="nav-label">Behind the scenes</span>
          <button
            className={view === "recovery" ? "active" : ""}
            onClick={() => navigate("recovery")}
          >
            <History size={20} />
            Recovery studio<span className="new-tag">New</span>
          </button>
        </nav>
        <div className="sidebar-bottom">
          <div className="sidebar-note">
            <ShieldCheck size={23} />
            <h3>
              Good nights.
              <br />
              Peace of mind.
            </h3>
            <p>
              Your seat stays yours.
              <br />
              Even when plans get complicated.
            </p>
          </div>
          <button className="help-button" onClick={() => setHelp(true)}>
            <CircleHelp size={18} />A little help
            <ArrowUpRight size={15} />
          </button>
          <div className="sidebar-footer">
            <span className="live-dot" />
            Built for the moment.
          </div>
        </div>
      </aside>
      {mobile && (
        <button
          className="sidebar-scrim"
          aria-label="Close navigation"
          onClick={() => setMobile(false)}
        />
      )}
      <div className="main-shell">
        <header className="topbar">
          <div className="breadcrumb">
            <button
              className="icon-button mobile-menu"
              onClick={() => setMobile(!mobile)}
              aria-label="Open navigation"
            >
              <Menu size={21} />
            </button>
            <span>Experiences</span>
            <ChevronRight size={14} />
            <strong>
              {chosen
                ? "Choose your seats"
                : view === "discover"
                  ? "Discover"
                  : view === "tickets"
                    ? "My tickets"
                    : "Recovery studio"}
            </strong>
          </div>
          <div className="topbar-actions">
            <span className="connection">
              <span className={`live-dot ${error ? "offline" : ""}`} />
              {error
                ? "Connection unavailable"
                : loading
                  ? "Connecting"
                  : "Connected"}
            </span>
            {user ? (
              <>
                <button
                  className="user-pill"
                  onClick={() => navigate("tickets")}
                >
                  <span className="avatar">
                    {user.name
                      .split(" ")
                      .map((s) => s[0])
                      .slice(0, 2)
                      .join("")}
                  </span>
                  <span>{user.name.split(" ")[0]}</span>
                </button>
                <button
                  className="icon-button"
                  onClick={logout}
                  aria-label="Sign out"
                >
                  <LogOut size={17} />
                </button>
              </>
            ) : (
              <button
                className="button small secondary"
                onClick={() => setAuth(true)}
              >
                Sign in
                <ArrowUpRight size={15} />
              </button>
            )}
          </div>
        </header>
        <main>
          {loading ? (
            <div className="loading-state">
              <LoaderCircle className="spin" />
              <p>Finding your next great evening…</p>
            </div>
          ) : error ? (
            <div className="empty-state">
              <TriangleAlert />
              <h2>We couldn’t connect</h2>
              <p>{error}</p>
              <button className="button primary" onClick={init}>
                Try again
              </button>
            </div>
          ) : chosen ? (
            <SeatPicker
              event={chosen}
              user={user}
              onBack={() => setChosen(null)}
              onLogin={() => setAuth(true)}
              onHeld={(h) => {
                setHold(h);
                notify(
                  "Your seats are held. You have five minutes to check out.",
                );
              }}
              notify={notify}
              refresh={refresh}
            />
          ) : view === "discover" ? (
            <>
              <div className="page-heading">
                <div>
                  <div className="small-greeting">
                    <span className="greeting-line" />
                    For the nights you’ll talk about.
                  </div>
                  <h1>Be there for it.</h1>
                  <p>Find your people. Feel the music. Make a memory.</p>
                </div>
                <label className="location-chip">
                  <MapPin size={16} />
                  <select
                    aria-label="Filter by city"
                    value={city}
                    onChange={(e) => setCity(e.target.value)}
                  >
                    <option value="all">All locations</option>
                    <optgroup label="Sweden">
                      <option value="">Sweden</option>
                      <option>Stockholm</option>
                      <option>Gothenburg</option>
                    </optgroup>
                    <optgroup label="India">
                      <option value="country:India">India</option>
                      <option>Mumbai</option>
                      <option>Bengaluru</option>
                      <option>New Delhi</option>
                    </optgroup>
                  </select>
                </label>
              </div>
              {featured && (
                <section className="featured">
                  <div className="featured-copy">
                    <span className="feature-tag">
                      <Sparkles size={14} />
                      In the spotlight
                    </span>
                    <h2>{featured.title}</h2>
                    <p className="feature-artist">{featured.artist}</p>
                    <div className="feature-meta">
                      <span>
                        <MapPin size={15} />
                        {featured.venue}, {featured.city}
                      </span>
                      <span>
                        <Clock3 size={15} />
                        {date(
                          featured.starts_at,
                          true,
                          featured.timezone,
                        )} · {time(featured.starts_at, featured.timezone)}
                      </span>
                    </div>
                    <div className="feature-bottom">
                      <button
                        className="button light"
                        onClick={() => setChosen(featured)}
                      >
                        Find your seat
                        <ArrowUpRight size={18} />
                      </button>
                      <span>
                        From{" "}
                        <strong>
                          {money(featured.from_price, featured.currency)}
                        </strong>
                      </span>
                    </div>
                  </div>
                  <Art large theme={featured.theme} label={featured.artist} />
                  <div className="feature-date">
                    <strong>
                      {new Intl.DateTimeFormat("en-GB", {
                        day: "numeric",
                        timeZone: featured.timezone,
                      }).format(new Date(featured.starts_at))}
                    </strong>
                    <span>
                      {new Intl.DateTimeFormat("en-GB", {
                        month: "short",
                        year: "2-digit",
                        timeZone: featured.timezone,
                      }).format(new Date(featured.starts_at))}
                    </span>
                  </div>
                </section>
              )}
              <div className="discovery-tools">
                <div className="section-title">
                  <h2>Something to look forward to</h2>
                  <span>{filtered.length} curated experiences</span>
                </div>
                <div className="filter-bar">
                  <div className="filter-tabs">
                    {["All events", "Live music", "Jazz", "Electronic"].map(
                      (c) => (
                        <button
                          key={c}
                          className={category === c ? "selected" : ""}
                          onClick={() => setCategory(c)}
                        >
                          {c}
                        </button>
                      ),
                    )}
                  </div>
                  <div className="search-field">
                    <Search size={16} />
                    <input
                      aria-label="Search events"
                      placeholder="Find your kind of night"
                      value={query}
                      onChange={(e) => setQuery(e.target.value)}
                    />
                    {query && (
                      <button
                        aria-label="Clear search"
                        onClick={() => setQuery("")}
                      >
                        <X size={14} />
                      </button>
                    )}
                  </div>
                </div>
              </div>
              <div className="event-grid">
                {filtered.map((e) => (
                  <button
                    className="event-card"
                    key={e.id}
                    onClick={() => setChosen(e)}
                  >
                    <div className="card-art">
                      <Art theme={e.theme} label={e.artist} />
                      <span className="category-chip">{e.category}</span>
                      <span className="card-open">
                        <ArrowUpRight size={21} />
                      </span>
                    </div>
                    <div className="card-body">
                      <div className="card-date">
                        <strong>{new Date(e.starts_at).getUTCDate()}</strong>
                        <span>
                          {new Date(e.starts_at).toLocaleString("en-GB", {
                            month: "short",
                            timeZone: "UTC",
                          })}
                        </span>
                      </div>
                      <div className="card-details">
                        <h3>{e.title}</h3>
                        <p>
                          {e.venue} · {e.city}
                        </p>
                        <div className="card-pricing">
                          <span>
                            From{" "}
                            <strong>{money(e.from_price, e.currency)}</strong>
                          </span>
                          <span className="availability">
                            <span />
                            {e.available} seats available
                          </span>
                        </div>
                      </div>
                    </div>
                  </button>
                ))}
              </div>
              {filtered.length === 0 && (
                <div className="empty-state">
                  <Search />
                  <h3>No matching nights yet</h3>
                  <p>Try another search or choose a different category.</p>
                  <button
                    className="text-button"
                    onClick={() => {
                      setCategory("All events");
                      setCity("");
                      setQuery("");
                    }}
                  >
                    Clear filters
                  </button>
                </div>
              )}
              <section className="trust-strip">
                <div>
                  <ShieldCheck />
                  <span>
                    <strong>One seat. One owner.</strong>
                    <small>Reservations protected in real time.</small>
                  </span>
                </div>
                <div>
                  <Clock3 />
                  <span>
                    <strong>A moment to make it yours.</strong>
                    <small>Five minutes to finish your booking.</small>
                  </span>
                </div>
                <div>
                  <RotateCcw />
                  <span>
                    <strong>Mistakes have a way back.</strong>
                    <small>Thoughtful recovery, built right in.</small>
                  </span>
                </div>
              </section>
            </>
          ) : view === "tickets" ? (
            <Tickets
              user={user}
              onLogin={() => setAuth(true)}
              onExplore={() => navigate("discover")}
              onResume={setHold}
              notify={notify}
              refresh={refresh}
            />
          ) : (
            <Recovery
              user={user}
              onLogin={() => setAuth(true)}
              notify={notify}
              refresh={refresh}
            />
          )}
        </main>
        <footer className="page-footer">
          <span>Made for being there.</span>
          <span>
            Rewind © {new Date().getFullYear()}
            <span className="footer-separator" />{" "}
            {demo ? "Local demo · No real payments" : "Booking platform"}
          </span>
        </footer>
      </div>
      {auth && (
        <AuthModal
          demo={demoLoginEnabled}
          onClose={closeAuth}
          onSuccess={(u) => {
            setUser(u);
            notify(`Welcome, ${u.name.split(" ")[0]}.`);
          }}
        />
      )}
      {help && (
        <Modal title="A little help" onClose={closeHelp}>
          <div className="help-content">
            <h3>How do reservations work?</h3>
            <p>
              Choose up to six seats and reserve them. They’re held for five
              minutes while you finish checkout. When the timer ends, the seats
              become available again.
            </p>
            <h3>Will I be charged?</h3>
            <p>
              This is a local demo. Checkout records a confirmed booking without
              collecting money. These tickets aren’t valid for admission.
            </p>
            <h3>What does recovery do?</h3>
            <p>
              Operators can preview cancelled bookings and restore selected
              ones. Seats reserved or changed afterward are flagged as conflicts
              and remain protected.
            </p>
            <h3>What if my connection drops?</h3>
            <p>
              Open My tickets after reconnecting to check the booking status
              before making another reservation.
            </p>
          </div>
        </Modal>
      )}
      {hold && (
        <Checkout
          hold={hold}
          onClose={() => setHold(null)}
          onDone={() => {
            setHold(null);
            navigate("tickets");
            notify("You’re going! Your demo ticket is ready.");
          }}
          notify={notify}
          demo={demo}
        />
      )}
      {toast && (
        <div className="toast" role="status">
          <CheckCheck size={19} />
          <span>{toast}</span>
          <button aria-label="Dismiss message" onClick={() => setToast("")}>
            <X size={16} />
          </button>
        </div>
      )}
    </div>
  );
}

function SeatPicker({
  event,
  user,
  onBack,
  onLogin,
  onHeld,
  notify,
  refresh,
}: {
  event: Event;
  user: User | null;
  onBack: () => void;
  onLogin: () => void;
  onHeld: (h: Hold) => void;
  notify: (m: string) => void;
  refresh: number;
}) {
  const [seats, setSeats] = useState<Seat[]>([]),
    [selection, setSelection] = useState<string[]>([]),
    [busy, setBusy] = useState(false),
    [loading, setLoading] = useState(true),
    [error, setError] = useState("");
  const keyRef = useRef({ selection: "", key: "" });
  const room = useWaitingRoom(event.id, user);
  useEffect(() => {
    if (room.status?.state !== "ADMITTED") return;
    let alive = true;
    async function load() {
      try {
        const result = await api<Seat[]>(`/events/${event.id}/seats`);
        if (alive) {
          setSeats(result);
          setError("");
        }
      } catch (e) {
        if (alive) setError((e as Error).message);
      } finally {
        if (alive) setLoading(false);
      }
    }
    load();
    const t = setInterval(load, 2000);
    return () => {
      alive = false;
      clearInterval(t);
    };
  }, [event.id, refresh, room.status?.state]);
  const selected = seats.filter((s) => selection.includes(s.id));
  const total = selected.reduce((sum, s) => sum + s.price_cents, 0);
  async function reserve() {
    if (!user) {
      onLogin();
      return;
    }
    setBusy(true);
    setError("");
    try {
      const signature = selection.slice().sort().join(",");
      if (keyRef.current.selection !== signature)
        keyRef.current = { selection: signature, key: crypto.randomUUID() };
      const h = await api<Hold>(
        "/holds",
        "POST",
        { eventId: event.id, seatIds: selection },
        keyRef.current.key,
        room.status?.token,
      );
      room.finish();
      onHeld(h);
      setSelection([]);
      keyRef.current = { selection: "", key: "" };
    } catch (e) {
      setError((e as Error).message);
      if (e instanceof RequestError && e.code === "QUEUE_REQUIRED") {
        room.rejoin();
      }
      if (e instanceof RequestError && [400, 409].includes(e.status)) {
        keyRef.current = { selection: "", key: "" };
        setSelection([]);
      }
      api<Seat[]>(`/events/${event.id}/seats`)
        .then(setSeats)
        .catch(() => {});
    } finally {
      setBusy(false);
    }
  }
  function toggle(s: Seat) {
    if (selection.includes(s.id))
      setSelection(selection.filter((id) => id !== s.id));
    else if (selection.length < 6) setSelection([...selection, s.id]);
    else notify("You can choose up to six seats per booking.");
  }
  return (
    <>
      <button className="back-link" onClick={onBack}>
        <ArrowLeft size={16} />
        Back to experiences
      </button>
      <div className="page-heading seat-heading">
        <div>
          <span className="feature-tag on-light">
            <Music2 size={14} />
            {event.category}
          </span>
          <h1>{event.title}</h1>
          <p>{event.artist}</p>
        </div>
        <div className="event-where">
          <span>
            <MapPin size={16} />
            {event.venue}, {event.city}
          </span>
          <span>
            <Clock3 size={16} />
            {date(event.starts_at, false, event.timezone)} ·{" "}
            {time(event.starts_at, event.timezone)}
          </span>
        </div>
      </div>
      {room.status?.state !== "ADMITTED" ? (
        <section className="waiting-room" aria-live="polite">
          <div className="waiting-emblem">
            <Users size={32} />
            <span>
              <ShieldCheck size={18} />
            </span>
          </div>
          <span className="feature-tag on-light">
            A fair turn for every fan
          </span>
          <h2>
            {room.paused
              ? "Your seats are reserved."
              : !user
                ? "A little space for everyone."
                : room.status?.state === "WAITING"
                  ? "You’re in the waiting room."
                  : room.status?.state === "EXPIRED"
                    ? "Your booking turn has ended."
                    : "Finding your place…"}
          </h2>
          <p>
            {room.paused
              ? "Finish checkout from My tickets, or join again to choose more seats."
              : !user
                ? "Sign in to join the event queue. When it’s your turn, the live seat map opens automatically."
                : room.status?.state === "WAITING"
                  ? "Keep this page open. We’ll let you in automatically when a booking place opens up."
                  : room.status?.state === "EXPIRED"
                    ? "Join again when you’re ready. Existing reservations remain safe."
                    : "Checking for an available booking place."}
          </p>
          {room.status?.state === "WAITING" && (
            <div className="queue-position">
              <span>Your place in line</span>
              <strong>{room.status.position.toLocaleString()}</strong>
              <small>
                {Math.max(0, room.status.position - 1).toLocaleString()} people
                ahead of you
              </small>
            </div>
          )}
          {room.error && (
            <p className="inline-error" role="alert">
              {room.error}
              {room.retryAt > Date.now() ? " We’ll retry automatically." : ""}
            </p>
          )}
          {!user ? (
            <button className="button primary" onClick={onLogin}>
              Sign in to join
              <ArrowRight size={17} />
            </button>
          ) : room.paused || room.status?.state === "EXPIRED" ? (
            <button className="button primary" onClick={room.rejoin}>
              Join the booking queue
              <ArrowRight size={17} />
            </button>
          ) : (
            <span className="live-badge">
              <span className="live-dot" />
              {room.error
                ? "Reconnecting without losing your turn"
                : "Your place is saved"}
            </span>
          )}
          <div className="waiting-assurance">
            <span>
              <Check size={15} />
              One place per account
            </span>
            <span>
              <Clock3 size={15} />
              Automatic admission
            </span>
            <span>
              <ShieldCheck size={15} />
              Booking protected at the server
            </span>
          </div>
        </section>
      ) : (
        <>
          <div className="admission-notice">
            <ShieldCheck size={17} />
            <span>
              It’s your turn. Choose up to 6 seats, then reserve them for
              checkout.
            </span>
            <button
              className="text-button"
              onClick={async () => {
                try {
                  await api(`/queue/${event.id}/leave`, "POST", {});
                  room.finish();
                  onBack();
                } catch (e) {
                  notify((e as Error).message);
                }
              }}
            >
              Leave booking queue
            </button>
          </div>
          {room.error && (
            <p className="inline-error" role="alert">
              {room.error}
            </p>
          )}
          <div className="seat-layout">
            <section className="seat-map-card">
              <div className="seat-card-header">
                <div>
                  <h2>A little closer to the moment.</h2>
                  <p>Choose up to 6 seats. Every spot has a story.</p>
                </div>
                <span className="live-badge">
                  <span className="live-dot" />
                  Live seat map
                </span>
              </div>
              <div className="seat-map-scroll">
                <div className="seat-map">
                  <div className="stage">
                    <span>The stage</span>
                  </div>
                  <div className="front-label">You’re facing the stage</div>
                  {loading ? (
                    <div className="loading-state">
                      <LoaderCircle className="spin" />
                    </div>
                  ) : (
                    Array.from("ABCDEFGH").map((row) => (
                      <div className="seat-row" key={row}>
                        <span className="row-label">{row}</span>
                        {seats
                          .filter((s) => s.row_label === row)
                          .map((s) => (
                            <React.Fragment key={s.id}>
                              {s.number === 9 && <span className="aisle" />}
                              <button
                                disabled={
                                  s.status !== "AVAILABLE" &&
                                  !selection.includes(s.id)
                                }
                                className={`seat ${s.status !== "AVAILABLE" ? "unavailable" : ""} ${selection.includes(s.id) ? "picked" : ""} ${s.section === "Front row" ? "premium" : s.section === "Main floor" ? "standard" : "circle"}`}
                                aria-label={`Seat ${row}${s.number}, ${money(s.price_cents, event.currency)}, ${s.status === "AVAILABLE" ? "available" : s.status.toLowerCase()}`}
                                aria-pressed={selection.includes(s.id)}
                                title={`${row}${s.number} · ${s.section} · ${money(s.price_cents, event.currency)}`}
                                onClick={() => toggle(s)}
                              >
                                {selection.includes(s.id) ? (
                                  <Check size={13} />
                                ) : (
                                  s.number
                                )}
                              </button>
                            </React.Fragment>
                          ))}
                        <span className="row-label">{row}</span>
                      </div>
                    ))
                  )}
                </div>
              </div>
              <div className="seat-legend">
                <span>
                  <i className="legend-box premium" />
                  Front row ·{" "}
                  {money(
                    seats.find((s) => s.section === "Front row")?.price_cents ??
                      0,
                    event.currency,
                  )}
                </span>
                <span>
                  <i className="legend-box standard" />
                  Main floor ·{" "}
                  {money(
                    seats.find((s) => s.section === "Main floor")
                      ?.price_cents ?? 0,
                    event.currency,
                  )}
                </span>
                <span>
                  <i className="legend-box circle" />
                  Upper circle ·{" "}
                  {money(
                    seats.find((s) => s.section === "Upper circle")
                      ?.price_cents ?? 0,
                    event.currency,
                  )}
                </span>
                <span>
                  <i className="legend-box unavailable" />
                  Unavailable
                </span>
                <span>
                  <i className="legend-box picked" />
                  Your selection
                </span>
              </div>
            </section>
            <aside className="selection-card">
              <span className="selection-icon">
                <Ticket size={24} />
              </span>
              <h2>Your evening, reserved.</h2>
              <p className="muted">The best memories start with a seat.</p>
              <div className="selected-seats">
                {selected.length === 0 ? (
                  <div className="selection-placeholder">
                    <span>Pick a seat on the map</span>
                    <small>Your selection will appear here.</small>
                  </div>
                ) : (
                  selected.map((s) => (
                    <div className="selection-line" key={s.id}>
                      <span className="seat-label">
                        {s.row_label}
                        {s.number}
                      </span>
                      <div>
                        <strong>{s.section}</strong>
                        <small>1 admission</small>
                      </div>
                      <strong>{money(s.price_cents, event.currency)}</strong>
                      <button
                        className="icon-button"
                        aria-label={`Remove seat ${s.row_label}${s.number}`}
                        onClick={() => toggle(s)}
                      >
                        <X size={14} />
                      </button>
                    </div>
                  ))
                )}
              </div>
              <div className="total-line">
                <span>
                  Total{" "}
                  <small>
                    {selected.length} {selected.length === 1 ? "seat" : "seats"}
                  </small>
                </span>
                <strong>{money(total, event.currency)}</strong>
              </div>
              {error && (
                <p className="inline-error" role="alert">
                  {error}
                </p>
              )}
              <button
                className="button primary full"
                disabled={
                  !selected.length ||
                  busy ||
                  selected.some((s) => s.status !== "AVAILABLE")
                }
                onClick={reserve}
              >
                {busy ? (
                  <LoaderCircle className="spin" size={17} />
                ) : (
                  <LockKeyhole size={17} />
                )}
                Reserve {selected.length === 1 ? "my seat" : "my seats"}
                <ArrowRight size={17} />
              </button>
              <p className="reservation-note">
                <Clock3 size={14} />
                Held for 5 minutes. Time to make it yours.
              </p>
              <div className="selection-assurance">
                <ShieldCheck size={19} />
                <span>
                  Seats are locked when reserved.
                  <br />
                  No double bookings. No surprises.
                </span>
              </div>
            </aside>
          </div>
        </>
      )}
    </>
  );
}

function Checkout({
  hold,
  onClose,
  onDone,
  notify,
  demo,
}: {
  hold: Hold;
  onClose: () => void;
  onDone: () => void;
  notify: (m: string) => void;
  demo: boolean;
}) {
  const [now, setNow] = useState(Date.now()),
    [busy, setBusy] = useState(false),
    [error, setError] = useState("");
  const close = useCallback(onClose, [onClose]);
  useEffect(() => {
    const t = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(t);
  }, []);
  const left = Math.max(
    0,
    Math.ceil((new Date(hold.expires_at).getTime() - now) / 1000),
  );
  async function confirm() {
    setBusy(true);
    setError("");
    try {
      await api(`/bookings/${hold.id}/confirm`, "POST", {});
      onDone();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }
  async function release() {
    setBusy(true);
    try {
      await api(`/bookings/${hold.id}/cancel`, "POST", {});
      onClose();
      notify("Reservation released. The seats are available again.");
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }
  return (
    <Modal title="Make it a date." onClose={close}>
      <div className={`countdown ${left === 0 ? "expired" : ""}`}>
        <Clock3 size={20} />
        <span>
          {left
            ? "Your seats are saved for you"
            : "Your reservation has expired"}
        </span>
        <strong>
          {Math.floor(left / 60)}:{String(left % 60).padStart(2, "0")}
        </strong>
      </div>
      <div className="checkout-event">
        <Art theme={hold.event.theme} label={hold.event.artist} />
        <div>
          <h3>{hold.event.title}</h3>
          <p>
            {date(hold.event.starts_at, true, hold.event.timezone)} ·{" "}
            {time(hold.event.starts_at, hold.event.timezone)}
          </p>
          <p>{hold.event.venue}</p>
        </div>
      </div>
      <div className="checkout-seats">
        {hold.seats.map((s) => (
          <span key={s.id}>
            <Ticket size={15} />
            {s.row_label}
            {s.number}
          </span>
        ))}
      </div>
      <div className="total-line">
        <span>
          {hold.seats.length} tickets <small>All fees included</small>
        </span>
        <strong>{money(hold.total_cents, hold.event.currency)}</strong>
      </div>
      <div className="info-banner">
        <ShieldCheck size={19} />
        <span>
          {demo
            ? "Demo checkout. No card details or money required. Tickets are for testing only."
            : "Live payments have not been configured. Checkout is unavailable."}
        </span>
      </div>
      {error && (
        <p role="alert" className="inline-error">
          {error}
        </p>
      )}
      <button
        className="button primary full"
        onClick={confirm}
        disabled={busy || left === 0 || !demo}
      >
        {busy ? (
          <LoaderCircle size={17} className="spin" />
        ) : (
          <Check size={17} />
        )}
        Confirm demo booking
        <ArrowRight size={17} />
      </button>
      <button className="text-button full" onClick={release} disabled={busy}>
        Release my seats
      </button>
      <p className="micro-copy">
        You can close this window and continue from My tickets.
      </p>
    </Modal>
  );
}

function Tickets({
  user,
  onLogin,
  onExplore,
  onResume,
  notify,
  refresh,
}: {
  user: User | null;
  onLogin: () => void;
  onExplore: () => void;
  onResume: (h: Hold) => void;
  notify: (m: string) => void;
  refresh: number;
}) {
  const [items, setItems] = useState<Booking[]>([]),
    [loading, setLoading] = useState(true),
    [error, setError] = useState(""),
    [filter, setFilter] = useState("Upcoming"),
    [cancel, setCancel] = useState<Booking | null>(null),
    [detail, setDetail] = useState<any>(null),
    [busy, setBusy] = useState(false);
  const closeCancel = useCallback(() => setCancel(null), []),
    closeDetail = useCallback(() => setDetail(null), []);
  useEffect(() => {
    if (!user) {
      setLoading(false);
      return;
    }
    let live = true;
    async function load() {
      try {
        const result = await api<Booking[]>("/bookings");
        if (live) {
          setItems(result);
          setError("");
        }
      } catch (e) {
        if (live) setError((e as Error).message);
      } finally {
        if (live) setLoading(false);
      }
    }
    load();
    const t = setInterval(load, 5000);
    return () => {
      live = false;
      clearInterval(t);
    };
  }, [user, refresh]);
  async function doCancel() {
    if (!cancel) return;
    setBusy(true);
    try {
      await api(`/bookings/${cancel.id}/cancel`, "POST", {});
      setCancel(null);
      notify("Booking cancelled. Your seats have been released.");
    } catch (e) {
      setError((e as Error).message);
      setCancel(null);
    } finally {
      setBusy(false);
    }
  }
  async function open(b: Booking) {
    try {
      const d = await api(`/bookings/${b.id}`);
      if (b.status === "HELD") onResume(d);
      else setDetail(d);
    } catch (e) {
      setError((e as Error).message);
    }
  }
  const filtered = items.filter(
    (b) =>
      filter === "All bookings" ||
      (filter === "Upcoming"
        ? ["CONFIRMED", "HELD"].includes(b.status)
        : ["CANCELLED", "EXPIRED"].includes(b.status)),
  );
  return (
    <>
      <div className="page-heading">
        <div>
          <div className="small-greeting">
            <Ticket size={17} />
            Your plans, all in one place.
          </div>
          <h1>Good times ahead.</h1>
          <p>Your tickets, reservations, and the story so far.</p>
        </div>
        <button className="button secondary" onClick={onExplore}>
          Explore events
          <ArrowUpRight size={16} />
        </button>
      </div>
      {!user ? (
        <div className="empty-state account-empty">
          <Ticket size={42} />
          <h2>Your next memory lives here.</h2>
          <p>Sign in to see your tickets and finish reservations.</p>
          <button className="button primary" onClick={onLogin}>
            Sign in
            <ArrowRight size={17} />
          </button>
        </div>
      ) : (
        <>
          <div className="filter-tabs ticket-tabs">
            {["Upcoming", "Past & cancelled", "All bookings"].map((f) => (
              <button
                key={f}
                className={f === filter ? "selected" : ""}
                onClick={() => setFilter(f)}
              >
                {f}
              </button>
            ))}
            <span>{filtered.length} bookings</span>
          </div>
          {error && (
            <p role="alert" className="inline-error">
              {error}
            </p>
          )}
          {loading ? (
            <div className="loading-state">
              <LoaderCircle className="spin" />
            </div>
          ) : filtered.length === 0 ? (
            <div className="empty-state">
              <Ticket />
              <h2>A clean calendar. A little possibility.</h2>
              <p>Browse the lineup and find something worth going out for.</p>
              <button className="button primary" onClick={onExplore}>
                Discover an evening
                <ArrowRight size={17} />
              </button>
            </div>
          ) : (
            <div className="ticket-list">
              {filtered.map((b) => (
                <article className="ticket-card" key={b.id}>
                  <div className="ticket-date">
                    <strong>{new Date(b.starts_at).getUTCDate()}</strong>
                    <span>
                      {new Date(b.starts_at).toLocaleString("en-GB", {
                        month: "short",
                      })}
                    </span>
                  </div>
                  <div className="ticket-main">
                    <span className={`status ${b.status.toLowerCase()}`}>
                      {b.status === "HELD"
                        ? "Reserved"
                        : b.status.charAt(0) + b.status.slice(1).toLowerCase()}
                    </span>
                    <h3>{b.title}</h3>
                    <p>
                      {b.venue} · {time(b.starts_at, b.timezone)}
                    </p>
                    <span className="ticket-reference">
                      #{b.id.slice(0, 8).toUpperCase()}
                    </span>
                  </div>
                  <div className="ticket-seat-info">
                    <small>Your seats</small>
                    <strong>{b.seat_labels}</strong>
                    <span>{money(b.total_cents, b.currency)}</span>
                  </div>
                  <div className="ticket-actions">
                    <button
                      className="button secondary"
                      onClick={() => open(b)}
                    >
                      {b.status === "HELD" ? "Finish checkout" : "View booking"}
                      <ArrowUpRight size={15} />
                    </button>
                    {["CONFIRMED", "HELD"].includes(b.status) && (
                      <button
                        className="text-button"
                        onClick={() => setCancel(b)}
                      >
                        {b.status === "HELD"
                          ? "Release seats"
                          : "Cancel booking"}
                      </button>
                    )}
                  </div>
                </article>
              ))}
            </div>
          )}
        </>
      )}
      {cancel && (
        <Modal title="Release these seats?" onClose={closeCancel}>
          <p className="muted">
            Your booking for <strong>{cancel.title}</strong>, seats{" "}
            {cancel.seat_labels}, will be cancelled and the seats will become
            available to others.
          </p>
          <div className="info-banner">
            <TriangleAlert size={20} />
            <span>
              This is a demo booking. No payment or refund will be processed.
            </span>
          </div>
          <button
            className="button danger full"
            disabled={busy}
            onClick={doCancel}
          >
            Cancel booking
          </button>
          <button className="text-button full" onClick={closeCancel}>
            Keep my booking
          </button>
        </Modal>
      )}
      {detail && (
        <Modal title="Your booking" onClose={closeDetail}>
          <span className={`status ${detail.status.toLowerCase()}`}>
            {detail.status}
          </span>
          <h3 className="booking-title">{detail.event.title}</h3>
          <p className="muted">
            {date(detail.event.starts_at, false, detail.event.timezone)} ·{" "}
            {time(detail.event.starts_at, detail.event.timezone)}
            <br />
            {detail.event.venue}
          </p>
          <div className="checkout-seats">
            {detail.seats.map((s: Seat) => (
              <span key={s.id}>
                <Ticket size={15} />
                {s.row_label}
                {s.number}
              </span>
            ))}
          </div>
          <div className="booking-reference">
            <small>Booking reference</small>
            <strong>{detail.id}</strong>
          </div>
          <h4>Booking history</h4>
          <div className="booking-history">
            {detail.history.map((h: any, i: number) => (
              <div key={i}>
                <span className="history-dot" />
                <div>
                  <strong>
                    {h.kind.charAt(0) + h.kind.slice(1).toLowerCase()}
                  </strong>
                  <p>{h.detail}</p>
                  <small>
                    {new Date(h.created_at).toLocaleString("en-GB")}
                  </small>
                </div>
              </div>
            ))}
          </div>
          <p className="micro-copy">Demo ticket · Not valid for admission.</p>
        </Modal>
      )}
    </>
  );
}

function Recovery({
  user,
  onLogin,
  notify,
  refresh,
}: {
  user: User | null;
  onLogin: () => void;
  notify: (m: string) => void;
  refresh: number;
}) {
  const [tab, setTab] = useState<"timeline" | "bookings">("timeline"),
    [stats, setStats] = useState<any>(null),
    [operations, setOperations] = useState<Operation[]>([]),
    [bookings, setBookings] = useState<Booking[]>([]),
    [preview, setPreview] = useState<Preview | null>(null),
    [selection, setSelection] = useState<string[]>([]),
    [cancelSelection, setCancelSelection] = useState<string[]>([]),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(""),
    [query, setQuery] = useState(""),
    [confirmCancel, setConfirmCancel] = useState(false),
    [loading, setLoading] = useState(true);
  const isAdmin = user?.role === "ADMIN";
  const closeCancel = useCallback(() => setConfirmCancel(false), []);
  const load = useCallback(async () => {
    if (!isAdmin) {
      setLoading(false);
      return;
    }
    try {
      const [s, o, b] = await Promise.all([
        api("/admin/stats"),
        api<Operation[]>("/admin/operations"),
        api<Booking[]>("/admin/bookings"),
      ]);
      setStats(s);
      setOperations(o);
      setBookings(b);
      setError("");
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setLoading(false);
    }
  }, [isAdmin]);
  useEffect(() => {
    load();
    const t = setInterval(load, 10000);
    return () => clearInterval(t);
  }, [load, refresh]);
  async function openPreview(op: Operation) {
    setBusy(true);
    setError("");
    try {
      const p = await api<Preview>(`/admin/operations/${op.id}/preview`);
      setPreview(p);
      setSelection(p.items.filter((i) => i.eligible).map((i) => i.bookingId));
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }
  async function restore() {
    if (!preview) return;
    setBusy(true);
    setError("");
    try {
      const result = await api(
        `/admin/operations/${preview.operation.id}/restore`,
        "POST",
        { bookingIds: selection },
      );
      notify(
        `${result.restored} bookings restored. Other reservations are preserved.`,
      );
      await openPreview(preview.operation);
      await load();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }
  async function bulkCancel() {
    setBusy(true);
    setError("");
    try {
      const result = await api("/admin/cancellations", "POST", {
        bookingIds: cancelSelection,
      });
      setConfirmCancel(false);
      setCancelSelection([]);
      notify(
        `${result.count} bookings cancelled. You can preview recovery in the timeline.`,
      );
      setTab("timeline");
      await load();
    } catch (e) {
      setError((e as Error).message);
      setConfirmCancel(false);
    } finally {
      setBusy(false);
    }
  }
  const eligible = preview?.items.filter((i) => i.eligible).length || 0,
    conflicts =
      preview?.items.filter((i) => !i.eligible && !i.recovered).length || 0;
  return (
    <>
      <div className="page-heading">
        <div>
          <div className="small-greeting">
            <History size={17} />A way forward. And a way back.
          </div>
          <h1>
            Recovery studio
            <span className="studio-dot" />
          </h1>
          <p>Fix the mistake. Keep everything that happened after.</p>
        </div>
        <span className="operator-label">
          <ShieldCheck size={16} />
          Operator workspace
        </span>
      </div>
      {!isAdmin ? (
        <div className="operator-gate">
          <div className="gate-illustration">
            <RotateCcw size={50} />
            <span>
              <LockKeyhole size={22} />
            </span>
          </div>
          <h2>Some mistakes deserve a second chance.</h2>
          <p>
            Preview cancelled bookings, spot conflicting changes, and restore
            the seats that are safe to recover.
          </p>
          <div className="gate-features">
            <span>
              <Check size={17} />
              Preview before recovery
            </span>
            <span>
              <Check size={17} />
              Protect later bookings
            </span>
            <span>
              <Check size={17} />
              Keep a full history
            </span>
          </div>
          <button className="button primary" onClick={onLogin}>
            {user ? "Switch to an operator account" : "Sign in as an operator"}
            <ArrowRight size={17} />
          </button>
          <small>Use the Operator demo option in the sign-in window.</small>
        </div>
      ) : (
        <>
          {error && (
            <p className="inline-error" role="alert">
              {error}
            </p>
          )}
          {loading ? (
            <div className="loading-state">
              <LoaderCircle className="spin" />
            </div>
          ) : (
            <>
              <div className="stat-grid">
                <div>
                  <span>
                    <Ticket size={16} />
                    Confirmed seats
                  </span>
                  <strong>
                    {stats?.sold ?? "—"}
                    <small>/ {stats?.capacity ?? "—"}</small>
                  </strong>
                  <div className="stat-meter">
                    <span
                      style={{
                        width: `${stats ? (stats.sold / stats.capacity) * 100 : 0}%`,
                      }}
                    />
                  </div>
                </div>
                <div>
                  <span>
                    <Clock3 size={16} />
                    Active holds
                  </span>
                  <strong>{stats?.held ?? "—"}</strong>
                  <small>Released automatically after 5 minutes</small>
                </div>
                <div>
                  <span>
                    <LayoutGrid size={16} />
                    Available seats
                  </span>
                  <strong>{stats?.available ?? "—"}</strong>
                  <small>Across {stats?.event_count ?? "—"} experiences</small>
                </div>
                <div>
                  <span>
                    <RotateCcw size={16} />
                    Cancellation operations
                  </span>
                  <strong>{stats?.incidents ?? "—"}</strong>
                  <small>With bookings still awaiting recovery</small>
                </div>
              </div>
              <SurgeMonitor />
              <div className="studio-tabs">
                <div className="filter-tabs">
                  <button
                    className={tab === "timeline" ? "selected" : ""}
                    onClick={() => setTab("timeline")}
                  >
                    <History size={16} />
                    Operation timeline
                  </button>
                  <button
                    className={tab === "bookings" ? "selected" : ""}
                    onClick={() => setTab("bookings")}
                  >
                    <Users size={16} />
                    Manage bookings
                  </button>
                </div>
                <span className="live-badge">
                  <span className="live-dot" />
                  Connected to booking history
                </span>
              </div>
              {tab === "timeline" ? (
                <div className="recovery-layout">
                  <section className="timeline-panel">
                    <div className="panel-heading">
                      <div>
                        <h2>The story so far</h2>
                        <p>Every recovery leaves a record.</p>
                      </div>
                      <span className="count-badge">{operations.length}</span>
                    </div>
                    {operations.length === 0 ? (
                      <div className="empty-state">
                        <History />
                        <h3>No operations yet</h3>
                        <p>Cancelled bookings will appear here.</p>
                      </div>
                    ) : (
                      <div className="operation-list">
                        {operations.map((op) => (
                          <button
                            className={`operation ${preview?.operation.id === op.id ? "operation-selected" : ""}`}
                            key={op.id}
                            disabled={op.kind !== "CANCELLED" || busy}
                            onClick={() => openPreview(op)}
                          >
                            <span
                              className={`operation-icon ${op.kind === "RESTORED" ? "restored" : "cancelled"}`}
                            >
                              {op.kind === "RESTORED" ? (
                                <ArrowDownLeft size={19} />
                              ) : (
                                <RotateCcw size={18} />
                              )}
                            </span>
                            <div>
                              <div className="operation-label">
                                <strong>{op.detail}</strong>
                                <span>{time(op.created_at)}</span>
                              </div>
                              <p>
                                {op.actor} · {date(op.created_at, true)}
                              </p>
                              <span className="operation-id">
                                #{op.id.slice(0, 8)}
                                {op.kind === "CANCELLED" && (
                                  <span>
                                    {Number(op.restored) > 0
                                      ? `${op.restored} of ${op.affected} restored`
                                      : "Preview recovery"}
                                    <ChevronRight size={12} />
                                  </span>
                                )}
                              </span>
                            </div>
                          </button>
                        ))}
                      </div>
                    )}
                    <div className="timeline-note">
                      <ShieldCheck size={17} />
                      <span>
                        Recovery always checks the latest booking state.
                      </span>
                    </div>
                  </section>
                  <section className="preview-panel">
                    {!preview ? (
                      <div className="preview-empty">
                        <div className="preview-art">
                          <History size={39} />
                          <span>
                            <Check size={16} />
                          </span>
                        </div>
                        <h2>A careful way back.</h2>
                        <p>
                          Select a cancellation from the timeline to see what
                          can be safely restored.
                        </p>
                        <div>
                          <span>
                            <Check size={15} />
                            See the affected bookings
                          </span>
                          <span>
                            <Check size={15} />
                            Catch subsequent changes
                          </span>
                          <span>
                            <Check size={15} />
                            Choose what to restore
                          </span>
                        </div>
                      </div>
                    ) : (
                      <>
                        <div className="panel-heading">
                          <div>
                            <span className="preview-label">
                              Recovery preview
                            </span>
                            <h2>{preview.operation.detail}</h2>
                            <p>Operation #{preview.operation.id.slice(0, 8)}</p>
                          </div>
                          <button
                            className="icon-button"
                            aria-label="Close preview"
                            onClick={() => setPreview(null)}
                          >
                            <X size={18} />
                          </button>
                        </div>
                        <div className="preview-summary">
                          <span>
                            <CheckCheck size={18} />
                            <strong>{eligible}</strong> ready to restore
                          </span>
                          <span className={conflicts ? "conflict-text" : ""}>
                            <TriangleAlert size={17} />
                            <strong>{conflicts}</strong>{" "}
                            {conflicts === 1 ? "conflict" : "conflicts"}
                          </span>
                        </div>
                        <div className="preview-items">
                          {preview.items.map((item) => (
                            <label
                              className={`preview-item ${!item.eligible ? "blocked" : ""}`}
                              key={item.bookingId}
                            >
                              <input
                                type="checkbox"
                                disabled={!item.eligible || busy}
                                checked={selection.includes(item.bookingId)}
                                onChange={() =>
                                  setSelection(
                                    selection.includes(item.bookingId)
                                      ? selection.filter(
                                          (x) => x !== item.bookingId,
                                        )
                                      : [...selection, item.bookingId],
                                  )
                                }
                              />
                              <div>
                                <div className="preview-item-top">
                                  <strong>{item.customer}</strong>
                                  <span
                                    className={`status ${item.eligible ? "confirmed" : item.recovered ? "restored" : "conflict"}`}
                                  >
                                    {item.eligible
                                      ? "Ready"
                                      : item.recovered
                                        ? "Restored"
                                        : "Conflict"}
                                  </span>
                                </div>
                                <p>
                                  {item.event} · Seats {item.seats.join(", ")}
                                </p>
                                <small>{item.reason}</small>
                              </div>
                            </label>
                          ))}
                        </div>
                        <div className="preview-footer">
                          <div className="info-banner">
                            <ShieldCheck size={19} />
                            <span>
                              Conflicting bookings stay untouched. All selected
                              seats are checked again before recovery.
                            </span>
                          </div>
                          <button
                            className="button primary full"
                            disabled={!selection.length || busy}
                            onClick={restore}
                          >
                            {busy ? (
                              <LoaderCircle size={17} className="spin" />
                            ) : (
                              <RotateCcw size={17} />
                            )}
                            Restore {selection.length}{" "}
                            {selection.length === 1 ? "booking" : "bookings"}
                            <ArrowRight size={17} />
                          </button>
                          <span className="micro-copy">
                            Recovery restores bookings only. No refunds or
                            charges are processed.
                          </span>
                        </div>
                      </>
                    )}
                  </section>
                </div>
              ) : (
                <section className="manage-panel">
                  <div className="manage-tools">
                    <div>
                      <h2>Manage bookings</h2>
                      <p>
                        Cancel selected bookings in a single, recoverable
                        operation.
                      </p>
                    </div>
                    <div className="search-field">
                      <Search size={16} />
                      <input
                        aria-label="Search bookings"
                        placeholder="Search name or reference"
                        value={query}
                        onChange={(e) => setQuery(e.target.value)}
                      />
                    </div>
                    <button
                      className="button danger"
                      disabled={!cancelSelection.length}
                      onClick={() => setConfirmCancel(true)}
                    >
                      Cancel selected ({cancelSelection.length})
                    </button>
                  </div>
                  <div className="table-scroll">
                    <table>
                      <thead>
                        <tr>
                          <th>
                            <span className="sr-only">Select</span>
                          </th>
                          <th>Booking / customer</th>
                          <th>Experience</th>
                          <th>Seats</th>
                          <th>Status</th>
                          <th>Total</th>
                        </tr>
                      </thead>
                      <tbody>
                        {bookings
                          .filter((b) =>
                            (b.id + " " + b.customer + " " + b.title)
                              .toLowerCase()
                              .includes(query.toLowerCase()),
                          )
                          .map((b) => (
                            <tr key={b.id}>
                              <td>
                                <input
                                  aria-label={`Select booking ${b.id.slice(0, 8)}`}
                                  type="checkbox"
                                  disabled={
                                    !["HELD", "CONFIRMED"].includes(b.status)
                                  }
                                  checked={cancelSelection.includes(b.id)}
                                  onChange={() =>
                                    setCancelSelection(
                                      cancelSelection.includes(b.id)
                                        ? cancelSelection.filter(
                                            (id) => id !== b.id,
                                          )
                                        : [...cancelSelection, b.id],
                                    )
                                  }
                                />
                              </td>
                              <td>
                                <strong>{b.customer}</strong>
                                <small>#{b.id.slice(0, 8)}</small>
                              </td>
                              <td>{b.title}</td>
                              <td>{b.seat_labels}</td>
                              <td>
                                <span
                                  className={`status ${b.status.toLowerCase()}`}
                                >
                                  {b.status.toLowerCase()}
                                </span>
                              </td>
                              <td>{money(b.total_cents, b.currency)}</td>
                            </tr>
                          ))}
                      </tbody>
                    </table>
                  </div>
                </section>
              )}
            </>
          )}
        </>
      )}
      {confirmCancel && (
        <Modal
          title={`Cancel ${cancelSelection.length} bookings?`}
          onClose={closeCancel}
        >
          <p className="muted">
            This releases all seats belonging to the selected bookings. The
            cancellation will appear in the timeline, where you can preview a
            recovery.
          </p>
          <div className="info-banner">
            <TriangleAlert size={19} />
            <span>
              If someone reserves a released seat, the original booking cannot
              be safely restored.
            </span>
          </div>
          <button
            className="button danger full"
            disabled={busy}
            onClick={bulkCancel}
          >
            {busy ? <LoaderCircle size={17} className="spin" /> : null}Cancel{" "}
            {cancelSelection.length} bookings
          </button>
          <button className="text-button full" onClick={closeCancel}>
            Keep bookings
          </button>
        </Modal>
      )}
    </>
  );
}
createRoot(document.getElementById("root")!).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>,
);
