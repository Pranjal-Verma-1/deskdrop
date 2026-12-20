# DeskDrop frontend

A responsive React 19 and Vite frontend for the DeskDrop Spring Boot API. Extract the `frontend` directory alongside the migration project's `backend` directory.

## Run the demo

Use Node.js 20.19+ or 22.12+.

```sh
cd frontend
npm ci
npm run dev
```

Open the URL printed by Vite. With no API URL configured, DeskDrop opens a sample workspace. Demo bookings, notifications, and saved resources persist in the browser. The app includes a searchable resource directory, status and category filters, reservations, cancellation, check-in, check-out, and booking history. Use Ctrl+K or Command+K for workspace search.

## Connect the Spring backend

Start the backend and MongoDB using the migration project's setup. From the frontend directory run the following command, then restart Vite.

```sh
cp .env.example .env.local
```

The example points `VITE_API_BASE_URL` to `http://localhost:8080/api`. Set it to the full HTTPS API URL for a deployed backend. Configure the backend's `CLIENT_URL` to match the frontend origin. Vite reads the API URL at build time.

In connected mode, sign in or create an account and workspace. Owners and administrators can add resources from the directory. Members with multiple organizations can switch using the workspace selector. The client sends the authenticated user's token and selected organization with API requests. It checks availability before reserving and shows booking conflicts returned by Spring. Reservations and notifications refresh after actions, on window focus, and every 45 seconds while visible. Bookmarks are browser-local and scoped to the account and workspace.

## Build and test

```sh
npm test
npm run build
npm run preview
```

Serve the generated `dist` directory at the root of your static host. Keep the API URL empty to publish the demo. To use a different API URL, rebuild with the new value.

## Design and assets

The workspace search draws on the action search bar in Kokonut UI. The dialog, filter, and card transitions use patterns from Animate UI and Motion. Reduced-motion preferences are respected.

- https://kokonutui.pro/docs/components/action-search-bar
- https://animate-ui.com/docs/primitives/radix-ui/popover
- https://motion.dev/examples

The workstation illustration was generated for DeskDrop. Catalog photography is bundled locally from Unsplash. Icons are Lucide and the typeface is DM Sans.
