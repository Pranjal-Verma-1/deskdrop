import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useLiveUpdates } from "./liveUpdates.js";
import { apiBase, createClient } from "./api.js";
import {
  activeBooking,
  demoOrg,
  demoResources,
  demoTransition,
  demoUser,
  idOf,
  initialDemo,
  overlaps,
  readStore,
} from "./data.js";

const demoKey = "deskdrop.demo.v1";
const sessionKey = "deskdrop.session." + apiBase;
export function getSession() {
  try {
    return JSON.parse(sessionStorage.getItem(sessionKey));
  } catch {
    return null;
  }
}
export function keepSession(value) {
  if (value) sessionStorage.setItem(sessionKey, JSON.stringify(value));
  else sessionStorage.removeItem(sessionKey);
}
function storedDemo() {
  const state = readStore(demoKey, initialDemo);
  if (!localStorage.getItem(demoKey))
    localStorage.setItem(demoKey, JSON.stringify(state));
  return state;
}
export function useWorkspace(session, expire) {
  const live = !!apiBase,
    orgId = session?.activeOrganization?._id;
  const [demo, setDemo] = useState(() => (live ? null : storedDemo()));
  const [remote, setRemote] = useState({
    resources: [],
    bookings: [],
    notifications: [],
  });
  const [error, setError] = useState(""),
    [loading, setLoading] = useState(live);
  const seq = useRef(0);
  const client = useMemo(
    () => createClient(apiBase, session?.token, orgId, expire),
    [orgId, session?.token, expire],
  );
  const membersPath = "/organizations/current/members";
  const listMembers = useCallback(() => client(membersPath), [client]);
  const key = live
    ? "deskdrop.saved." + apiBase + "." + session?.user?._id + "." + orgId
    : "deskdrop.saved.demo";
  const [saved, setSaved] = useState(() => readStore(key, () => []));
  const refresh = useCallback(async () => {
    if (!live) {
      setDemo(storedDemo());
      return;
    }
    const n = ++seq.current;
    try {
      const [resources, bookings, notifications, current] = await Promise.all(
        [
          "/resources",
          "/bookings",
          "/notifications",
          "/organizations/current",
        ].map((p) => client(p)),
      );
      if (seq.current === n) {
        setRemote({
          resources,
          bookings,
          notifications,
          org: { ...current.organization, role: current.memberRole },
        });
        setError("");
      }
    } catch (e) {
      if (seq.current === n) setError(e.message);
    } finally {
      if (seq.current === n) setLoading(false);
    }
  }, [client, live]);
  useLiveUpdates(apiBase, session?.token, orgId, refresh);
  useEffect(() => {
    refresh();
    const update = () => {
      if (!document.hidden) refresh();
    };
    const timer = live ? setInterval(update, 45000) : null;
    window.addEventListener("focus", update);
    const sync = (e) => {
      if (!live && e.key === demoKey) setDemo(storedDemo());
      if (e.key === key) setSaved(readStore(key, () => []));
    };
    window.addEventListener("storage", sync);
    return () => {
      ++seq.current;
      clearInterval(timer);
      window.removeEventListener("focus", update);
      window.removeEventListener("storage", sync);
    };
  }, [refresh, key, live]);
  async function updateDemo(mutate) {
    const write = () => {
      const updated = mutate(storedDemo());
      localStorage.setItem(demoKey, JSON.stringify(updated));
      setDemo(updated);
    };
    if (navigator.locks) await navigator.locks.request(demoKey, write);
    else write();
  }
  function toggleSaved(id) {
    const current = readStore(key, () => []),
      updated = current.includes(id)
        ? current.filter((x) => x !== id)
        : [...current, id];
    localStorage.setItem(key, JSON.stringify(updated));
    setSaved(updated);
  }
  const resources = live
    ? remote.resources
    : demoResources.map((r) => ({
        ...r,
        status: demo.statuses[r._id] || r.status,
      }));
  const bookings = live ? remote.bookings : demo.bookings;
  async function reserve(resource, body) {
    if (live) {
      const query = new URLSearchParams({
        resourceId: body.resourceId,
        startTime: body.startTime,
        endTime: body.endTime,
      });
      const availability = await client("/bookings/availability?" + query);
      if (!availability.available)
        throw Error(
          availability.reason ||
            "This time is already reserved. Choose another time.",
        );
      await client("/bookings", "POST", body);
      await refresh();
      return;
    }
    await updateDemo((state) => {
      if (resource.status === "MAINTENANCE")
        throw Error("This resource is under maintenance.");
      if (
        state.bookings.some(
          (b) =>
            activeBooking(b) &&
            idOf(b.resourceId) === resource._id &&
            overlaps(body, b),
        )
      )
        throw Error("This time is already reserved. Choose another time.");
      const booking = {
        ...body,
        _id: crypto.randomUUID(),
        status: "CONFIRMED",
      };
      return {
        ...state,
        bookings: [...state.bookings, booking],
        notifications: [
          note(
            "Booking confirmed",
            "Your booking for " + resource.name + " is confirmed.",
          ),
          ...state.notifications,
        ],
      };
    });
  }
  async function transition(booking, action) {
    if (live) {
      await client("/bookings/" + booking._id + "/" + action, "PATCH");
      await refresh();
      return;
    }
    await updateDemo((state) => {
      const updated = demoTransition(state, booking._id, action),
        resource = resources.find((r) => r._id === idOf(booking.resourceId));
      const title = {
        cancel: "Booking cancelled",
        "check-in": "Checked in",
        "check-out": "Checked out",
      }[action];
      return {
        ...updated,
        notifications: [
          note(title, resource?.name || "Resource reservation"),
          ...updated.notifications,
        ],
      };
    });
  }
  async function markRead() {
    if (live) {
      await client("/notifications/read-all", "PATCH");
      await refresh();
    } else
      await updateDemo((s) => ({
        ...s,
        notifications: s.notifications.map((n) => ({ ...n, isRead: true })),
      }));
  }
  async function addResource(body) {
    await client("/resources", "POST", body);
    await refresh();
  }
  return {
    live,
    resources,
    bookings,
    notifications: live ? remote.notifications : demo.notifications,
    saved,
    toggleSaved,
    reserve,
    transition,
    markRead,
    addResource,
    adminRequest: client,
    getAccount: () => client("/auth/me"),
    listMembers,
    addMember: (email, role) => client(membersPath, "POST", { email, role }),
    updateMember: (id, role) => client(membersPath + "/" + id, "PATCH", { role }),
    removeMember: (id) => client(membersPath + "/" + id, "DELETE"),
    loading,
    error,
    refresh,
    user: session?.user || demoUser,
    org: live
      ? remote.org ||
        session?.activeOrganization || { name: "Workspace", role: "MEMBER" }
      : demoOrg,
  };
}
function note(title, message) {
  return {
    _id: crypto.randomUUID(),
    title,
    message,
    isRead: false,
    createdAt: new Date().toISOString(),
  };
}
