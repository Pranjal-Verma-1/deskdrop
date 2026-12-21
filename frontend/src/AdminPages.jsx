import React, { useEffect, useState } from "react";
import { apiBase, createClient } from "./api.js";
import { categories, formatDay, formatTime } from "./data.js";
import { Brand, Empty, Modal } from "./ui.jsx";

function useReport(request, path) {
  const [data, setData] = useState(null);
  const [error, setError] = useState("");
  const [version, setVersion] = useState(0);
  useEffect(() => {
    let current = true;
    request(path).then(
      (result) => { if (current) setData(result); },
      (failure) => { if (current) setError(failure.message); },
    );
    return () => { current = false; };
  }, [request, path, version]);
  function refresh() {
    setData(null);
    setError("");
    setVersion((value) => value + 1);
  }
  return { data, error, refresh };
}

function ReportStatus({ report }) {
  return report.error ? (
    <div><p className="error" role="alert">{report.error}</p>
      <button className="secondary" onClick={report.refresh}>Retry</button></div>
  ) : <p role="status">Loading…</p>;
}

function Metrics({ values, items }) {
  return <dl className="admin-metrics">{items.map(([key, label]) => (
    <div key={key}><dt>{label}</dt><dd>{values[key] ?? 0}</dd></div>
  ))}</dl>;
}

export function BookingAnalytics({ request }) {
  const report = useReport(request, "/bookings/admin/analytics");
  if (!report.data) return <ReportStatus report={report} />;
  const { metrics, categoryBookingCounts, mostBookedResources, upcomingBookingsList } = report.data;
  return (
    <div className="members-panel">
      <Metrics values={metrics} items={[
        ["totalBookings", "Total bookings"], ["upcomingBookings", "Upcoming"],
        ["activeBookings", "Checked in"], ["availableResources", "Available resources"],
      ]} />
      <h2>Bookings by category</h2>
      <Metrics values={categoryBookingCounts} items={Object.entries(categories)} />
      <h2>Most booked resources</h2>
      {mostBookedResources.length ? (
        <ul className="rows members-list">{mostBookedResources.map((resource) => (
          <li className="member-row" key={resource._id}>
            <span>{resource.name}<small>{resource.location}</small></span>
            <strong>{resource.bookingCount} bookings</strong>
          </li>
        ))}</ul>
      ) : <Empty title="Add a resource to see booking counts" />}
      <h2>Upcoming reservations</h2>
      {upcomingBookingsList.length ? (
        <ul className="rows members-list">{upcomingBookingsList.map((booking) => (
          <li className="member-row" key={booking._id}>
            <span>{booking.resourceId?.name || "Resource"}<small>{booking.userId?.name}</small></span>
            <span>{formatDay(booking.startTime)} · {formatTime(booking.startTime)}</span>
          </li>
        ))}</ul>
      ) : <Empty title="No upcoming reservations" />}
      <button className="secondary" onClick={report.refresh}>Refresh analytics</button>
    </div>
  );
}

export function PlatformAdmin({ request }) {
  const metrics = useReport(request, "/platform/metrics");
  const organizations = useReport(request, "/platform/organizations");
  const [selected, setSelected] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function updateStatus() {
    setError("");
    setBusy(true);
    try {
      await request("/platform/organizations/" + selected._id + "/status", "PATCH", {
        status: selected.status === "ACTIVE" ? "SUSPENDED" : "ACTIVE",
      });
      setSelected(null);
      organizations.refresh();
      metrics.refresh();
    } catch (failure) {
      setError(failure.message);
    } finally {
      setBusy(false);
    }
  }
  return (
    <div className="members-panel">
      {metrics.data ? <Metrics values={metrics.data} items={[
        ["activeOrganizations", "Active workspaces"], ["suspendedOrganizations", "Suspended"],
        ["totalUsers", "Users"], ["totalBookings", "Bookings"],
      ]} /> : <ReportStatus report={metrics} />}
      <h2>Workspaces</h2>
      {organizations.data ? (
        <ul className="rows members-list">{organizations.data.map((organization) => (
          <li className="member-row" key={organization._id}>
            <span><strong>{organization.name}</strong><small>{organization.memberCount} members · {organization.resourceCount} resources</small></span>
            <span>{organization.status === "ACTIVE" ? "Active" : "Suspended"}</span>
            <button className="secondary" onClick={() => { setError(""); setSelected(organization); }}>
              {organization.status === "ACTIVE" ? "Suspend" : "Reactivate"}
            </button>
          </li>
        ))}</ul>
      ) : <ReportStatus report={organizations} />}
      {selected && (
        <Modal title={selected.status === "ACTIVE" ? "Suspend workspace" : "Reactivate workspace"} onClose={() => { if (!busy) setSelected(null); }}>
          <div className="detail-body">
            <p>{selected.status === "ACTIVE"
              ? `Members of ${selected.name} will lose the ability to create or change bookings.`
              : `Members of ${selected.name} will be able to book resources again.`}</p>
            {error && <p className="error" role="alert">{error}</p>}
            <div className="button-row">
              <button className="secondary" disabled={busy} onClick={() => setSelected(null)}>Cancel</button>
              <button className="primary" disabled={busy} onClick={updateStatus}>Confirm</button>
            </div>
          </div>
        </Modal>
      )}
    </div>
  );
}

const invitationsPath = "/organizations/current/invitations";
export function WorkspaceInvitations({ request, canInviteAdmins }) {
  const invitations = useReport(request, invitationsPath);
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState(null);
  const [error, setError] = useState("");
  const [copied, setCopied] = useState(false);

  async function createInvite(event) {
    event.preventDefault();
    const form = event.currentTarget;
    const { email, role, delivery } = Object.fromEntries(new FormData(form));
    setBusy(true);
    setError("");
    setResult(null);
    setCopied(false);
    try {
      const created = await request(invitationsPath, "POST", { email: email.trim(), role, delivery });
      setResult(created);
      form.reset();
      invitations.refresh();
    } catch (failure) {
      setError(failure.message);
    } finally {
      setBusy(false);
    }
  }

  async function revoke(id) {
    setBusy(true);
    setError("");
    try {
      await request(invitationsPath + "/" + id, "DELETE");
      if (result?.invitation?._id === id) setResult(null);
      invitations.refresh();
    } catch (failure) {
      setError(failure.message);
    } finally {
      setBusy(false);
    }
  }

  async function copyLink() {
    try {
      await navigator.clipboard.writeText(result.invitationUrl);
      setCopied(true);
    } catch {
      setError("Select and copy the link from the field.");
    }
  }

  return (
    <section className="members-panel" aria-label="Workspace invitations">
      <h2>Invite someone</h2>
      <form className="members-add" onSubmit={createInvite}>
        <fieldset disabled={busy}>
          <label>Email<input name="email" type="email" required /></label>
          <label>Role<select name="role"><option value="MEMBER">Member</option>{canInviteAdmins && <option value="ADMIN">Admin</option>}</select></label>
          <label>Delivery<select name="delivery"><option value="LINK">Copy invite link</option><option value="EMAIL">Send email</option></select></label>
          <button className="primary">Create invitation</button>
        </fieldset>
      </form>
      {error && <p className="error" role="alert">{error}</p>}
      {result?.invitationUrl && (
        <div className="members-add">
          <label>Invite link<input value={result.invitationUrl} readOnly onFocus={(event) => event.target.select()} /></label>
          <button className="secondary" onClick={copyLink}>{copied ? "Copied" : "Copy link"}</button>
          <p>Share this link with {result.invitation.email}.</p>
        </div>
      )}
      {result?.deliveryMethod === "EMAIL" && <p role="status">Invitation sent to {result.invitation.email}.</p>}
      <h2>Pending invitations</h2>
      {invitations.data ? (
        invitations.data.length ? <ul className="rows members-list">{invitations.data.map((invitation) => (
          <li className="member-row" key={invitation._id}>
            <span>{invitation.email}<small>Expires {formatDay(invitation.expiresAt)}</small></span>
            <span>{invitation.role === "ADMIN" ? "Admin" : "Member"}</span>
            <button className="secondary" disabled={busy} onClick={() => revoke(invitation._id)}>Revoke invite</button>
          </li>
        ))}</ul> : <Empty title="No pending invitations" />
      ) : <ReportStatus report={invitations} />}
    </section>
  );
}

const invitationClient = createClient(apiBase);
export function AcceptInvitation({ onAccept }) {
  const [token] = useState(() => new URLSearchParams(location.hash.slice(1)).get("token") ||
    new URLSearchParams(location.search).get("token"));
  const report = useReport(invitationClient, "/invitations/verify?" + new URLSearchParams({ token: token || "" }));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function accept(event) {
    event.preventDefault();
    const fields = Object.fromEntries(new FormData(event.currentTarget));
    setBusy(true);
    setError("");
    try {
      const session = await invitationClient("/invitations/accept", "POST", { ...fields, token });
      history.replaceState(null, "", "/");
      onAccept(session);
    } catch (failure) {
      setError(failure.message);
      setBusy(false);
    }
  }
  return (
    <main className="auth-page">
      <div className="auth-intro"><Brand /><h1>Join your<br /><em>workspace.</em></h1><img src="/images/workstation.webp" alt="" /></div>
      <div className="auth-form">
        <h2>Accept invitation</h2>
        {report.data ? <>
          <p>Join <strong>{report.data.organization.name}</strong> as {report.data.email}.</p>
          <form onSubmit={accept}>
            {!report.data.userExists && <label>Your name<input name="name" autoComplete="name" required /></label>}
            <label>Password<input name="password" type="password" autoComplete={report.data.userExists ? "current-password" : "new-password"} required /></label>
            {!report.data.userExists && <label>Confirm password<input name="confirmPassword" type="password" autoComplete="new-password" required /></label>}
            {error && <p className="error" role="alert">{error}</p>}
            <button className="primary full" disabled={busy}>{busy ? "Joining…" : "Join workspace"}</button>
          </form>
        </> : <ReportStatus report={report} />}
        <a className="text-btn" href="/">Back to DeskDrop</a>
      </div>
    </main>
  );
}
