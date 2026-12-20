export const apiBase = (import.meta.env.VITE_API_BASE_URL || "").replace(
  /\/+$/,
  "",
);
export function createClient(base, token, orgId, onUnauthorized) {
  return async (path, method = "GET", body) => {
    const headers = { Accept: "application/json" };
    if (body) headers["Content-Type"] = "application/json";
    if (token) headers.Authorization = "Bearer " + token;
    if (orgId) headers["x-organization-id"] = orgId;
    let response;
    try {
      response = await fetch(base + path, {
        method,
        headers,
        body: body ? JSON.stringify(body) : undefined,
        signal: AbortSignal.timeout(15000),
      });
    } catch {
      throw Error(
        "Could not reach DeskDrop. Check your connection and try again.",
      );
    }
    let envelope;
    try {
      envelope = await response.json();
    } catch {
      throw Error("The DeskDrop API returned an unreadable response.");
    }
    if (!response.ok || !envelope.success) {
      if (response.status === 401 && token) onUnauthorized?.();
      throw Error(
        envelope.message || "DeskDrop could not complete this request.",
      );
    }
    return envelope.data;
  };
}
