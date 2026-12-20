import React, { useEffect, useId, useRef } from "react";
import {
  Armchair,
  AudioLines,
  Bookmark,
  CalendarDays,
  Check,
  ChevronRight,
  Cpu,
  Grid2X2,
  MapPin,
  Monitor,
  Package,
  Search,
  X,
} from "lucide-react";
import {
  categories,
  statusNames,
  formatDay,
  formatTime,
  resourceFor,
} from "./data.js";

export const categoryIcons = {
  SPACES: Armchair,
  AUDIO: AudioLines,
  DISPLAYS: Monitor,
  TESTING_HARDWARE: Cpu,
  OTHER: Package,
};
export function Badge({ status }) {
  return (
    <span className={"badge " + status.toLowerCase()}>
      <i />
      {statusNames[status] || status}
    </span>
  );
}
export function Brand() {
  return (
    <span className="brand">
      <img src="/deskdrop.svg" alt="" />
      DeskDrop<span className="brand-period">.</span>
    </span>
  );
}
export function Modal({
  title,
  children,
  onClose,
  wide = false,
  className = "",
}) {
  const ref = useRef(null),
    heading = useId(),
    closeRef = useRef(onClose);
  closeRef.current = onClose;
  useEffect(() => {
    const dialog = ref.current,
      previous = document.activeElement;
    dialog.showModal();
    const before = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      dialog.close();
      document.body.style.overflow = before;
      previous?.focus?.();
    };
  }, []);
  return (
    <dialog
      ref={ref}
      className={"modal " + (wide ? "wide " : "") + className}
      aria-labelledby={heading}
      onCancel={(e) => {
        e.preventDefault();
        closeRef.current();
      }}
      onClick={(e) => {
        if (e.target === ref.current) {
          const r = ref.current.getBoundingClientRect();
          if (
            e.clientY < r.top ||
            e.clientY > r.bottom ||
            e.clientX < r.left ||
            e.clientX > r.right
          )
            closeRef.current();
        }
      }}
    >
      <div className="modal-heading">
        <h2 id={heading}>{title}</h2>
        <button
          className="icon-button"
          onClick={onClose}
          aria-label="Close dialog"
        >
          <X size={19} />
        </button>
      </div>
      {children}
    </dialog>
  );
}
export function Empty({ title, children, icon: Icon = Search, action }) {
  return (
    <div className="empty">
      <Icon size={26} />
      <h3>{title}</h3>
      {children && <p>{children}</p>}
      {action}
    </div>
  );
}
export function ResourceImage({ resource, ...props }) {
  const fallback = {
    SPACES: "conference",
    AUDIO: "headphones",
    DISPLAYS: "screen",
    TESTING_HARDWARE: "office",
    OTHER: "studio",
  };
  const src =
    resource.image ||
    "/images/" + (fallback[resource.category] || "studio") + ".webp";
  return (
    <img
      src={src}
      alt=""
      onError={(e) => {
        e.currentTarget.onerror = null;
        const path =
          "/images/" + (fallback[resource.category] || "studio") + ".webp";
        if (!e.currentTarget.src.endsWith(path)) e.currentTarget.src = path;
      }}
      {...props}
    />
  );
}
export function ResourceCard({ r, onOpen, saved, onSave }) {
  const Icon = categoryIcons[r.category] || Package;
  return (
    <article className="resource-card">
      <button
        className="resource-open"
        onClick={() => onOpen(r)}
        aria-label={"View " + r.name}
      >
        <div className="resource-photo">
          <ResourceImage resource={r} />
          <Badge status={r.status} />
        </div>
        <div className="card-body">
          <span className="category">
            <Icon size={14} />
            {categories[r.category] || "Other"}
          </span>
          <h3>{r.name}</h3>
          <span className="location">
            <MapPin size={14} />
            {r.location}
          </span>
        </div>
      </button>
      <button
        className={"save-button " + (saved ? "is-saved" : "")}
        aria-label={(saved ? "Unsave " : "Save ") + r.name}
        aria-pressed={saved}
        onClick={() => onSave(r._id)}
      >
        <Bookmark size={16} fill={saved ? "currentColor" : "none"} />
      </button>
    </article>
  );
}
export function CategoryTabs({ value, onChange, resources }) {
  const items = [
    ["ALL", "All resources", Grid2X2],
    ...Object.entries(categories)
      .filter(([c]) => resources.some((r) => r.category === c))
      .map(([c, label]) => [c, label, categoryIcons[c]]),
  ];
  return (
    <div className="tabs" aria-label="Resource categories">
      {items.map(([id, label, Icon]) => (
        <button
          key={id}
          onClick={() => onChange(id)}
          aria-pressed={value === id}
          className={value === id ? "selected" : ""}
        >
          <Icon size={15} />
          {label}
        </button>
      ))}
    </div>
  );
}
export function BookingRow({ b, resources, onOpen }) {
  const r = resourceFor(b, resources);
  return (
    <button className="booking-row" onClick={() => onOpen(b)}>
      <div className="date-tile">
        <small>
          {new Date(b.startTime).toLocaleDateString("en-US", {
            month: "short",
          })}
        </small>
        <strong>{new Date(b.startTime).getDate()}</strong>
      </div>
      <span className="row-info">
        <b>{r.name}</b>
        <span>{b.purpose}</span>
      </span>
      <span className="row-time">
        {formatDay(b.startTime)}
        <small>
          {formatTime(b.startTime)} – {formatTime(b.endTime)}
        </small>
      </span>
      <Badge status={b.status} />
      <ChevronRight size={16} />
    </button>
  );
}
export function CalendarStamp({ value }) {
  return (
    <div className="calendar-stamp" aria-hidden="true">
      <span>
        {new Date(value).toLocaleDateString("en-US", { month: "short" })}
      </span>
      <strong>{new Date(value).getDate()}</strong>
    </div>
  );
}
export function Alerts({ notifications, readAll }) {
  return (
    <>
      <div className="section-title">
        <h2>Recent activity</h2>
        {notifications.some((n) => !n.isRead) && (
          <button className="text-btn" onClick={readAll}>
            <Check size={16} />
            Mark all as read
          </button>
        )}
      </div>
      {notifications.length ? (
        <div className="rows">
          {notifications.map((n) => (
            <div
              className={"notice " + (!n.isRead ? "unread" : "")}
              key={n._id}
            >
              <span className="notice-icon">
                <CalendarDays size={20} />
              </span>
              <div>
                <b>{n.title}</b>
                <p>{n.message}</p>
                <small>
                  {formatDay(n.createdAt)} · {formatTime(n.createdAt)}
                </small>
              </div>
            </div>
          ))}
        </div>
      ) : (
        <Empty title="You're all caught up">
          Booking updates will appear here.
        </Empty>
      )}
    </>
  );
}
