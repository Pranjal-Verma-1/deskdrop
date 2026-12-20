# DeskDrop final bug-fix pass

## Changes

1. **Tenant API authorization:** resource catalog/detail and booking availability are no longer public Spring Security matchers. Invitation verification remains public; other tenant-scoped APIs require authentication.
2. **Stale tenant responses:** resource, booking, admin, notification, and upcoming-booking fetches verify that the requested organization is still selected before updating state. Organization list refreshes use a generation guard and retain the last validated workspace during network/5xx failures.
3. **Booking check-in vs ghost release:** both check-in and auto-release now use conditional MongoDB `findAndModify` transitions from `CONFIRMED`; only one competing transition can win.
4. **Shared member quota lock:** direct member additions and invitation acceptance now use the same MongoDB-backed organization quota lease, preventing parallel paths from exceeding the member limit across app instances. Resource quotas use the same shared lease implementation.
5. **Booking availability loading:** cancelled availability checks clear the pending indicator, including early validation paths.
6. **Invitation cleanup:** partial invitation acceptance removes the created membership and newly-created user when the invitation status update fails.
7. **Organization creation cleanup:** if owner membership creation fails, the just-created organization is deleted as a compensating action.
8. **Regression coverage:** added frontend tenant-race checks and Java contract/unit tests for protected tenant endpoints, atomic booking transition conditions, and shared organization quota locking.

## Validation

- Frontend Node test suite: **22 tests passed**.
- `npm run build` and `npm run lint` were previously successful on the user's Mac before this patch set. This container could not reinstall frontend dependencies (`npm ci` timed out), so a post-patch production build/lint was not run here.
- Maven is not installed in this container. Java compilation and JUnit tests for this patch set must be run on the user's Mac with `mvn clean test`.
- No live MongoDB concurrency test was run here. The atomic transition and quota lease logic still needs staging verification with two simultaneous clients/backend instances.

## Local verification

From `backend/`: `mvn clean test`
From `frontend/`: `npm test && npm run build && npm run lint`
