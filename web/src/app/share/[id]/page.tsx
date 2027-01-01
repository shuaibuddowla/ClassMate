"use client";

import { useEffect, useState } from "react";
import { useParams } from "next/navigation";
import {
  ArrowRight,
  Check,
  Copy,
  Download,
  ExternalLink,
  FileText,
  LoaderCircle,
  LogIn,
} from "lucide-react";
import {
  downloadFile,
  isGoogleDriveFolderUrl,
  openFile,
  supabase,
  type Row,
} from "@/lib/api";
import { formatYearSemesterShort } from "@/lib/academic-term";

function formatFileSize(bytes?: number | null): string {
  const n = Number(bytes || 0);
  if (!n || n <= 0) return "";
  if (n >= 1024 * 1024) return `${(n / (1024 * 1024)).toFixed(1)} MB`;
  return `${Math.ceil(n / 1024)} KB`;
}

export default function ProtectedSharePage() {
  const params = useParams<{ id: string }>();
  const id = String(params?.id || "").trim();

  const [checking, setChecking] = useState(true);
  const [signedIn, setSignedIn] = useState(false);
  const [signingIn, setSigningIn] = useState(false);
  const [file, setFile] = useState<Row | null>(null);
  const [error, setError] = useState<string>("");
  const [busyAction, setBusyAction] = useState<"open" | "download" | null>(null);
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    let active = true;

    async function load() {
      try {
        if (!id || !/^[a-zA-Z0-9_-]{1,128}$/.test(id)) {
          if (active) {
            setError("This share link is invalid.");
            setChecking(false);
          }
          return;
        }

        const client = supabase();
        const { data: sessionData } = await client.auth.getSession();
        if (!sessionData?.session) {
          if (active) {
            setSignedIn(false);
            setChecking(false);
          }
          return;
        }

        if (active) setSignedIn(true);

        const isUuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(id);
        let q = client
          .schema("classmate")
          .from("file_metadata")
          .select(
            "id,title,category,semester_number,archive_batch_number,size_bytes,mime_type,link_url,file_type,created_at,slug",
          )
          .eq("status", "active");
        q = isUuid ? q.eq("id", id) : q.eq("slug", id);

        const { data, error: fetchErr } = await q.maybeSingle();
        if (fetchErr) throw fetchErr;
        if (!data) {
          if (active) {
            setError("This file could not be found or has been removed.");
            setChecking(false);
          }
          return;
        }

        if (active) {
          setFile(data as Row);
          setChecking(false);
        }
      } catch (err: any) {
        if (active) {
          setError(err?.message || "Could not load this shared file.");
          setChecking(false);
        }
      }
    }

    void load();
    return () => {
      active = false;
    };
  }, [id]);

  const handleSignIn = async () => {
    setSigningIn(true);
    setError("");
    try {
      sessionStorage.setItem("classmate:return-to", `/share/${id}`);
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

  const handleOpen = async () => {
    if (!file) return;
    setBusyAction("open");
    setError("");
    try {
      await openFile(file);
    } catch (err: any) {
      setError(err?.message || "Could not open this file.");
    } finally {
      setBusyAction(null);
    }
  };

  const handleDownload = async () => {
    if (!file) return;
    setBusyAction("download");
    setError("");
    try {
      await downloadFile(file);
    } catch (err: any) {
      setError(err?.message || "Could not download this file.");
    } finally {
      setBusyAction(null);
    }
  };

  const handleCopy = async () => {
    try {
      await navigator.clipboard?.writeText(window.location.href);
      setCopied(true);
      setTimeout(() => setCopied(false), 1800);
    } catch {}
  };

  const handleOpenInApp = () => {
    if (!file) {
      window.location.href = "/";
      return;
    }
    const isQuestion = file.category === "questions";
    try {
      if (isQuestion) {
        if (file.semester_number) {
          sessionStorage.setItem("cm_qb_term", String(file.semester_number));
        }
        window.location.href = "/#question-bank";
      } else {
        if (file.semester_number) {
          sessionStorage.setItem("cm_archive_term", String(file.semester_number));
        }
        window.location.href = "/#archive";
      }
    } catch {
      window.location.href = isQuestion ? "/#question-bank" : "/#archive";
    }
  };

  const isDriveFolder = Boolean(
    file?.link_url && isGoogleDriveFolderUrl(String(file.link_url)),
  );
  const sizeLabel = formatFileSize(file?.size_bytes);
  const metaParts = [
    sizeLabel,
    file?.semester_number ? formatYearSemesterShort(Number(file.semester_number)) : "",
    file?.archive_batch_number ? `Batch ${file.archive_batch_number}` : "",
  ].filter(Boolean);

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
          padding: signedIn && file ? "22px 22px 18px" : "30px 24px 24px",
          borderRadius: "22px",
          border: "1px solid var(--border)",
          background: "var(--card, #ffffff)",
          boxShadow: "0 16px 44px -18px rgba(15, 23, 42, 0.16)",
          display: "flex",
          flexDirection: "column",
          gap: "16px",
        }}
      >
        {checking ? (
          <div style={{ display: "flex", flexDirection: "column", alignItems: "center", gap: "12px", padding: "18px 0" }}>
            <LoaderCircle size={26} className="spin" style={{ color: "var(--primary)" }} />
            <p style={{ margin: 0, fontSize: "13.5px", color: "var(--muted)" }}>
              Checking your ClassMate session…
            </p>
          </div>
        ) : !signedIn ? (
          /* Sign-in required — ClassMate logo ONLY (no lock icon) */
          <div style={{ display: "flex", flexDirection: "column", alignItems: "center", textAlign: "center", gap: "14px" }}>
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
                Please sign in with your university Google account to open this shared Question Bank or Archive file.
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
          </div>
        ) : error && !file ? (
          <div style={{ display: "flex", flexDirection: "column", alignItems: "center", textAlign: "center", gap: "12px", padding: "8px 0" }}>
            <h1 style={{ margin: 0, fontSize: "19px", fontWeight: 800 }}>Resource unavailable</h1>
            <p style={{ margin: 0, fontSize: "13.5px", color: "var(--muted)" }}>{error}</p>
            <a
              href="/"
              className="primary"
              style={{
                textDecoration: "none",
                padding: "10px 18px",
                borderRadius: "12px",
                fontSize: "13.5px",
                fontWeight: 700,
              }}
            >
              Back to ClassMate
            </a>
          </div>
        ) : (
          /* Signed-in file card — clean Google Drive-style layout, NO ClassMate logo */
          file && (
            <>
              <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", gap: "10px" }}>
                <div style={{ display: "flex", alignItems: "center", gap: "10px" }}>
                  <span
                    style={{
                      width: "40px",
                      height: "40px",
                      borderRadius: "12px",
                      background: "color-mix(in srgb, var(--primary) 12%, transparent)",
                      color: "var(--primary)",
                      display: "inline-flex",
                      alignItems: "center",
                      justifyContent: "center",
                      flexShrink: 0,
                    }}
                  >
                    <FileText size={20} />
                  </span>
                  <span
                    style={{
                      fontSize: "11px",
                      fontWeight: 700,
                      letterSpacing: "0.06em",
                      textTransform: "uppercase",
                      color: "var(--primary)",
                      background: "color-mix(in srgb, var(--primary) 10%, transparent)",
                      padding: "4px 10px",
                      borderRadius: "999px",
                    }}
                  >
                    {file.category === "questions" ? "Question Bank" : "CSE Archive"}
                  </span>
                </div>
                <button
                  type="button"
                  onClick={() => void handleCopy()}
                  aria-label="Copy link"
                  title="Copy link"
                  style={{
                    minHeight: "34px",
                    height: "34px",
                    padding: "0 10px",
                    borderRadius: "10px",
                    border: "1px solid var(--border)",
                    background: "var(--soft)",
                    color: copied ? "#10b981" : "var(--muted)",
                    fontSize: "12px",
                    fontWeight: 600,
                  }}
                >
                  {copied ? <Check size={14} /> : <Copy size={14} />}
                  <span>{copied ? "Copied" : "Copy"}</span>
                </button>
              </div>

              <div style={{ textAlign: "left" }}>
                <h1
                  style={{
                    margin: 0,
                    fontSize: "19px",
                    fontWeight: 800,
                    lineHeight: 1.32,
                    letterSpacing: "-0.02em",
                    wordBreak: "break-word",
                  }}
                >
                  {file.title}
                </h1>
                {metaParts.length > 0 && (
                  <p style={{ margin: "6px 0 0", fontSize: "12.5px", color: "var(--muted)", fontWeight: 500 }}>
                    {metaParts.join(" · ")}
                  </p>
                )}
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

              <div style={{ display: "flex", width: "100%", gap: "8px" }}>
                <button
                  type="button"
                  className="primary"
                  onClick={() => void handleOpen()}
                  disabled={busyAction !== null}
                  style={{ flex: 1, height: "42px", borderRadius: "12px", fontSize: "13.5px", fontWeight: 700 }}
                >
                  {busyAction === "open" ? <LoaderCircle size={15} className="spin" /> : <ExternalLink size={15} />}
                  <span>Open</span>
                </button>
                {!isDriveFolder && (
                  <button
                    type="button"
                    onClick={() => void handleDownload()}
                    disabled={busyAction !== null}
                    style={{
                      flex: 1,
                      height: "42px",
                      borderRadius: "12px",
                      fontSize: "13.5px",
                      fontWeight: 700,
                      border: "1px solid var(--border)",
                      background: "var(--soft)",
                      color: "var(--text)",
                    }}
                  >
                    {busyAction === "download" ? <LoaderCircle size={15} className="spin" /> : <Download size={15} />}
                    <span>Download</span>
                  </button>
                )}
              </div>

              <div
                style={{
                  borderTop: "1px solid var(--border)",
                  paddingTop: "12px",
                  display: "flex",
                  justifyContent: "flex-end",
                }}
              >
                <button
                  type="button"
                  onClick={handleOpenInApp}
                  style={{
                    minHeight: "30px",
                    height: "30px",
                    padding: "0 4px",
                    background: "transparent",
                    color: "var(--primary)",
                    fontSize: "12.5px",
                    fontWeight: 700,
                    gap: "5px",
                  }}
                >
                  <span>
                    {file.category === "questions"
                      ? "Open in Question Bank"
                      : "Open in CSE Archive"}
                  </span>
                  <ArrowRight size={14} />
                </button>
              </div>
            </>
          )
        )}
      </div>
    </main>
  );
}
