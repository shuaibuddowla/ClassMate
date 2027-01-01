"use client";

import { useEffect, useState } from "react";
import { LoaderCircle, LogIn } from "lucide-react";
import { supabase } from "@/lib/api";

export default function ProtectedFolderSharePage() {
  const [checking, setChecking] = useState(true);
  const [signingIn, setSigningIn] = useState(false);
  const [error, setError] = useState("");
  const [folderLabel, setFolderLabel] = useState("shared folder");

  useEffect(() => {
    let active = true;

    async function run() {
      try {
        const sp = new URLSearchParams(window.location.search);
        const tab = sp.get("tab") === "archive" ? "archive" : "question-bank";
        const term = sp.get("term") || "";
        const course = sp.get("course") || "";
        const title = sp.get("title") || "";
        const batch = sp.get("batch") || "";

        if (active) {
          setFolderLabel(
            title || (tab === "archive" ? "CSE Archive folder" : "Question Bank folder"),
          );
        }

        const client = supabase();
        const { data } = await client.auth.getSession();
        if (!data?.session) {
          if (active) setChecking(false);
          return;
        }

        // Signed in — store exact destination and jump directly into the app folder!
        try {
          if (tab === "question-bank") {
            if (term) sessionStorage.setItem("cm_qb_term", term);
            if (course) sessionStorage.setItem("cm_qb_course", course);
          } else {
            if (term) sessionStorage.setItem("cm_archive_term", term);
            if (course) sessionStorage.setItem("cm_archive_course", course);
            if (title) sessionStorage.setItem("cm_archive_course_title", title);
            if (batch) sessionStorage.setItem("cm_archive_batch", batch);
          }
        } catch {}

        window.location.replace(tab === "archive" ? "/#archive" : "/#question-bank");
      } catch (err: any) {
        if (active) {
          setError(err?.message || "Could not verify your session.");
          setChecking(false);
        }
      }
    }

    void run();
    return () => {
      active = false;
    };
  }, []);

  const handleSignIn = async () => {
    setSigningIn(true);
    setError("");
    try {
      sessionStorage.setItem(
        "classmate:return-to",
        `${window.location.pathname}${window.location.search}`,
      );
      const { error: authErr } = await supabase().auth.signInWithOAuth({
        provider: "google",
        options: {
          redirectTo: `${window.location.origin}/auth/callback`,
        },
      });
      if (authErr) throw authErr;
    } catch (err: any) {
      setError(err?.message || "Could not start Google sign-in.");
      setSigningIn(false);
    }
  };

  return (
    <main
      style={{
        minHeight: "100dvh",
        display: "flex",
        alignItems: "center",
        justifyContent: "center",
        padding: "24px 16px",
        background: "var(--bg, #eef1f6)",
        color: "var(--text, #0b0f19)",
      }}
    >
      <div
        className="card"
        style={{
          width: "100%",
          maxWidth: "460px",
          padding: "30px 24px 24px",
          borderRadius: "22px",
          border: "1px solid var(--border)",
          background: "var(--card, #ffffff)",
          boxShadow: "0 16px 44px -18px rgba(15, 23, 42, 0.16)",
          display: "flex",
          flexDirection: "column",
          alignItems: "center",
          textAlign: "center",
          gap: "14px",
        }}
      >
        {checking ? (
          <>
            <LoaderCircle size={26} className="spin" style={{ color: "var(--primary)" }} />
            <p style={{ margin: 0, fontSize: "13.5px", color: "var(--muted)" }}>
              Opening {folderLabel}…
            </p>
          </>
        ) : (
          <>
            <img
              src="/logo.png"
              alt="ClassMate"
              width={60}
              height={60}
              style={{
                borderRadius: "16px",
                boxShadow: "0 8px 20px -8px rgba(79, 70, 229, 0.45)",
              }}
            />
            <div>
              <h1 style={{ margin: 0, fontSize: "21px", fontWeight: 800, letterSpacing: "-0.025em" }}>
                Sign in required
              </h1>
              <p
                style={{
                  margin: "8px 0 0",
                  fontSize: "13.5px",
                  lineHeight: 1.5,
                  color: "var(--muted)",
                  maxWidth: "340px",
                }}
              >
                Please sign in with your university Google account to open <strong>{folderLabel}</strong>.
              </p>
            </div>
            {error && (
              <div
                style={{
                  width: "100%",
                  padding: "9px 12px",
                  borderRadius: "10px",
                  background: "rgba(239, 68, 68, 0.1)",
                  color: "#ef4444",
                  fontSize: "12.5px",
                }}
              >
                {error}
              </div>
            )}
            <button
              type="button"
              className="primary"
              onClick={() => void handleSignIn()}
              disabled={signingIn}
              style={{
                width: "100%",
                height: "44px",
                borderRadius: "12px",
                fontSize: "14px",
                fontWeight: 700,
              }}
            >
              {signingIn ? <LoaderCircle size={16} className="spin" /> : <LogIn size={16} />}
              <span>{signingIn ? "Redirecting to sign in…" : "Sign in to ClassMate"}</span>
            </button>
            <a
              href="/"
              style={{ fontSize: "12.5px", fontWeight: 600, color: "var(--muted)", textDecoration: "none" }}
            >
              Go to ClassMate Home
            </a>
          </>
        )}
      </div>
    </main>
  );
}
