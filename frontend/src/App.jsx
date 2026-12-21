import React, { useCallback, useEffect, useRef, useState } from "react";
import {
  Bell,
  ChartNoAxesColumn,
  MailPlus,
  Shield,
  Bookmark,
  Building2,
  CalendarCheck,
  CalendarDays,
  Check,
  CheckCircle2,
  ChevronRight,
  ChevronsUpDown,
  Compass,
  HelpCircle,
  Layers3,
  LayoutGrid,
  LogOut,
  Menu,
  PanelLeft,
  Plus,
  Search,
  SlidersHorizontal,
  Users,
  X,
} from "lucide-react";
import { apiBase } from "./api.js";
import {
  categories,
  formatDay,
  formatTime,
  isUpcoming,
  resourceFor,
} from "./data.js";
import {
  AddDialog,
  AuthScreen,
  BookingDialog,
  ReserveDialog,
  SearchDialog,
} from "./dialogs.jsx";
import {
  Alerts,
  Badge,
  BookingRow,
  Brand,
  CalendarStamp,
  CategoryTabs,
  Empty,
  Modal,
  ResourceCard,
} from "./ui.jsx";
import { AcceptInvitation, BookingAnalytics, PlatformAdmin, WorkspaceInvitations } from "./AdminPages.jsx";
import { WorkspaceMembers } from "./WorkspaceMembers.jsx";
import { getSession, keepSession, useWorkspace } from "./workspace.js";

const pages = {
  overview: "Overview",
  resources: "Resource directory",
  bookings: "My bookings",
  saved: "Saved resources",
  notifications: "Notifications",
  members: "Manage members",
  analytics: "Booking analytics",
  invitations: "Invitations",
  platform: "Platform admin",
};
const navIcons = {
  overview: LayoutGrid,
  resources: Layers3,
  bookings: CalendarDays,
  saved: Bookmark,
  notifications: Bell,
  members: Users,
  analytics: ChartNoAxesColumn,
  invitations: MailPlus,
  platform: Shield,
};
const getPage = () =>
  Object.hasOwn(pages, location.hash.slice(1))
    ? location.hash.slice(1)
    : "overview";
const initials = (name) =>
  name
    .trim()
    .split(/\s+/)
    .slice(0, 2)
    .map((x) => x[0])
    .join("")
    .toUpperCase();
export default function App() {
  const [session, setSession] = useState(getSession);
  const changeSession = useCallback((value) => {
    keepSession(value);
    setSession(value);
  }, []);
  const expire = useCallback(() => changeSession(null), [changeSession]);
  if (apiBase && location.pathname === "/invitations/accept")
    return <AcceptInvitation onAccept={changeSession} />;
  if (apiBase && !session) return <AuthScreen onLogin={changeSession} />;
  return (
    <Workspace
      key={session?.user?._id + "-" + session?.activeOrganization?._id}
      session={session}
      changeSession={changeSession}
      expire={expire}
    />
  );
}
function Workspace({ session, changeSession, expire }) {
  const w = useWorkspace(session, expire);
  const [page, setPage] = useState(getPage),
    [category, setCategory] = useState("ALL"),
    [term, setTerm] = useState(""),
    [status, setStatus] = useState("ALL"),
    [period, setPeriod] = useState("Upcoming");
  const [filters, setFilters] = useState(false),
    [modal, setModal] = useState(null),
    [menu, setMenu] = useState(false),
    [toast, setToast] = useState("");
  const [workspaceChoices, setWorkspaceChoices] = useState(null);
  const [workspaceChoicesError, setWorkspaceChoicesError] = useState("");
  const filterRef = useRef(null),
    timer = useRef(null);
  const close = () => setModal(null);
  const go = (p) => {
    if (getPage() !== p) location.hash = p;
    setMenu(false);
    setFilters(false);
    setCategory("ALL");
    setTerm("");
    setStatus("ALL");
    setPeriod("Upcoming");
    setPage(p);
    window.scrollTo(0, 0);
  };
  useEffect(() => {
    const route = () => {
      setPage(getPage());
      setModal(null);
      setMenu(false);
      setFilters(false);
      window.scrollTo(0, 0);
    };
    const key = (e) => {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        if (
          !document.querySelector("dialog[open]") ||
          document.querySelector(".command")
        )
          setModal((m) => (m?.kind === "search" ? null : { kind: "search" }));
      }
      if (e.key === "Escape") {
        setMenu(false);
        setFilters(false);
      }
    };
    window.addEventListener("hashchange", route);
    window.addEventListener("keydown", key);
    return () => {
      window.removeEventListener("hashchange", route);
      window.removeEventListener("keydown", key);
      clearTimeout(timer.current);
    };
  }, []);
  useEffect(() => {
    document.title = pages[page] + " · DeskDrop";
  }, [page]);
  useEffect(() => {
    if (!filters) return;
    const dismiss = (e) => {
      if (!filterRef.current?.contains(e.target)) setFilters(false);
    };
    document.addEventListener("pointerdown", dismiss);
    return () => document.removeEventListener("pointerdown", dismiss);
  }, [filters]);
  const notify = (text) => {
    setToast(text);
    clearTimeout(timer.current);
    timer.current = setTimeout(() => setToast(""), 3300);
  };
  const success = (text) => {
    close();
    notify(text);
  };
  const openResource = (r) => setModal({ kind: "resource", r });
  const openBooking = (b) => setModal({ kind: "booking", b });
  const sorted = [...w.bookings]
    .filter((b) => isUpcoming(b))
    .sort((a, b) => Date.parse(a.startTime) - Date.parse(b.startTime));
  const next = sorted[0],
    upcomingCount = sorted.length,
    unread = w.notifications.filter((n) => !n.isRead).length;
  const admin =
    w.live &&
    (["OWNER", "ADMIN"].includes(w.org.role) || w.user.role === "ADMIN");
  const pool =
    page === "saved"
      ? w.resources.filter((r) => w.saved.includes(r._id))
      : w.resources;
  const matches = pool.filter(
    (r) =>
      (category === "ALL" || r.category === category) &&
      (status === "ALL" || r.status === status) &&
      [r.name, r.location, r.description, categories[r.category]]
        .join(" ")
        .toLowerCase()
        .includes(term.trim().toLowerCase()),
  );
  const overview = page === "overview",
    catalog = overview || page === "resources" || page === "saved";
  const visible = overview ? matches.slice(0, 3) : matches;
  const hour = new Date().getHours(),
    greeting =
      hour < 12
        ? "Good morning"
        : hour < 18
          ? "Good afternoon"
          : "Good evening";
  const sub = {
    overview: "Here’s what’s happening in your workspace today.",
    resources: "Find spaces and equipment in " + w.org.name + ".",
    bookings: "Manage your reservations and check in to your workspace.",
    saved: "Your bookmarked spaces and equipment.",
    notifications: "Updates about your resources and reservations.",
    members: "Manage access to " + w.org.name + ".",
    analytics: "Reservations and resource usage in " + w.org.name + ".",
    invitations: "Invite teammates to " + w.org.name + ".",
    platform: "Monitor and manage DeskDrop workspaces.",
  };
  const bookList =
    period === "Upcoming"
      ? sorted
      : w.bookings
          .filter((b) => !isUpcoming(b))
          .sort((a, b) => Date.parse(b.startTime) - Date.parse(a.startTime));
  async function readAll() {
    try {
      await w.markRead();
      notify("Notifications marked as read");
    } catch (e) {
      notify(e.message);
    }
  }
  function nav(id) {
    const Icon = navIcons[id];
    return (
      <button
        key={id}
        className={"nav-item " + (page === id ? "current" : "")}
        onClick={() => go(id)}
        aria-current={page === id ? "page" : undefined}
      >
        <Icon size={19} />
        <span>{pages[id]}</span>
        {id === "bookings" && upcomingCount > 0 && (
          <small>{upcomingCount}</small>
        )}
        {id === "notifications" && unread > 0 && <i className="unread-dot" />}
      </button>
    );
  }
  return (
    <div className="app-shell">
      <a
        className="skip-link"
        href="#main"
        onClick={(e) => {
          e.preventDefault();
          document.getElementById("main")?.focus();
        }}
      >
        Skip to content
      </a>
      {menu && (
        <button
          className="nav-scrim"
          aria-label="Close navigation"
          onClick={() => setMenu(false)}
        />
      )}
      <aside className={"sidebar " + (menu ? "open" : "")}>
        <div className="side-top">
          <a
            className="home-link"
            href="#overview"
            aria-label="DeskDrop overview"
            onClick={() => go("overview")}
          >
            <Brand />
          </a>
          <button
            className="mobile-close icon-button"
            aria-label="Close navigation"
            onClick={() => setMenu(false)}
          >
            <X size={19} />
          </button>
        </div>
        <button
          className="org-switch"
          onClick={async () => {
            setMenu(false);
            setModal({ kind: "org" });
            setWorkspaceChoices(null);
            setWorkspaceChoicesError("");
            if (!w.live) return;
            try {
              const { organizations } = await w.getAccount();
              setWorkspaceChoices(organizations);
            } catch (error) {
              setWorkspaceChoicesError(error.message);
            }
          }}
        >
          <span className="org-icon">
            <Building2 size={20} />
          </span>
          <span>
            <b>{w.org.name}</b>
            <small>{w.live ? "Workspace" : "Demo workspace"}</small>
          </span>
          <ChevronsUpDown size={15} />
        </button>
        <nav aria-label="Main navigation">
          <div className="nav-caption">Workspace</div>
          {["overview", "resources", "bookings", "saved"].map(nav)}
          <div className="nav-separator" />
          {nav("notifications")}
          {admin && ["members", "analytics", "invitations"].map(nav)}
          {w.live && w.user.role === "ADMIN" && nav("platform")}
        </nav>
        <div className="side-bottom">
          <button
            className="nav-item help-link"
            onClick={() => {
              setMenu(false);
              setModal({ kind: "help" });
            }}
          >
            <HelpCircle size={18} />
            Help &amp; shortcuts
          </button>
          <button
            className="profile"
            onClick={() => {
              setMenu(false);
              setModal({ kind: "profile" });
            }}
          >
            <span className="avatar">{initials(w.user.name)}</span>
            <span>
              <b>{w.user.name}</b>
              <small>
                {w.live ? w.org.role?.toLowerCase() : "Workspace member"}
              </small>
            </span>
            <ChevronsUpDown size={15} />
          </button>
        </div>
      </aside>
      <div className="main-shell">
        <header className="topbar">
          <div className="crumb">
            <button
              className="icon-button menu-toggle"
              onClick={() => setMenu(true)}
              aria-label="Open navigation"
            >
              <Menu size={22} />
            </button>
            <PanelLeft className="crumb-icon" size={17} />
            <span>Workspace</span>
            <ChevronRight size={13} />
            <strong>{pages[page]}</strong>
          </div>
          <div className="top-actions">
            <button
              className="search-launch"
              onClick={() => setModal({ kind: "search" })}
              aria-label="Search workspace"
            >
              <Search size={16} />
              <span>Search workspace…</span>
              <kbd>⌘ K</kbd>
            </button>
            <button
              className="bell-button"
              aria-label={"Notifications, " + unread + " unread"}
              onClick={() => go("notifications")}
            >
              <Bell size={19} />
              {unread > 0 && <i />}
            </button>
          </div>
        </header>
        <main className="content" id="main" tabIndex="-1">
          <div className="page-heading">
            <div>
              <h1>
                {overview
                  ? greeting + ", " + w.user.name.split(" ")[0] + "."
                  : pages[page]}
              </h1>
              <p>{sub[page]}</p>
            </div>
            {overview ? (
              <span className="today-date">
                <CalendarDays size={15} />
                {new Date().toLocaleDateString("en-US", {
                  weekday: "short",
                  month: "short",
                  day: "numeric",
                })}
              </span>
            ) : admin && page === "resources" ? (
              <button
                className="primary"
                onClick={() => setModal({ kind: "add" })}
              >
                <Plus size={16} />
                Add resource
              </button>
            ) : null}
          </div>
          {w.error && (
            <div className="load-error" role="alert">
              {w.error}
              <button className="text-btn" onClick={w.refresh}>
                Retry
              </button>
            </div>
          )}
          {w.loading ? (
            <div className="empty" role="status">
              Loading workspace…
            </div>
          ) : (
            <>
              {overview && (
                <div className="overview-panels">
                  <section className="finder">
                    <div className="hero-art" aria-hidden="true" />
                    <div className="finder-copy">
                      <span className="eyebrow">
                        <Compass size={15} />
                        Workspace finder
                      </span>
                      <h2>
                        Find your
                        <br />
                        <em>workspace.</em>
                      </h2>
                      <button
                        className="hero-button"
                        onClick={() => go("resources")}
                      >
                        <Search size={16} />
                        Browse resources
                      </button>
                    </div>
                  </section>
                  <section className="next-card">
                    <div className="next-top">
                      <span className="eyebrow">
                        <CalendarCheck size={16} />
                        Next booking
                      </span>
                      {next && <Badge status={next.status} />}
                    </div>
                    {next ? (
                      <>
                        <div className="next-resource">
                          <h2>{resourceFor(next, w.resources).name}</h2>
                          <p>{next.purpose}</p>
                        </div>
                        <div className="next-schedule">
                          <CalendarStamp value={next.startTime} />
                          <div>
                            <b>{formatDay(next.startTime)}</b>
                            <span>
                              {formatTime(next.startTime)} –{" "}
                              {formatTime(next.endTime)}
                            </span>
                          </div>
                        </div>
                        <button
                          className="next-link"
                          onClick={() => openBooking(next)}
                        >
                          View booking
                          <ChevronRight size={16} />
                        </button>
                      </>
                    ) : (
                      <div className="next-empty">
                        <CalendarDays size={28} />
                        <b>No upcoming bookings</b>
                        <button
                          className="text-btn"
                          onClick={() => go("resources")}
                        >
                          Find a resource
                        </button>
                      </div>
                    )}
                  </section>
                </div>
              )}
              {catalog && (
                <section
                  className={"directory " + (overview ? "home-directory" : "")}
                  aria-label="Resource directory"
                >
                  <div className="section-title">
                    {overview ? (
                      <h2>Resource directory</h2>
                    ) : (
                      <div className="search-input">
                        <Search size={17} />
                        <input
                          aria-label="Filter resources"
                          placeholder="Search resources…"
                          value={term}
                          onChange={(e) => setTerm(e.target.value)}
                        />
                      </div>
                    )}
                    {overview ? (
                      <button
                        className="text-btn"
                        onClick={() => go("resources")}
                      >
                        View all resources
                        <ChevronRight size={16} />
                      </button>
                    ) : (
                      <span className="count-meta">
                        {matches.length}{" "}
                        {matches.length === 1 ? "resource" : "resources"}
                      </span>
                    )}
                  </div>
                  <div className="catalog-tools">
                    <CategoryTabs
                      resources={pool}
                      value={category}
                      onChange={setCategory}
                    />
                    <div className="filters-wrap" ref={filterRef}>
                      <button
                        className={
                          "filter-button " + (status !== "ALL" ? "active" : "")
                        }
                        aria-label="Filter by resource status"
                        aria-expanded={filters}
                        onClick={() => setFilters(!filters)}
                      >
                        <SlidersHorizontal size={16} />
                        <span>Filters</span>
                        {status !== "ALL" && <i />}
                      </button>
                      {filters && (
                        <div className="filter-pop">
                          <b>Resource status</b>
                          {[
                            ["ALL", "All statuses"],
                            ["AVAILABLE", "Available"],
                            ["IN_USE", "In use"],
                            ["MAINTENANCE", "Maintenance"],
                          ].map(([id, label]) => (
                            <button
                              key={id}
                              aria-pressed={id === status}
                              onClick={() => {
                                setStatus(id);
                                setFilters(false);
                              }}
                            >
                              {label}
                              {status === id && <Check size={15} />}
                            </button>
                          ))}
                        </div>
                      )}
                    </div>
                  </div>
                  {visible.length ? (
                    <div className="card-grid">
                      {visible.map((r) => (
                        <ResourceCard
                          key={r._id}
                          r={r}
                          onOpen={openResource}
                          saved={w.saved.includes(r._id)}
                          onSave={w.toggleSaved}
                        />
                      ))}
                    </div>
                  ) : (
                    <Empty
                      icon={page === "saved" ? Bookmark : Search}
                      title={
                        page === "saved" && !pool.length
                          ? "No saved resources yet"
                          : "No matching resources"
                      }
                    >
                      {page === "saved" && !pool.length
                        ? "Bookmark a resource to find it here."
                        : pool.length
                          ? "Try another category, status, or search term."
                          : "Your workspace catalog is empty."}
                    </Empty>
                  )}
                </section>
              )}
              {overview && (
                <section className="upcoming-section">
                  <div className="section-title">
                    <h2>Upcoming bookings</h2>
                    <button className="text-btn" onClick={() => go("bookings")}>
                      My bookings
                      <ChevronRight size={16} />
                    </button>
                  </div>
                  {sorted.length ? (
                    <div className="rows">
                      {sorted.slice(0, 3).map((b) => (
                        <BookingRow
                          key={b._id}
                          b={b}
                          resources={w.resources}
                          onOpen={openBooking}
                        />
                      ))}
                    </div>
                  ) : (
                    <Empty icon={CalendarDays} title="Your schedule is clear">
                      Reserve a resource to add it to your schedule.
                    </Empty>
                  )}
                </section>
              )}
              {page === "bookings" && (
                <section>
                  <div className="tabs booking-tabs">
                    {["Upcoming", "History"].map((p) => (
                      <button
                        key={p}
                        className={period === p ? "selected" : ""}
                        onClick={() => setPeriod(p)}
                      >
                        {p}
                      </button>
                    ))}
                  </div>
                  {bookList.length ? (
                    <div className="rows">
                      {bookList.map((b) => (
                        <BookingRow
                          key={b._id}
                          b={b}
                          resources={w.resources}
                          onOpen={openBooking}
                        />
                      ))}
                    </div>
                  ) : (
                    <Empty
                      icon={CalendarDays}
                      title={
                        period === "Upcoming"
                          ? "No upcoming bookings"
                          : "No booking history"
                      }
                      action={
                        period === "Upcoming" && (
                          <button
                            className="secondary"
                            onClick={() => go("resources")}
                          >
                            Browse resources
                          </button>
                        )
                      }
                    />
                  )}
                </section>
              )}
              {page === "analytics" && (admin ? <BookingAnalytics request={w.adminRequest} /> : <Empty title="Workspace admin access required" />)}
              {page === "invitations" && (admin ? <WorkspaceInvitations request={w.adminRequest} canInviteAdmins={w.org.role === "OWNER" || w.user.role === "ADMIN"} /> : <Empty title="Workspace admin access required" />)}
              {page === "platform" && (w.live && w.user.role === "ADMIN" ? <PlatformAdmin request={w.adminRequest} /> : <Empty title="Platform admin access required" />)}
              {page === "members" && (admin ? (
                <WorkspaceMembers
                  listMembers={w.listMembers}
                  addMember={w.addMember}
                  updateMember={w.updateMember}
                  removeMember={w.removeMember}
                  user={w.user}
                  canManageAdmins={w.org.role === "OWNER" || w.user.role === "ADMIN"}
                />
              ) : <Empty title="Workspace admin access required" />)}
              {page === "notifications" && (
                <Alerts notifications={w.notifications} readAll={readAll} />
              )}
            </>
          )}
        </main>
      </div>
      {modal?.kind === "resource" && (
        <ReserveDialog
          key={modal.r._id}
          r={modal.r}
          reserve={w.reserve}
          onClose={close}
          success={success}
        />
      )}
      {modal?.kind === "booking" && (
        <BookingDialog
          b={w.bookings.find((b) => b._id === modal.b._id) || modal.b}
          resources={w.resources}
          transition={w.transition}
          onClose={close}
          success={success}
        />
      )}
      {modal?.kind === "search" && (
        <SearchDialog
          resources={w.resources}
          onClose={close}
          openResource={openResource}
          navigate={go}
        />
      )}
      {modal?.kind === "add" && (
        <AddDialog
          addResource={w.addResource}
          onClose={close}
          success={success}
        />
      )}
      {modal?.kind === "help" && (
        <Modal title="Help & shortcuts" onClose={close}>
          <div className="detail-body help">
            <h3>Booking a resource</h3>
            <p>
              Choose a space or equipment item from the directory, select your
              time, and enter a purpose. You can check in from My bookings five
              minutes before your reservation.
            </p>
            <h3>Keyboard shortcuts</h3>
            <div>
              <span>Search workspace</span>
              <kbd>Ctrl / ⌘ + K</kbd>
            </div>
            <div>
              <span>Close a dialog</span>
              <kbd>Esc</kbd>
            </div>
            {!w.live && (
              <p className="inline-note">
                This is a demo workspace. Reservations and saved resources are
                stored in this browser.
              </p>
            )}
          </div>
        </Modal>
      )}
      {modal?.kind === "org" && (
        <Modal title="Your workspaces" onClose={close}>
          <div className="detail-body">
            {w.live && !workspaceChoices && !workspaceChoicesError && <p role="status">Loading workspaces…</p>}
            {workspaceChoicesError && <p className="error" role="alert">{workspaceChoicesError}</p>}
            {(workspaceChoices || (w.live ? [] : [w.org])).map((o) => (
              <button
                className="workspace-choice"
                key={o._id}
                onClick={() => {
                  if (w.live && o._id !== w.org._id)
                    changeSession({ ...session, organizations: workspaceChoices, activeOrganization: o });
                  close();
                }}
              >
                <span className="org-icon">
                  <Building2 size={20} />
                </span>
                <span>
                  <b>{o.name}</b>
                  <small>{w.live ? o.role : "Demo workspace"}</small>
                </span>
                {o._id === w.org._id && <Check size={18} />}
              </button>
            ))}
          </div>
        </Modal>
      )}
      {modal?.kind === "profile" && (
        <Modal title="Your profile" onClose={close}>
          <div className="detail-body">
            <div className="profile-detail">
              <span className="avatar">{initials(w.user.name)}</span>
              <div>
                <h3>{w.user.name}</h3>
                <p>{w.user.email}</p>
              </div>
            </div>
            <div className="details-list">
              <div>
                <span>Workspace</span>
                <b>{w.org.name}</b>
              </div>
            </div>
            {w.live ? (
              <button className="secondary" onClick={expire}>
                <LogOut size={16} />
                Sign out
              </button>
            ) : (
              <p className="inline-note">
                You’re exploring DeskDrop as a demo workspace member.
              </p>
            )}
          </div>
        </Modal>
      )}
      {toast && (
        <div className="toast" role="status">
          <CheckCircle2 size={18} />
          {toast}
        </div>
      )}
    </div>
  );
}
