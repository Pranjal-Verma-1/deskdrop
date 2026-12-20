# DeskDrop – Spring Boot backend

This is the Java replacement for the original Express backend. The React/Vite frontend remains in `../frontend`.

## Stack

- Java 21
- Spring Boot 4.1.2 / Spring MVC
- Spring Security with JWT bearer authentication
- Spring Data MongoDB
- BCrypt password hashing
- Nodemailer replacement: Spring Boot Mail / `JavaMailSender`
- Socket.IO-compatible real-time gateway using `netty-socketio`
- Maven

Spring Boot 4.1.2 is the stable release used for this migration. Java 21 is supported by the Spring Boot 4.1 line. See the [Spring Boot project page](https://spring.io/projects/spring-boot/) and [Spring Boot 4 migration guide](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide).

## Project layout

```text
backend/
├── src/main/java/com/deskdrop/
│   ├── api/             # Response envelope, exceptions, health endpoint
│   ├── booking/         # Booking document, repository, lifecycle and analytics APIs
│   ├── invitation/      # Invitation document, email, verify and accept APIs
│   ├── notification/    # Notification document, repository and service
│   ├── organization/    # Organization and membership documents/APIs
│   ├── platform/        # Platform-admin metrics and organization controls
│   ├── realtime/        # Authenticated Socket.IO gateway
│   ├── resource/        # Resource document, repository and resource APIs
│   ├── security/        # JWT parsing/filter, principal and Spring Security config
│   ├── tenant/          # Organization/tenant resolution
│   └── user/            # User document, auth endpoints and password rules
│
├── src/main/resources/application.yml
├── src/test/java/       # Unit tests
├── pom.xml
├── .env.example
├── run-local.sh
└── docker-compose.mongo.yml
```

The code is organized by feature. Repositories own MongoDB access; controllers expose the API; shared services handle cross-cutting behavior such as notifications. Some booking and organization business rules currently remain in their controllers to keep the migration close to the original Express flow. Moving those into dedicated service classes is a sensible next refactor after the migration is running.

## Run locally

### 1. Start MongoDB

With Docker Compose:

```bash
docker compose -f docker-compose.mongo.yml up -d
```

Or use an existing MongoDB instance and set `MONGO_URI` accordingly.

### 2. Configure the backend

```bash
cp .env.example .env
```

Edit `.env` and replace `JWT_SECRET` with a newly generated random value of at least 32 bytes (64 hex characters is a good target). Set SMTP variables if you want real invitation emails. Do not reuse the old Node backend's exposed secret or credentials.

Spring Boot does not automatically load a `.env` file. The supplied script sources it before starting Maven:

```bash
chmod +x run-local.sh
./run-local.sh
```

Or export the values yourself and run:

```bash
mvn spring-boot:run
```

The backend listens on `http://localhost:8080`. Health checks:

- `GET http://localhost:8080/health`
- `GET http://localhost:8080/actuator/health`

### 3. Configure the React frontend

Copy the provided Spring example values into `frontend/.env` (or add them to your existing frontend environment file):

```dotenv
VITE_API_BASE_URL=http://localhost:8080/api
VITE_SOCKET_URL=http://localhost:8081
```

The React `SocketContext.jsx` in the delivered migration bundle sends the JWT in both the standard Socket.IO `auth` payload and a handshake query parameter. The Java Socket.IO adapter reads the query parameter. Keep the socket port reachable from the browser; use HTTPS/WSS in deployed environments because the handshake query contains the access token.

Restart Vite after changing environment variables:

```bash
cd ../frontend
npm install
npm run dev
```

## Environment variables

| Variable | Purpose | Default |
|---|---|---|
| `PORT` | Spring HTTP port | `8080` |
| `MONGO_URI` | MongoDB connection string | Local `deskdrop` database |
| `JWT_SECRET` | JWT signing secret | Required; no default |
| `JWT_EXPIRATION_MS` | JWT lifetime in milliseconds | `604800000` (7 days) |
| `CLIENT_URL` | Frontend origin / Socket.IO origin | `http://localhost:5173` |
| `FRONTEND_URL` | Base URL for invitation links | `http://localhost:5173` |
| `SMTP_HOST`, `SMTP_PORT`, `SMTP_USER`, `SMTP_PASS` | Outgoing email settings | Local development defaults |
| `SMTP_FROM` | Invitation sender address | `no-reply@deskdrop.local` |
| `INVITATION_EXPIRES_DAYS` | Invitation lifetime | `7` |
| `INVITATION_PREVIEW_ENABLED` | Allow raw invite link in development responses | `false` |
| `CRON_SECRET` | Protect booking sweep endpoint | Empty disables sweep |
| `SOCKET_ENABLED` | Enable Socket.IO server | `true` |
| `SOCKET_PORT` | Socket.IO port (separate listener) | `8081` |

`CLIENT_URL` and `FRONTEND_URL` may be comma-separated for HTTP CORS. The Socket.IO listener currently uses the first configured client origin and always listens on its own port. A reverse proxy may expose the Socket.IO path on the same public origin/port while forwarding internally to `SOCKET_PORT`. Resource creation/reactivation quota checks use a MongoDB-backed organization lease to serialize writes across server instances.

## API routes retained

All routes are rooted at `/api`, matching `frontend/src/api/client.js`.

| Area | Methods and paths |
|---|---|
| Auth | `POST /auth/register`, `POST /auth/login`, `GET /auth/me`, `PATCH /auth/profile` |
| Organizations | `POST /organizations`, `GET /organizations`, `GET/PATCH /organizations/current` |
| Members | `GET/POST /organizations/current/members`, `PATCH/DELETE /organizations/current/members/{memberId}` |
| Invitations | `GET/POST /organizations/current/invitations`, `DELETE /organizations/current/invitations/{id}`, `GET /invitations/verify`, `POST /invitations/accept` |
| Resources | `GET/POST /resources`, `GET/PATCH/DELETE /resources/{id}` |
| Bookings | `GET/POST /bookings`, `GET /bookings/{id}`, `GET /bookings/availability`, `PATCH /bookings/{id}/check-in`, `PATCH /bookings/{id}/check-out`, `PATCH /bookings/{id}/cancel` |
| Booking admin | `GET /bookings/admin`, `PATCH /bookings/{id}/admin`, `GET /bookings/admin/analytics`, `POST /bookings/sweep-ghosts` |
| Notifications | `GET /notifications`, `PATCH /notifications/read-all`, `PATCH /notifications/{id}/read` |
| Platform admin | `GET /platform/metrics`, `GET /platform/organizations`, `GET /platform/organizations/{id}`, `PATCH /platform/organizations/{id}/status` |

Responses keep the existing `{ "success": true, "data": ... }` envelope and Mongo-style `_id` field names expected by the React client.

## Authentication and tenant behavior

- HTTP authentication uses `Authorization: Bearer <JWT>`.
- JWT claims preserve the Node backend's `id` and `role` values and explicitly use HS256, matching `jsonwebtoken` defaults. Tokens can be parsed by either backend during a controlled cutover only when both use the same JWT secret.
- Passwords are encoded with BCrypt (strength 10), compatible with the original `bcryptjs` default cost.
- The active organization is sent as `x-organization-id`, as the existing React API client already does.
- Tenant resolution validates that an authenticated user belongs to the requested organization. Platform `ADMIN` users can access any organization.
- When an authenticated legacy user has no membership and no tenant header is supplied, the resolver links them to the active default organization, matching the original Node middleware behavior.
- Mutations are blocked for suspended organizations.
- `POST /api/bookings/sweep-ghosts` requires `X-CRON-SECRET`; it is disabled if `CRON_SECRET` is empty. `graceMinutes` is constrained to 1–120.

## Real-time events

The Socket.IO adapter listens on port `8081` by default and retains these organization/user events used by the current React client:

- `resource:status_changed`
- `booking:created`
- `booking:checked_in`
- `booking:checked_out`
- `booking:cancelled`
- `booking:auto_released`
- `org:suspended`
- `notification:new`

Clients must authenticate before they can join their user room or an organization room. The server ignores the user ID submitted in `join:user` and uses the ID from the verified JWT. Organization room joins require active membership (or platform-admin access).

## MongoDB compatibility

The Java documents use the same collection names as the original Mongoose models:

`users`, `organizations`, `organizationmembers`, `resources`, `bookings`, `invitations`, `notifications`, and `resourcelocks`.

Foreign-key-like fields are stored as BSON ObjectIds, timestamps as BSON dates, and the booking/resource status values remain strings. The `ResourceLock` document matches the existing Mongoose lock contract: `_id` is the resource ObjectId, `lockId` is the active lease token, and `expiresAt` has the same 60-second TTL index. This allows both backends to coordinate against the same lock collection during a controlled cutover.

The application can point to a copy of the existing MongoDB database. Before switching production traffic, take a database backup and test login, tenant membership, invitation acceptance, booking conflicts, notifications, and admin screens against a staging copy. Do not run an unreviewed migration against the only production database.

## Tests and build

```bash
mvn clean test
mvn clean package
java -jar target/deskdrop-backend-1.0.0.jar
```

The test suite includes unit/regression tests for password rules, tenant slug normalization, JWT round-tripping, API response envelopes, profile response compatibility, failed-registration cleanup, booking analytics filters, ObjectId validation, resource quota boundaries, and per-organization quota-lock serialization. The distributed MongoDB lease should still be verified against a real MongoDB test instance before production cutover.

## Security notes before deployment

- Generate a unique `JWT_SECRET`; never commit `.env`.
- Use HTTPS and WSS. The Socket.IO handshake token is carried in a query parameter because the Java Socket.IO adapter reads that handshake field.
- Set exact frontend origins in `CLIENT_URL` / `FRONTEND_URL`; do not use `*` with credentials.
- Configure SMTP secrets via your deployment secret manager.
- Keep `CRON_SECRET` private and rotate it independently from the JWT secret.
- Do not distribute database backups, user records or credentials with source archives.
- Review rate limiting, audit logging, backup retention and production observability before public deployment.

## Post-review bug fixes

See the repository-level [`BUGFIXES.md`](../BUGFIXES.md) for the regression fixes and added tests. Run `mvn clean test` after configuring Java/Maven and MongoDB test dependencies.
