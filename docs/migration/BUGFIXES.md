# DeskDrop Spring Boot migration – bug fixes

This patch addresses the issues found in the post-migration review.

## Fixed

1. **Profile response contract:** `PATCH /api/auth/profile` now returns `data.user`, matching `ProfilePage.jsx`.
2. **Registration cleanup:** if workspace or membership creation fails after the user is saved, the backend attempts compensating cleanup of the new membership, newly-created workspace, and user. Cleanup failures are attached as suppressed exceptions so they do not hide the original failure.
3. **Upcoming dashboard list:** only future `CONFIRMED` or `ACTIVE` bookings are returned. Cancelled and auto-released bookings are excluded.
4. **Today's analytics:** bookings are included when they overlap the entire organization-local calendar day, including overnight bookings; bookings ending exactly at midnight are excluded, and the organization timezone is used with UTC as a fallback.
5. **Ghost sweep resource state:** a resource is no longer marked `AVAILABLE` when another `ACTIVE` booking still exists.
6. **Resource schedule display:** the public/semi-public resource endpoint continues not to expose booking purpose or employee identity. The UI now displays a neutral `Reserved` label when purpose is intentionally omitted.
7. **Resource quotas:** create/reactivate operations run under a per-organization MongoDB lease, serializing quota checks and writes across backend instances. Deactivation also shares the lock.
8. **Invalid MongoDB IDs:** booking, resource, invitation, notification, organization, and membership endpoints validate IDs and return HTTP 400 rather than leaking conversion failures into generic HTTP 500 responses.
9. **Booking query compatibility:** supplying `resourceId` no longer forces the result to active/upcoming-only; optional status and upcoming filters are applied independently, matching the original Express API.
10. **Socket configuration:** removed the unused `SOCKET_SEPARATE_PORT` setting. The Socket.IO gateway always listens on its configured `SOCKET_PORT`; a reverse proxy can route the public Socket.IO path to that listener.

## Regression tests added

- `AuthControllerTest`: profile response envelope and registration cleanup after membership failure.
- `BookingAnalyticsRulesTest`: valid upcoming statuses, cancellation exclusion, historical resource status filters, overnight day overlap, exact-midnight boundary exclusion, and resource state after ghost release.
- `MongoIdsTest`: valid and invalid ObjectId inputs.
- `ResourceQuotaPolicyTest`: active-resource quota boundary.
- `OrganizationResourceQuotaLockTest`: concurrent same-organization resource quota mutations are serialized in-process while exercising the Mongo lease adapter contract. A real multi-instance MongoDB integration test remains a deployment check.

## Validation status

Java sources were parsed with the JDK compiler parser and the XML/YAML files were structurally validated. A full Maven compile/test and MongoDB runtime/integration test could not be run in the preparation environment because Maven is not installed and no dependency cache is available. Run `mvn clean test` from `backend/` before switching traffic.

## Latest hardening pass (November 2026)

- Protected tenant resource listing/detail and booking-availability endpoints behind Spring Security; invitation-token verification and health routes remain public.
- Made check-in and ghost auto-release mutually exclusive with conditional atomic MongoDB status transitions.
- Replaced the resource-only distributed quota lease with shared `OrganizationQuotaLock`, now used by resource changes, direct member additions, and invitation acceptance.
- Added compensating cleanup for organization creation and invitation acceptance failures.
- Added active-organization guards to tenant-scoped frontend fetches and generation guards to organization refresh; transient network/5xx failures no longer clear the chosen workspace.
- Fixed the booking-availability indicator when a request is abandoned or the input becomes invalid.
- Added frontend and Java regression/contract tests.

See `FINAL_PATCH_REPORT.md` for validation limits and local verification commands.
