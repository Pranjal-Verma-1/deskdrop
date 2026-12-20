# DeskDrop – React + Java Spring Boot

This is the migrated DeskDrop application. The React 19 + Vite frontend is retained; the Express backend has been replaced by a Java 21 / Spring Boot backend with Spring Security, Spring Data MongoDB, JWT authentication, invitation email support, and a Socket.IO-compatible real-time gateway.

## Project structure

```text
deskdrop/
├── frontend/       # React 19 + Vite application
├── backend/        # Java 21 + Spring Boot backend
└── README.md
```

## Requirements

- Java 21
- Maven 3.9+
- Node.js 20.19+ (or 22.12+)
- MongoDB 7+ or Docker

## Run locally

### 1. Start MongoDB

From the project root:

```bash
docker compose -f backend/docker-compose.mongo.yml up -d
```

Or configure `MONGO_URI` to point to an existing MongoDB database.

### 2. Configure and start the Java backend

```bash
cd backend
cp .env.example .env
```

Edit `backend/.env`. Replace `JWT_SECRET` with a newly generated random secret of at least 32 bytes. Configure SMTP if you want real invitation email delivery. The `.env` file is intentionally excluded from this archive.

Start the API:

```bash
chmod +x run-local.sh
./run-local.sh
```

The REST API listens on `http://localhost:8080`; the Socket.IO gateway listens on `http://localhost:8081`.

Health checks:

- `http://localhost:8080/health`
- `http://localhost:8080/actuator/health`

### 3. Configure and start the React frontend

In a second terminal:

```bash
cd frontend
cp .env.example .env
npm install
npm run dev
```

The frontend runs at `http://localhost:5173` and uses the Spring API and socket endpoints configured in `.env.example`.

## Migration details

The Spring backend retains the existing React API contract:

- REST endpoints remain under `/api`.
- JWTs are sent as `Authorization: Bearer ...`.
- The active tenant is sent as `x-organization-id`.
- API responses retain the `{ success, data, message, count }` envelope used by the frontend.
- MongoDB collection names and ObjectId references are aligned with the existing Mongoose models.
- The Socket.IO adapter retains the event names used by the frontend. The frontend sends the JWT in the socket handshake query because the Java adapter reads that handshake parameter.

Review `backend/README.md` for the complete backend layout, route inventory, environment variables, database compatibility notes, and security considerations. See `BUGFIXES.md` for post-review corrections and regression tests.

## Tests and verification

Run backend tests and package the application from `backend/`:

```bash
mvn clean test
mvn clean package
```

Then run the frontend checks from `frontend/`:

```bash
npm run test
npm run lint
npm run build
```

The source archive was statically checked, but Maven and its dependency cache were not available in the preparation environment. The Java tests, full Maven build, live MongoDB integration, and browser/socket integration still need to be executed locally before production deployment.

## Security before deployment

- Use new JWT, SMTP, and cron secrets; do not copy secrets from the old Node environment file.
- Use HTTPS/WSS and exact frontend origins.
- Keep `.env`, database backups and user data out of source archives.
- Validate the migration against a staging copy of the MongoDB database before switching traffic.
