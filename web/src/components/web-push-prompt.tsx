"use client";

import { useEffect, useState } from "react";
import { Bell } from "lucide-react";
import { enablePush } from "@/lib/push";

const DISMISS_KEY = "classmate:web-push-prompt-dismissed";

export function WebPushPrompt({ userId }: { userId?: string }) {
  const [visible, setVisible] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!userId) return;
    if (typeof window === "undefined") return;
    if (!("Notification" in window) || !("serviceWorker" in navigator)) return;
    if (Notification.permission !== "default") return;
    if (sessionStorage.getItem(DISMISS_KEY) === "1") return;

    const timer = window.setTimeout(() => setVisible(true), 2200);
    return () => window.clearTimeout(timer);
  }, [userId]);

  if (!visible || !userId) return null;

  const handleEnable = async () => {
    setBusy(true);
    setError(null);
    try {
      await enablePush(userId, () => setVisible(false));
      setVisible(false);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not enable notifications.");
    } finally {
      setBusy(false);
    }
  };

  const handleDismiss = () => {
    try {
      sessionStorage.setItem(DISMISS_KEY, "1");
    } catch {}
    setVisible(false);
  };

  return (
    <div className="cm-web-push-banner" role="dialog" aria-label="Enable notifications">
      <span
        style={{
          width: 34,
          height: 34,
          borderRadius: 10,
          background: "rgba(37, 99, 235, 0.14)",
          color: "#2563eb",
          display: "inline-flex",
          alignItems: "center",
          justifyContent: "center",
          flexShrink: 0,
        }}
      >
        <Bell size={18} />
      </span>
      <div style={{ flex: 1, minWidth: 0 }}>
        <strong style={{ display: "block", fontSize: "0.84rem", color: "var(--text)" }}>
          Stay updated
        </strong>
        <span style={{ display: "block", fontSize: "0.74rem", color: "var(--muted)", lineHeight: 1.25 }}>
          {error || "Get notice, class & test alerts even when ClassMate is closed."}
        </span>
      </div>
      <button type="button" className="cm-push-dismiss" onClick={handleDismiss} disabled={busy}>
        Later
      </button>
      <button type="button" className="cm-push-allow" onClick={handleEnable} disabled={busy}>
        {busy ? "Turning on…" : "Turn On"}
      </button>
    </div>
  );
}
