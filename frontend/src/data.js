export const categories = {
  SPACES: "Spaces",
  AUDIO: "Audio",
  DISPLAYS: "Displays",
  TESTING_HARDWARE: "Hardware",
  OTHER: "Other",
};
export const statusNames = {
  AVAILABLE: "Available",
  IN_USE: "In use",
  MAINTENANCE: "Maintenance",
  CONFIRMED: "Confirmed",
  ACTIVE: "Checked in",
  COMPLETED: "Completed",
  CANCELLED: "Cancelled",
  AUTO_RELEASED: "Released",
};
export const demoOrg = { _id: "north", name: "North Studio", role: "MEMBER" };
export const demoUser = {
  _id: "alex",
  name: "Alex Morgan",
  email: "alex@example.test",
};

const inventory = [
  [
    "atlas",
    "Atlas Meeting Room",
    "SPACES",
    "Floor 2 · East Wing",
    "conference",
    "A sunlit meeting room with a large shared table and a wall-mounted display.",
    { Capacity: "8 people", Amenities: "Display, whiteboard" },
  ],
  [
    "window",
    "Window Desk 04",
    "SPACES",
    "Floor 1 · Focus Zone",
    "desk",
    "A quiet individual workstation overlooking the courtyard.",
    { Capacity: "1 person", Amenities: "Power, Wi-Fi" },
  ],
  [
    "phones",
    "Studio Headphones",
    "AUDIO",
    "Floor 1 · Equipment Hub",
    "headphones",
    "Over-ear wireless headphones for focused listening and audio review.",
    { Connection: "Bluetooth", Type: "Over-ear" },
  ],
  [
    "lounge",
    "The Studio Lounge",
    "SPACES",
    "Floor 1 · West Wing",
    "team",
    "A relaxed setting for small team conversations and informal reviews.",
    { Capacity: "4 people" },
  ],
  [
    "display",
    "Design Review Display",
    "DISPLAYS",
    "Floor 2 · Design Lab",
    "screen",
    "A desktop display for presentations and design reviews.",
    { Connection: "HDMI" },
  ],
  [
    "mic",
    "Podcast Microphone",
    "AUDIO",
    "Floor 1 · Recording Studio",
    "mic",
    "A directional studio microphone for interviews and voice recordings.",
    { Connection: "XLR" },
  ],
  [
    "testing",
    "Device Testing Station",
    "TESTING_HARDWARE",
    "Floor 2 · Device Lab",
    "office",
    "A dedicated bench for testing devices and reviewing prototypes.",
    { Capacity: "1 team" },
  ],
  [
    "suite",
    "Workshop Suite",
    "SPACES",
    "Floor 2 · West Wing",
    "studio",
    "A flexible room for workshops and collaborative planning.",
    { Capacity: "10 people" },
  ],
];
export const demoResources = inventory.map(
  ([_id, name, category, location, image, description, specifications]) => ({
    _id,
    name,
    category,
    location,
    image: "/images/" + image + ".webp",
    description,
    specifications,
    status: _id === "suite" ? "MAINTENANCE" : "AVAILABLE",
  }),
);

export const idOf = (value) => (typeof value === "string" ? value : value?._id);
export const resourceFor = (booking, resources) =>
  resources.find((r) => r._id === idOf(booking.resourceId)) ||
  (typeof booking.resourceId === "object" && booking.resourceId) || {
    name: "Archived resource",
    location: "Location unavailable",
  };
export const activeBooking = (b) => ["CONFIRMED", "ACTIVE"].includes(b.status);
export const isUpcoming = (b, now = Date.now()) =>
  activeBooking(b) && Date.parse(b.endTime) > now;
export const overlaps = (a, b) =>
  Date.parse(a.startTime) < Date.parse(b.endTime) &&
  Date.parse(b.startTime) < Date.parse(a.endTime);
export function localDate(value = new Date()) {
  const d = new Date(value);
  return [
    d.getFullYear(),
    String(d.getMonth() + 1).padStart(2, "0"),
    String(d.getDate()).padStart(2, "0"),
  ].join("-");
}
export const formatTime = (value) =>
  new Date(value).toLocaleTimeString(undefined, {
    hour: "numeric",
    minute: "2-digit",
  });
export const formatDay = (value) =>
  new Date(value).toLocaleDateString("en-US", {
    weekday: "short",
    month: "short",
    day: "numeric",
  });
export function initialDemo() {
  const start = new Date();
  start.setDate(start.getDate() + 1);
  start.setHours(10, 0, 0, 0);
  const end = new Date(+start + 3600000);
  const bookings = [
    {
      _id: "weekly-sync",
      resourceId: "atlas",
      startTime: start.toISOString(),
      endTime: end.toISOString(),
      purpose: "Weekly design sync",
      status: "CONFIRMED",
    },
  ];
  return {
    bookings,
    notifications: [
      {
        _id: "welcome-booking",
        title: "Booking confirmed",
        message: "Your Atlas Meeting Room reservation is confirmed.",
        createdAt: new Date().toISOString(),
        isRead: false,
      },
    ],
    statuses: {},
  };
}
export function windowError(start, end, now = Date.now()) {
  if (!Number.isFinite(+start) || !Number.isFinite(+end))
    return "Choose a date and time.";
  if (+end <= +start) return "End time must be after start time.";
  if (+start < now - 300000) return "Choose a start time in the future.";
  if (+start > now + 7 * 86400000)
    return "Choose a start time within the next seven days.";
  return "";
}
export function demoTransition(store, bookingId, action, now = Date.now()) {
  const b = store.bookings.find((x) => x._id === bookingId);
  if (!b) throw Error("This booking could not be found.");
  const next = {
    "check-in": "ACTIVE",
    "check-out": "COMPLETED",
    cancel: "CANCELLED",
  }[action];
  if (!next || b.status !== (action === "check-out" ? "ACTIVE" : "CONFIRMED"))
    throw Error("This booking has already changed.");
  if (
    action === "check-in" &&
    (Date.parse(b.startTime) - 300000 > now || Date.parse(b.endTime) < now)
  )
    throw Error(
      "Check-in opens five minutes before the booking and closes at its end.",
    );
  const bookings = store.bookings.map((x) =>
    x === b ? { ...b, status: next } : x,
  );
  const statuses = { ...store.statuses };
  if (action !== "cancel")
    statuses[idOf(b.resourceId)] =
      action === "check-in" ? "IN_USE" : "AVAILABLE";
  return { ...store, bookings, statuses };
}
export function readStore(key, fallback) {
  try {
    const value = localStorage.getItem(key);
    return value ? JSON.parse(value) : fallback();
  } catch {
    return fallback();
  }
}
