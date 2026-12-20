# DeskDrop staging

Use a dedicated MongoDB Atlas database for staging. Give the staging application a database user with access to that database and allow connections from the Render service's outbound IP ranges. Store the connection string in Render as a secret.

## Render API

Create a Docker Web Service from the DeskDrop GitHub repo. Use `backend` as the root directory, `./Dockerfile` as the Dockerfile path, and `/actuator/health` as the health check path. Render supplies `PORT`. Set the following environment variables in Render.

| Variable | Staging value |
| --- | --- |
| `MONGO_URI` | Atlas connection string with the staging database name in the URI |
| `JWT_SECRET` | A dedicated random value, such as the output of `openssl rand -hex 32` |
| `CLIENT_URL` | The exact HTTPS origin of the staging frontend, without a trailing slash |
| `FRONTEND_URL` | The same frontend origin |
| `SOCKET_ENABLED` | `false`. The React app refreshes booking and notification data via HTTP. |

## Vercel frontend

Import the same repo, select `frontend` as the root directory, and choose the Vite preset. Use Node.js 22, `npm run build`, and `dist` as the output directory. Set `VITE_API_BASE_URL` for the staging deployment to the Render service's HTTPS origin followed by `/api`. Vite reads this value at build time, so redeploy the frontend after changing it. Set Render's `CLIENT_URL` and `FRONTEND_URL` once you have the final frontend hostname.

## Staging acceptance

1. Confirm that the Render service reports healthy and the Vercel frontend shows the DeskDrop sign-in screen.
2. Create a test workspace and add a bookable resource. Use two test accounts in the same workspace and submit the same slot concurrently. Verify that exactly one booking is confirmed.
3. Verify check-in and check-out on an active booking, cancellation on a separate booking, and that notification history updates.
4. Record the tested commit SHA before promoting the release. Keep the staging database and secrets separate from production.
