"use client";
import { useEffect } from "react";

const RELOAD_GUARD_KEY = "classmate:sw-reloaded-at";
const RELOAD_COOLDOWN_MS = 15_000;
const CHECK_INTERVAL_MS = 5 * 60_000;

function isUserBusy(): boolean {
  if (typeof document === "undefined") return false;
  const active = document.activeElement as HTMLElement | null;
  if (active) {
    const tag = active.tagName;
    if (
      tag === "INPUT" ||
      tag === "TEXTAREA" ||
      tag === "SELECT" ||
      active.isContentEditable
    ) {
      return true;
    }
  }
  return Boolean(document.querySelector('[role="dialog"], .modal-backdrop'));
}

function reloadOnceSafely() {
  try {
    const last = Number(sessionStorage.getItem(RELOAD_GUARD_KEY) || "0");
    if (Date.now() - last < RELOAD_COOLDOWN_MS) return;
    sessionStorage.setItem(RELOAD_GUARD_KEY, String(Date.now()));
  } catch {
    // sessionStorage may be unavailable in restricted contexts
  }
  window.location.reload();
}

/**
 * Industry-standard silent auto-update for deployed web builds.
 * - Navigation requests use `cache: "no-store"` in the service worker so new visits
 *   and manual refreshes always receive the latest release immediately.
 * - While a tab stays open, checks for a new service worker on focus, reconnect, and
 *   periodically every 5 minutes.
 * - When a new build activates, reloads automatically as soon as the user isn't
 *   actively editing a form or modal (with a cooldown guard against reload loops).
 */
export function AppUpdate() {
  useEffect(() => {
    if (!("serviceWorker" in navigator)) return;
    const workers = navigator.serviceWorker;
    let hadController = Boolean(workers.controller);
    let registration: ServiceWorkerRegistration | undefined;
    let pendingReload = false;
    let live = true;

    const flushPendingReload = () => {
      if (!pendingReload || document.visibilityState !== "visible") return;
      if (!isUserBusy()) {
        pendingReload = false;
        reloadOnceSafely();
      }
    };

    const onControllerChange = () => {
      if (!hadController) {
        hadController = true;
        return;
      }
      if (!isUserBusy() && document.visibilityState === "visible") {
        reloadOnceSafely();
      } else {
        pendingReload = true;
      }
    };

    const checkForUpdate = () => {
      if (document.visibilityState === "visible" && navigator.onLine) {
        void registration?.update().catch(() => {});
        flushPendingReload();
      }
    };

    const interval = window.setInterval(checkForUpdate, CHECK_INTERVAL_MS);
    workers.addEventListener("controllerchange", onControllerChange);
    document.addEventListener("visibilitychange", checkForUpdate);
    document.addEventListener("focusout", flushPendingReload);
    window.addEventListener("online", checkForUpdate);

    void workers
      .register("/sw.js", { updateViaCache: "none" })
      .then((reg) => {
        if (!live) return;
        registration = reg;
        checkForUpdate();
      })
      .catch(() => {});

    return () => {
      live = false;
      window.clearInterval(interval);
      workers.removeEventListener("controllerchange", onControllerChange);
      document.removeEventListener("visibilitychange", checkForUpdate);
      document.removeEventListener("focusout", flushPendingReload);
      window.removeEventListener("online", checkForUpdate);
    };
  }, []);

  return null;
}
