import React, { useEffect, useState } from "react";
import {
  Armchair,
  Bookmark,
  CalendarDays,
  ChevronRight,
  Clock3,
  Grid2X2,
  MapPin,
  Plus,
  Search,
} from "lucide-react";
import { apiBase, createClient } from "./api.js";
import {
  categories,
  formatDay,
  formatTime,
  localDate,
  resourceFor,
  windowError,
} from "./data.js";
import {
  Badge,
  Brand,
  Empty,
  Modal,
  ResourceImage,
  categoryIcons,
} from "./ui.jsx";

export function ReserveDialog({ r, onClose, reserve, success }) {
  const first = new Date(Math.ceil((Date.now() + 60000) / 1800000) * 1800000);
  if (first.getHours() >= 22 || first.getHours() < 8) {
    if (first.getHours() >= 22) first.setDate(first.getDate() + 1);
    first.setHours(9, 0, 0, 0);
  }
  const time = (d) =>
    String(d.getHours()).padStart(2, "0") +
    ":" +
    String(d.getMinutes()).padStart(2, "0");
  const [date, setDate] = useState(localDate(first)),
    [start, setStart] = useState(time(first)),
    [end, setEnd] = useState(time(new Date(+first + 3600000)));
  const [purpose, setPurpose] = useState(""),
    [busy, setBusy] = useState(false),
    [err, setErr] = useState("");
  async function submit(e) {
    e.preventDefault();
    const from = new Date(date + "T" + start),
      to = new Date(date + "T" + end),
      problem = windowError(from, to);
    if (problem || !purpose.trim()) {
      setErr(problem || "Add a short purpose for your booking.");
      return;
    }
    setBusy(true);
    setErr("");
    try {
      await reserve(r, {
        resourceId: r._id,
        startTime: from.toISOString(),
        endTime: to.toISOString(),
        purpose: purpose.trim(),
      });
      success("Booking confirmed");
    } catch (e) {
      setErr(e.message);
      setBusy(false);
    }
  }
  const Category = categoryIcons[r.category] || Armchair;
  return (
    <Modal title="Resource details" onClose={() => !busy && onClose()}>
      <div className="detail-photo">
        <ResourceImage resource={r} />
        <Badge status={r.status} />
      </div>
      <div className="detail-body">
        <span className="category">
          <Category size={15} />
          {categories[r.category] || "Other"}
        </span>
        <h3 className="display-title">{r.name}</h3>
        <div className="location">
          <MapPin size={15} />
          {r.location}
        </div>
        <p>{r.description}</p>
        {Object.values(r.specifications || {}).length > 0 && (
          <div className="specs">
            {Object.entries(r.specifications).map(([k, v]) => (
              <span key={k}>
                <b>{k}</b> {v}
              </span>
            ))}
          </div>
        )}
        {r.status === "MAINTENANCE" ? (
          <p className="inline-note">
            Reservations will reopen after maintenance.
          </p>
        ) : (
          <form onSubmit={submit}>
            <h4>Reserve this resource</h4>
            <div className="time-fields">
              <label>
                Date
                <input
                  required
                  type="date"
                  value={date}
                  onChange={(e) => setDate(e.target.value)}
                  min={localDate()}
                  max={localDate(Date.now() + 7 * 86400000)}
                />
              </label>
              <label>
                Start time
                <input
                  required
                  type="time"
                  value={start}
                  onChange={(e) => setStart(e.target.value)}
                />
              </label>
              <label>
                End time
                <input
                  required
                  type="time"
                  value={end}
                  onChange={(e) => setEnd(e.target.value)}
                />
              </label>
            </div>
            <label>
              Purpose
              <input
                required
                maxLength="300"
                value={purpose}
                onChange={(e) => setPurpose(e.target.value)}
                placeholder="What are you booking this for?"
              />
            </label>
            {err && (
              <p role="alert" className="error">
                {err}
              </p>
            )}
            <button className="primary full" disabled={busy}>
              <CalendarDays size={17} />
              {busy ? "Checking availability…" : "Confirm booking"}
            </button>
          </form>
        )}
      </div>
    </Modal>
  );
}
export function BookingDialog({ b, resources, transition, onClose, success }) {
  const r = resourceFor(b, resources),
    [confirm, setConfirm] = useState(false),
    [busy, setBusy] = useState(false),
    [err, setErr] = useState("");
  const now = Date.now(),
    canCheckIn =
      now >= Date.parse(b.startTime) - 300000 && now <= Date.parse(b.endTime);
  async function act(action) {
    setBusy(true);
    setErr("");
    try {
      await transition(b, action);
      success(
        {
          cancel: "Booking cancelled",
          "check-in": "Checked in",
          "check-out": "Checked out",
        }[action],
      );
    } catch (e) {
      setBusy(false);
      setErr(e.message);
    }
  }
  return (
    <Modal title="Booking details" onClose={() => !busy && onClose()}>
      <div className="detail-body">
        <Badge status={b.status} />
        <h3 className="display-title">{r.name}</h3>
        <p>{b.purpose}</p>
        <dl className="details-list">
          <div>
            <dt>
              <CalendarDays size={17} />
              Date
            </dt>
            <dd>{formatDay(b.startTime)}</dd>
          </div>
          <div>
            <dt>
              <Clock3 size={17} />
              Time
            </dt>
            <dd>
              {formatTime(b.startTime)} –{" "}
              {localDate(b.startTime) !== localDate(b.endTime)
                ? formatDay(b.endTime) + " "
                : ""}
              {formatTime(b.endTime)}
            </dd>
          </div>
          <div>
            <dt>
              <MapPin size={17} />
              Location
            </dt>
            <dd>{r.location}</dd>
          </div>
        </dl>
        {b.status === "CONFIRMED" &&
          !canCheckIn &&
          Date.parse(b.startTime) > now && (
            <p className="hint">
              Check-in opens five minutes before your booking starts.
            </p>
          )}
        {confirm && <p>Cancel this reservation and release its time slot?</p>}
        {err && (
          <p role="alert" className="error">
            {err}
          </p>
        )}
        <div className="button-row">
          {b.status === "CONFIRMED" &&
            (confirm ? (
              <>
                <button
                  className="secondary"
                  disabled={busy}
                  onClick={() => setConfirm(false)}
                >
                  Keep booking
                </button>
                <button
                  className="primary"
                  disabled={busy}
                  onClick={() => act("cancel")}
                >
                  Confirm cancellation
                </button>
              </>
            ) : (
              <>
                <button
                  className="secondary"
                  disabled={busy}
                  onClick={() => setConfirm(true)}
                >
                  Cancel booking
                </button>
                {canCheckIn && (
                  <button
                    className="primary"
                    disabled={busy}
                    onClick={() => act("check-in")}
                  >
                    Check in
                  </button>
                )}
              </>
            ))}
          {b.status === "ACTIVE" && (
            <button
              className="primary"
              disabled={busy}
              onClick={() => act("check-out")}
            >
              Check out
            </button>
          )}
        </div>
      </div>
    </Modal>
  );
}
export function SearchDialog({ resources, onClose, openResource, navigate }) {
  const [term, setTerm] = useState(""),
    [selected, setSelected] = useState(0);
  const t = term.toLowerCase().trim(),
    pages = [
      ["Overview", "overview", Grid2X2],
      ["Resource directory", "resources", Armchair],
      ["My bookings", "bookings", CalendarDays],
      ["Saved resources", "saved", Bookmark],
    ];
  const results = [
    ...resources
      .filter((r) =>
        (r.name + " " + r.location + " " + (categories[r.category] || ""))
          .toLowerCase()
          .includes(t),
      )
      .map((r) => ({
        key: r._id,
        title: r.name,
        sub: r.location,
        image: r,
        run: () => openResource(r),
      })),
    ...pages
      .filter(([name]) => name.toLowerCase().includes(t))
      .map(([name, id, icon]) => ({
        key: id,
        title: name,
        sub: "Workspace page",
        icon,
        run: () => {
          onClose();
          navigate(id);
        },
      })),
  ];
  function key(e) {
    if (!results.length) return;
    if (e.key === "ArrowDown" || e.key === "ArrowUp") {
      e.preventDefault();
      setSelected(
        (selected + (e.key === "ArrowDown" ? 1 : -1) + results.length) %
          results.length,
      );
    } else if (e.key === "Enter") {
      e.preventDefault();
      results[selected]?.run();
    }
  }
  useEffect(() => {
    document
      .getElementById("result-" + selected)
      ?.scrollIntoView({ block: "nearest" });
  }, [selected]);
  return (
    <Modal title="Search workspace" onClose={onClose}>
      <div className="search-input command">
        <Search size={19} />
        <input
          autoFocus
          placeholder="Search resources and pages…"
          aria-label="Search resources and pages"
          value={term}
          onKeyDown={key}
          onChange={(e) => {
            setTerm(e.target.value);
            setSelected(0);
          }}
        />
      </div>
      <div className="search-results">
        {results.map((x, i) => (
          <button
            key={x.key}
            id={"result-" + i}
            className={"search-result " + (selected === i ? "highlight" : "")}
            onClick={x.run}
          >
            {x.image ? (
              <ResourceImage resource={x.image} />
            ) : (
              <span className="result-icon">
                <x.icon size={18} />
              </span>
            )}
            <span>
              <b>{x.title}</b>
              <small>{x.sub}</small>
            </span>
            <ChevronRight size={16} />
          </button>
        ))}
        {!results.length && (
          <Empty title="No results">Try a resource name or location.</Empty>
        )}
      </div>
    </Modal>
  );
}
export function AddDialog({ addResource, onClose, success }) {
  const [err, setErr] = useState(""),
    [busy, setBusy] = useState(false);
  async function submit(e) {
    e.preventDefault();
    const body = Object.fromEntries(new FormData(e.currentTarget));
    setBusy(true);
    try {
      await addResource(body);
      success("Resource added");
    } catch (e) {
      setErr(e.message);
      setBusy(false);
    }
  }
  return (
    <Modal title="Add a resource" onClose={() => !busy && onClose()}>
      <form className="detail-body" onSubmit={submit}>
        <label>
          Resource name
          <input name="name" required maxLength="100" />
        </label>
        <label>
          Category
          <select name="category">
            {Object.entries(categories).map(([k, v]) => (
              <option key={k} value={k}>
                {v}
              </option>
            ))}
          </select>
        </label>
        <label>
          Location
          <input name="location" required />
        </label>
        <label>
          Description
          <textarea name="description" required />
        </label>
        {err && (
          <p className="error" role="alert">
            {err}
          </p>
        )}
        <button className="primary full" disabled={busy}>
          <Plus size={16} />
          Add resource
        </button>
      </form>
    </Modal>
  );
}
export function AuthScreen({ onLogin }) {
  const [register, setRegister] = useState(false),
    [busy, setBusy] = useState(false),
    [err, setErr] = useState("");
  async function submit(e) {
    e.preventDefault();
    const body = Object.fromEntries(new FormData(e.currentTarget));
    setBusy(true);
    setErr("");
    try {
      const data = await createClient(apiBase)(
        "/auth/" + (register ? "register" : "login"),
        "POST",
        body,
      );
      onLogin(data);
    } catch (e) {
      setErr(e.message);
    } finally {
      setBusy(false);
    }
  }
  return (
    <main className="auth-page">
      <div className="auth-intro">
        <Brand />
        <h1>
          Find your
          <br />
          <em>workspace.</em>
        </h1>
        <img src="/images/workstation.webp" alt="Illustrated workspace" />
      </div>
      <div className="auth-form">
        <h2>{register ? "Create your workspace" : "Welcome back"}</h2>
        <p>
          {register
            ? "Set up a DeskDrop account and organization."
            : "Sign in to your DeskDrop workspace."}
        </p>
        <form key={register ? "register" : "login"} onSubmit={submit}>
          {register && (
            <>
              <label>
                Your name
                <input name="name" required autoComplete="name" />
              </label>
              <label>
                Workspace name
                <input
                  name="organizationName"
                  required
                  autoComplete="organization"
                />
              </label>
            </>
          )}
          <label>
            Email
            <input name="email" type="email" autoComplete="email" required />
          </label>
          <label>
            Password
            <input
              type="password"
              name="password"
              autoComplete={register ? "new-password" : "current-password"}
              required
            />
          </label>
          {err && (
            <p className="error" role="alert">
              {err}
            </p>
          )}
          <button className="primary full" disabled={busy}>
            {busy ? "Working…" : register ? "Create account" : "Sign in"}
          </button>
        </form>
        <button
          className="text-btn"
          onClick={() => {
            setRegister(!register);
            setErr("");
          }}
        >
          {register ? "Sign in to an existing account" : "Create a workspace"}
        </button>
      </div>
    </main>
  );
}
