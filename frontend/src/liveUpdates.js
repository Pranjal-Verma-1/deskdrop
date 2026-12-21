import { useEffect } from "react";

export function useLiveUpdates(base, token, organizationId, refresh) {
  useEffect(() => {
    if (!base || !token || !organizationId) return;
    let connection, retry, debounce;
    function refreshSoon() {
      clearTimeout(debounce);
      debounce = setTimeout(refresh, 200);
    }
    async function connect() {
      if (document.hidden || connection) return;
      const controller = new AbortController();
      connection = controller;
      let retryAfter = 5000;
      try {
        const response = await fetch(base + "/workspace/events", {
          headers: { Authorization: "Bearer " + token, "x-organization-id": organizationId },
          signal: controller.signal,
        });
        if (!response.ok || !response.body) {
          retryAfter = 45000;
          return;
        }
        const reader = response.body.pipeThrough(new TextDecoderStream()).getReader();
        let buffer = "";
        for (;;) {
          const { done, value } = await reader.read();
          if (done) break;
          buffer += value.replace(/\r/g, "");
          const frames = buffer.split("\n\n");
          buffer = frames.pop();
          if (frames.some((frame) => /^data: *refresh$/m.test(frame)))
            refreshSoon();
        }
        retryAfter = 1000;
      } catch {
        // Periodic refresh still runs if a host or network cannot stream events.
      } finally {
        if (connection === controller) connection = null;
        if (!controller.signal.aborted) retry = setTimeout(connect, retryAfter);
      }
    }
    function stop() {
      connection?.abort();
      connection = null;
      clearTimeout(retry);
      clearTimeout(debounce);
    }
    function visibilityChanged() {
      if (document.hidden) stop();
      else { refreshSoon(); connect(); }
    }
    document.addEventListener("visibilitychange", visibilityChanged);
    connect();
    return () => {
      stop();
      document.removeEventListener("visibilitychange", visibilityChanged);
    };
  }, [base, token, organizationId, refresh]);
}
