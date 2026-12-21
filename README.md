# DeskDrop

DeskDrop lets teams find and reserve meeting rooms, desks, and shared equipment. This project includes the React 19 frontend and the Java 21 Spring Boot backend, which stores workspace data in MongoDB.

## Use DeskDrop online

[Open DeskDrop](https://deskdrop-booking.vercel.app). Choose **Create a workspace** to set up a new workspace, or sign in to your production account.

1. As a workspace owner, open **Resource directory → Add resource** to add a desk, room, or equipment.
2. Open a resource, choose a time slot, and confirm the booking.
3. Use **My bookings** to check in, check out, or cancel a reservation.

Production uses a separate database from the pilot. Workspace admins can create shareable invite links. Automatic email delivery requires SMTP configuration. The free API service can take longer to respond after a period of inactivity. [Production API health](https://deskdrop-production-api.onrender.com/actuator/health)

## How DeskDrop works

A workspace is a team's space. Its owner adds desks and meeting rooms from **Resource directory**. In **Invitations**, the owner creates a link and shares it with a teammate. The teammate opens the link, joins the workspace and chooses an available slot. **Manage members** changes team access, and **Booking analytics** shows counts and upcoming reservations.

The React frontend sends authenticated requests to the Spring Boot API. The API checks that the user belongs to the workspace and has the right role. It then checks for overlapping reservations and stores accepted bookings in MongoDB. An authenticated event stream asks open pages to refresh when a booking or notification changes. Periodic refresh covers disconnected clients.

**Platform admin** is for accounts granted the global platform role by the operator. Workspace owners manage their own team. Platform admins can review and suspend workspaces across the installation.

## Run the full application

Use JDK 21, Maven 3.9+, and Node.js 20.19+ or 22.12+. The commands below use Bash and start in the extracted `DeskDrop` directory. Use Docker Compose for the included database, or point `MONGO_URI` at an existing MongoDB 7+ instance.

### Start MongoDB and the API

```sh
docker compose -f backend/docker-compose.mongo.yml up -d
cd backend
cp .env.example .env
```

Set `JWT_SECRET` in `backend/.env` to a new random secret. You can generate one with `openssl rand -hex 32`. The default database URL matches the included Compose file. Then run the following command from `backend`.

```sh
bash run-local.sh
```

Leave this terminal running. Check the API at <http://localhost:8080/health>.

### Start the frontend

In a second terminal, start in the extracted project root.

```sh
cd frontend
cp .env.example .env.local
npm ci
npm run dev
```

Open <http://localhost:5173>. On a fresh database, select **Create a workspace**, register an owner account, then use **Resource directory → Add resource** to create your first bookable item. Choose the resource, select an available time, and confirm the booking. Use **My bookings** for check-in, check-out, and cancellation.

The frontend reads `VITE_API_BASE_URL` at startup and build time. The example points to `http://localhost:8080/api`. To try the browser-only demo, leave the variable empty and restart Vite. If you change the frontend origin, update `CLIENT_URL` and `FRONTEND_URL` in the backend configuration.

## Tests and production builds

Run each command from the project root.

```sh
(cd frontend && npm ci && npm test && npm run build)
(cd backend && mvn clean package)
```

Vite writes the frontend to `frontend/dist/`. Maven runs the backend tests and creates `backend/target/deskdrop-backend-1.0.0.jar`. To launch the JAR, supply the same environment variables used by the local run script.

## Project contents

| Location | Contents |
| --- | --- |
| `frontend/` | React screens, API client, sample workspace, bundled images, tests, and npm lockfile |
| `backend/` | Spring controllers, models, security, MongoDB repositories, tests, Maven build, and MongoDB Compose file |
| `docs/migration/` | Original migration notes and patch reports, retained for historical reference |

See `frontend/README.md` for current frontend behavior and `backend/README.md` for API routes. The frontend uses authenticated REST requests and periodically refreshes bookings and notifications. The backend also includes its Socket.IO gateway.
