import { test } from "node:test";
import assert from "node:assert/strict";
import {
  demoTransition,
  isUpcoming,
  overlaps,
  resourceFor,
  windowError,
} from "../src/data.js";
const start = Date.parse("2026-05-01T10:00:00Z");
const booking = {
  _id: "b",
  resourceId: "r",
  status: "CONFIRMED",
  startTime: new Date(start).toISOString(),
  endTime: new Date(start + 3600000).toISOString(),
};
test("adjacent reservations fit and intersecting bookings conflict", () => {
  assert.equal(
    overlaps(booking, {
      startTime: booking.endTime,
      endTime: new Date(start + 7200000).toISOString(),
    }),
    false,
  );
  assert.equal(overlaps(booking, booking), true);
});
test("booking windows match the Spring start horizon and past grace period", () => {
  assert.equal(
    windowError(new Date(start), new Date(start + 3600000), start),
    "",
  );
  assert.ok(windowError(new Date(start), new Date(start), start));
  assert.ok(
    windowError(new Date(start - 300001), new Date(start + 3600000), start),
  );
  assert.ok(
    windowError(
      new Date(start + 8 * 86400000),
      new Date(start + 9 * 86400000),
      start,
    ),
  );
});
test("check-in, check-out and cancellation honor guarded booking transitions", () => {
  const state = { bookings: [booking], statuses: {} };
  assert.throws(() => demoTransition(state, "b", "check-in", start - 300001));
  const checked = demoTransition(state, "b", "check-in", start - 300000);
  assert.equal(checked.statuses.r, "IN_USE");
  assert.throws(() => demoTransition(checked, "b", "cancel", start));
  const done = demoTransition(checked, "b", "check-out", start);
  assert.equal(done.bookings[0].status, "COMPLETED");
  assert.equal(done.statuses.r, "AVAILABLE");
  assert.equal(isUpcoming(done.bookings[0], start), false);
  const cancelled = demoTransition(state, "b", "cancel", start);
  assert.equal(cancelled.bookings[0].status, "CANCELLED");
  assert.throws(() => demoTransition(cancelled, "b", "cancel", start));
});
test("handles embedded, string and archived resource references", () => {
  const r = { _id: "r", name: "Desk" };
  assert.equal(resourceFor(booking, [r]), r);
  assert.equal(resourceFor({ ...booking, resourceId: r }, []), r);
  assert.equal(resourceFor(booking, []).name, "Archived resource");
});
