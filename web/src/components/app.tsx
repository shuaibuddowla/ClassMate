"use client";
import { academicSession, sessionEnd } from "@/lib/academic-session";
import {
  ResizeHandle,
  usePanelWidths,
  type ResizeHandleProps,
} from "./panel-resize";
import { useEffect, useState, useRef, lazy, Suspense } from "react";
import { AndroidDownload } from "./android-download";
import { AboutDeveloper } from "./about-developer";
import { OrbitLogo } from "./orbit-logo";
import { InstallProvider, InstallWebApp } from "./install-web-app";
import { AppUpdate } from "./app-update";
import { AndroidInstallPopup } from "./android-install-popup";
import {
  QueryClient,
  QueryClientProvider,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";
import {
  CalendarDays,
  Timer,
  Bell,
  BookOpen,
  Users,
  User,
  Settings,
  LogOut,
  WifiOff,
  ArrowRight,
  Smartphone,
  Info,
  Lock,
  QrCode,
  Radio,
  ArrowLeft,
  ChevronRight,
  Bus,
  CircleHelp,
  GraduationCap,
  ShieldAlert,
  Menu,
  Sun,
  Moon,
} from "lucide-react";
import { supabase, configured, rpc, rows, openFile, type Row } from "@/lib/api";
import {
  clearAcademic,
  clearIdentity,
  offlineIdentity,
  saveIdentity,
  readAcademic,
} from "@/lib/cache";
import { Avatar, ErrorBox, Form, Modal, Skeleton } from "./ui";
import { Schedule } from "./schedule";
import { Upcoming } from "./upcoming";
import { useAcademic } from "@/lib/queries";
import { Notices, NoticeDetailModal } from "./notices";
import { Library } from "./library";
import { Friends } from "./friends";
import { TeachersDirectory } from "./teachers-directory";
import { Profile, ProfileForm } from "./profile";
import { HamburgerDrawer } from "./hamburger-drawer";
import { BatchFund } from "./batch-fund";
import { BloodNetwork } from "./blood-network";
import { enablePush, removePush, restorePush, syncPushIdentity } from "@/lib/push";
import { trackEvent, trackUser, trackUserProperties } from "@/lib/analytics";
const ClassMateAI = lazy(() => import("./classmate-ai"));
const Manage = lazy(() => import("./manage"));
const TeacherAttendance = lazy(() => import("./teacher-attendance"));
const AdminAttendance = lazy(() => import("./admin-attendance"));
import dynamic from "next/dynamic";
const Transit = dynamic(() => import("./transit").then((m) => m.Transit), {
  ssr: false,
});

export type Context = {
  user: string;
  profile: Row;
  batch: string;
  batchInfo: Row;
  owner: boolean;
  courses: Row[];
  refreshProfile: (p: Row) => void;
  manage: () => void;
  leaveManage?: () => void;
  active?: boolean;
  ai?: () => void;
  batches?: Row[];
  changeBatch?: (batch: string) => void;
  manageAttendance?: () => void;
  transit?: () => void;
  teachers?: () => void;
  openDrawer?: () => void;
  openBatchFund?: () => void;
};
const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 120_000,
      gcTime: 10 * 60 * 1000,
      retry: 1,
      refetchOnWindowFocus: false,
      refetchOnReconnect: true,
    },
  },
});
export default function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <InstallProvider>
        <AppUpdate />
        <SessionApp />
      </InstallProvider>
    </QueryClientProvider>
  );
}
function GoogleIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" aria-hidden="true" style={{ flexShrink: 0 }}>
      <path
        fill="#4285F4"
        d="M23.745 12.27c0-.7-.06-1.4-.19-2.07H12v4.51h6.6c-.29 1.52-1.14 2.82-2.4 3.68v3.05h3.88c2.27-2.09 3.665-5.17 3.665-9.17z"
      />
      <path
        fill="#34A853"
        d="M12 24c3.24 0 5.95-1.08 7.93-2.91l-3.88-3.05c-1.08.72-2.45 1.16-4.05 1.16-3.12 0-5.77-2.1-6.72-4.93H1.25v3.15C3.26 21.36 7.33 24 12 24z"
      />
      <path
        fill="#FBBC05"
        d="M5.28 14.27c-.25-.72-.38-1.49-.38-2.27s.13-1.55.38-2.27V6.58H1.25C.45 8.18 0 9.99 0 12s.45 3.82 1.25 5.42l4.03-3.15z"
      />
      <path
        fill="#EA4335"
        d="M12 4.75c1.77 0 3.35.61 4.6 1.8l3.42-3.42C17.95 1.19 15.24 0 12 0 7.33 0 3.26 2.64 1.25 6.58l4.03 3.15c.95-2.83 3.6-4.98 6.72-4.98z"
      />
    </svg>
  );
}
function CalendarTileIcon() {
  return (
    <svg width="32" height="32" viewBox="0 0 36 36" fill="none" aria-hidden="true">
      <rect x="4" y="7" width="28" height="25" rx="7" fill="#ffffff" />
      <rect x="4" y="7" width="28" height="8" rx="6" fill="#3b82f6" />
      <rect x="9" y="3.5" width="3.5" height="6.5" rx="1.75" fill="#1d4ed8" />
      <rect x="23.5" y="3.5" width="3.5" height="6.5" rx="1.75" fill="#1d4ed8" />
      <circle cx="10" cy="20" r="1.8" fill="#93c5fd" />
      <circle cx="18" cy="20" r="1.8" fill="#93c5fd" />
      <circle cx="26" cy="20" r="1.8" fill="#93c5fd" />
      <circle cx="10" cy="26" r="1.8" fill="#93c5fd" />
      <circle cx="18" cy="26" r="1.8" fill="#2563eb" />
      <circle cx="26" cy="26" r="1.8" fill="#93c5fd" />
    </svg>
  );
}
function MegaphoneTileIcon() {
  return (
    <svg width="32" height="32" viewBox="0 0 36 36" fill="none" aria-hidden="true">
      <path d="M8 21.5L8 14.5L14.5 13L24.5 8.5L24.5 27.5L14.5 23L8 21.5Z" fill="#f43f5e" />
      <path d="M24.5 10.5C26.5 12 28 15 28 18C28 21 26.5 24 24.5 25.5V10.5Z" fill="#fb7185" />
      <path d="M10 21.5V25C10 26.5 11.2 27.5 12.8 27.2C13.8 27 14.2 26 14.2 24.8V23" stroke="#e11d48" strokeWidth="2.2" strokeLinecap="round" />
      <circle cx="7" cy="18" r="2.5" fill="#fbbf24" />
    </svg>
  );
}
function BookTileIcon() {
  return (
    <svg width="32" height="32" viewBox="0 0 36 36" fill="none" aria-hidden="true">
      <path d="M5 11.5C5 10 6.5 9.2 8.5 9.6L17 11.5V26.5L8.5 24.5C6.5 24 5 25 5 26.5V11.5Z" fill="#10b981" />
      <path d="M31 11.5C31 10 29.5 9.2 27.5 9.6L19 11.5V26.5L27.5 24.5C29.5 24 31 25 31 26.5V11.5Z" fill="#059669" />
      <path d="M7 11L17 12.8V25.2L7 23.4V11Z" fill="#ffffff" opacity="0.9" />
      <path d="M29 11L19 12.8V25.2L29 23.4V11Z" fill="#f0fdf4" opacity="0.95" />
      <path d="M17 12V26.5" stroke="#047857" strokeWidth="1.5" />
    </svg>
  );
}
function SessionApp() {
  const [user, setUser] = useState<string | null>(null),
    [loading, setLoading] = useState(true),
    [profile, setProfile] = useState<Row | null>(null),
    [activeBan, setActiveBan] = useState<Row | null>(null),
    [error, setError] = useState<unknown>(null),
    [stage, setStage] = useState(""),
    [pushError, setPushError] = useState<unknown>(null),
    [enablingPush, setEnablingPush] = useState(false),
    [theme, setTheme] = useState("light"),
    [roleMode, setRoleMode] = useState<"student" | "faculty">("student"),
    [mobileLandingStep, setMobileLandingStep] = useState<"overview" | "signin">("overview");
  const qc = useQueryClient();
  const activeUser = useRef<string | null>(null);
  useEffect(() => {
    if (!user || !profile) return;
    let live = true;
    const refreshBan = () => rpc<Row | null>("active_student_ban").then((value) => { if (live) setActiveBan(value); }).catch(() => {});
    const timer = window.setInterval(refreshBan, 5000);
    return () => { live = false; window.clearInterval(timer); };
  }, [user, profile?.id]);
  useEffect(() => {
    const theme = localStorage.getItem("classmate:theme") || "light";
    setTheme(theme);
    if (!configured()) {
      setLoading(false);
      return;
    }
    const client = supabase();
    let live = true;
    if (!navigator.onLine) {
      const saved = offlineIdentity();
      if (saved) {
        activeUser.current = saved.id;
        setUser(saved.id);
        setProfile(saved);
        setLoading(false);
        return;
      }
    }
    client.auth
      .getSession()
      .then(async ({ data, error }) => {
        if (error) throw error;
        if (data.session && live) {
          await initialize(
            data.session.user.id,
            data.session.user.user_metadata,
          );
        } else if (live) setLoading(false);
      })
      .catch((e) => {
        setError(e);
        setLoading(false);
      });
    const { data } = client.auth.onAuthStateChange((event, session) => {
      if (event === "SIGNED_OUT") {
        qc.clear();
        setProfile(null);
        setUser(null);
        clearAcademic();
        clearIdentity();
        trackUser(null);
        trackEvent("logout");
      }
      if (event === "SIGNED_IN" && session) {
        if (activeUser.current && activeUser.current !== session.user.id) {
          qc.clear();
          clearAcademic();
          clearIdentity();
          location.reload();
          return;
        }
        setUser(session.user.id);
      }
    });
    async function initialize(id: string, metadata: Row = {}) {
      activeUser.current = id;
      try {
        const existing = await rows(
          "profiles",
          { id },
          "id,profile_completed_at,profile_remind_after",
        );
        let p: Row = {
          ...(await rpc("create_or_initialize_profile")),
          avatar_url: metadata.avatar_url || metadata.picture,
        };
        if (p.role === "student" && !p.department_id) {
          const emailLower = String(p.email || "").toLowerCase();
          const prefix = /^([a-z]+)[0-9]{2}[0-9]{3,4}@[a-z0-9.-]+\.ac\.bd$/.exec(emailLower)?.[1];
          if (prefix) {
            const matches = (
              await rows("departments", { is_active: true }, "id,email_prefix")
            ).filter((d) => d.email_prefix === prefix);
            if (matches.length === 1) {
              p = {
                ...(await rpc<Row>("complete_student_onboarding", {
                  selected_department: matches[0].id,
                })),
                avatar_url: p.avatar_url,
              };
            }
          }
        }
        if (sessionStorage.getItem("classmate:sign-in-mode") === "teacher" && p.role !== "teacher") {
          sessionStorage.removeItem("classmate:sign-in-mode");
          await client.auth.signOut({scope:"local"});
          throw new Error("This email is not approved as a teacher. Ask your administrator to approve your email and assign a course.");
        }
        sessionStorage.removeItem("classmate:sign-in-mode");
        if (!live) return;
        setUser(id);
        setProfile(p);
        trackUser(id);
        trackUserProperties({
          role: String(p.role || "student"),
          verification_status: String(p.verification_status || "pending"),
          batch: String(p.batch_id || ""),
        });
        trackEvent("login", { method: "oauth", role: p.role });
        const ban = await rpc<Row | null>("active_student_ban").catch(() => null);
        setActiveBan(ban);
        saveIdentity(p);
        const signed = new URL(location.href).searchParams.has("signedin");
        history.replaceState({}, "", location.pathname + location.hash);
        if (p.verification_status === "active") {
          if (existing.length === 0) setStage("account");
          else if (
            !p.profile_completed_at &&
            (!p.profile_remind_after ||
              new Date(p.profile_remind_after) < new Date())
          )
            setStage("profile");
          else if (
            "Notification" in window &&
            Notification.permission !== "granted" &&
            !sessionStorage.getItem("classmate:notif-dismissed")
          )
            setStage("notifications");
        }
      } catch (e) {
        setError(e);
      } finally {
        if (live) setLoading(false);
      }
    }
    return () => {
      live = false;
      data.subscription.unsubscribe();
    };
  }, [qc]);
  useEffect(() => {
    const media = matchMedia("(prefers-color-scheme: dark)");
    const apply = () => {
      const active =
        theme === "system"
          ? media.matches
            ? "dark"
            : "light"
          : theme;
      document.documentElement.dataset.theme = active;
      document
        .querySelectorAll('meta[name="theme-color"]')
        .forEach((meta) =>
          meta.setAttribute(
            "content",
            active === "dark" ? "#0a0a0c" : "#f4f7fc",
          ),
        );
    };
    apply();
    media.addEventListener("change", apply);
    localStorage.setItem("classmate:theme", theme);
    return () => media.removeEventListener("change", apply);
  }, [theme, user]);
  async function signOut() {
    await removePush(user || undefined, false).catch(() => {});
    clearAcademic();
    clearIdentity();
    qc.clear();
    await supabase().auth.signOut({ scope: "local" });
    setUser(null);
    setProfile(null);
    setStage("");
  }
  if (loading)
    return (
      <div
        className="boot boot-orbit"
        role="status"
        aria-label="Loading ClassMate"
      >
        <OrbitLogo />
        <ErrorBox error={error} />
      </div>
    );
  const handleGoogleSignIn = async () => {
    try {
      sessionStorage.setItem(
        "classmate:sign-in-mode",
        roleMode === "student" ? "student" : "teacher",
      );
      const { error } = await supabase().auth.signInWithOAuth({
        provider: "google",
        options: {
          redirectTo: `${location.origin}/auth/callback`,
          queryParams: {
            prompt: "select_account",
          },
        },
      });
      if (error) throw error;
    } catch (e) {
      setError(e);
    }
  };

  if (!user || !profile)
    return (
      <>
        {/* Desktop / Large Tablet Presentation (Visual Source of Truth) */}
        <div className="desktop-landing-root">
          <div className="desktop-bg-atmosphere" aria-hidden="true">
            <div className="desktop-faint-card faint-card-left" />
            <div className="desktop-faint-card faint-card-right" />
            <svg className="desktop-orbital-svg" viewBox="0 0 1440 900" fill="none">
              <path
                d="M 680 -60 C 820 180, 890 320, 920 480 C 950 640, 800 860, 480 940"
                stroke="url(#orbitGradient1)"
                strokeWidth="1.5"
                strokeDasharray="4 4"
                opacity="0.4"
              />
              <path
                d="M 120 720 C 340 680, 520 620, 680 660 C 840 700, 1020 840, 1260 920"
                stroke="url(#orbitGradient2)"
                strokeWidth="1.2"
                opacity="0.35"
              />
              <path
                d="M 520 220 C 640 280, 780 340, 820 440"
                stroke="rgba(147, 197, 253, 0.45)"
                strokeWidth="1.5"
              />
              <circle cx="890" cy="50" r="10" fill="rgba(59, 130, 246, 0.12)" />
              <circle cx="890" cy="50" r="4.5" fill="#3b82f6" />
              <circle cx="790" cy="380" r="12" fill="rgba(59, 130, 246, 0.15)" />
              <circle cx="790" cy="380" r="5" fill="#2563eb" />
              <defs>
                <linearGradient id="orbitGradient1" x1="0%" y1="0%" x2="100%" y2="100%">
                  <stop offset="0%" stopColor="#93c5fd" stopOpacity="0.2" />
                  <stop offset="50%" stopColor="#3b82f6" stopOpacity="0.5" />
                  <stop offset="100%" stopColor="#93c5fd" stopOpacity="0.1" />
                </linearGradient>
                <linearGradient id="orbitGradient2" x1="0%" y1="0%" x2="100%" y2="100%">
                  <stop offset="0%" stopColor="#bfdbfe" stopOpacity="0.1" />
                  <stop offset="60%" stopColor="#60a5fa" stopOpacity="0.45" />
                  <stop offset="100%" stopColor="#bfdbfe" stopOpacity="0.1" />
                </linearGradient>
              </defs>
            </svg>
          </div>

          <div className="desktop-landing-container">
            {/* Left Column: Hero Content */}
            <div className="desktop-hero-column">
              <div className="desktop-brand">
                <img src="/brand/classmate-sidebar-logo.png" alt="ClassMate logo" className="desktop-brand-symbol" />
                <strong className="desktop-brand-name">ClassMate</strong>
              </div>

              <span className="desktop-eyebrow">CAMPUS COMPANION • MBSTU</span>

              <h1 className="desktop-headline">
                <span className="desktop-headline-blue">Never miss</span> a class,
                <br />
                notice, or slide.
              </h1>

              <p className="desktop-description">
                Timetables, learning resources, and campus
                <br />
                updates, together in ClassMate.
              </p>

              <div className="desktop-pills">
                <span className="desktop-pill">📅 Live Routine</span>
                <span className="desktop-pill">📢 Verified Notices</span>
                <span className="desktop-pill">📚 Semester Library</span>
              </div>

              {/* 3D Hero Artwork Stage */}
              <div className="desktop-hero-stage">
                <div className="desktop-pedestal-outer" />
                <div className="desktop-pedestal-disc" />
                <img
                  src="/logo.png"
                  alt="ClassMate 3D Emblem"
                  className="desktop-hero-emblem"
                />

                <div className="desktop-floating-tile tile-calendar" aria-hidden="true" title="Live Routine">
                  <CalendarTileIcon />
                </div>

                <div className="desktop-floating-tile tile-megaphone" aria-hidden="true" title="Verified Notices">
                  <MegaphoneTileIcon />
                </div>

                <div className="desktop-floating-tile tile-book" aria-hidden="true" title="Semester Library">
                  <BookTileIcon />
                </div>
              </div>
            </div>

            {/* Right Column: Sign-in Panel */}
            <section className="desktop-signin-panel" aria-label="Sign in to ClassMate">
              <img src="/logo.png" alt="" className="desktop-panel-emblem" />
              <h2 className="desktop-panel-title">Sign in to ClassMate</h2>

              <div className="desktop-role-toggle" role="tablist" aria-label="Select role">
                <button
                  type="button"
                  role="tab"
                  aria-selected={roleMode === "student"}
                  className={`desktop-role-tab ${roleMode === "student" ? "active" : ""}`}
                  onClick={() => setRoleMode("student")}
                >
                  Student
                </button>
                <button
                  type="button"
                  role="tab"
                  aria-selected={roleMode === "faculty"}
                  className={`desktop-role-tab ${roleMode === "faculty" ? "active" : ""}`}
                  onClick={() => setRoleMode("faculty")}
                >
                  Faculty
                </button>
              </div>

              <ErrorBox error={error} />

              <button
                type="button"
                className="desktop-google-button"
                disabled={!configured()}
                onClick={handleGoogleSignIn}
              >
                <GoogleIcon />
                <span>Continue with Google</span>
              </button>

              <p className="desktop-requirement-capsule">
                <Lock size={12} aria-hidden="true" />
                <span>
                  {roleMode === "student"
                    ? "Requires university Google account"
                    : "Requires verified mail account"}
                </span>
              </p>

              <div className="desktop-install-action">
                <InstallWebApp />
              </div>

              <div className="desktop-panel-divider" />

              <nav className="desktop-panel-links" aria-label="About and policies">
                <a href="/about">About ClassMate</a>
                <a href="/privacy">Privacy Policy</a>
                <a href="/terms">Terms of Service</a>
              </nav>

              {!configured() && (
                <p className="desktop-unconfigured-note">
                  Server setup is required before sign-in is available.
                </p>
              )}
            </section>
          </div>
        </div>

        {/* Mobile Presentation — 100% untouched layout & styles */}
        <div className="landing-mobile-root">
          {mobileLandingStep === "overview" ? (
            <div className="mobile-landing-step mobile-landing-overview">
              <div className="mobile-overview-scroll">
                {/* Brand Header with 3D Emblem and ClassMate typography */}
                <div className="mobile-overview-brand-header">
                  <img src="/logo.png" alt="ClassMate emblem" className="mobile-overview-brand-emblem" />
                  <span className="mobile-overview-brand-text">ClassMate</span>
                </div>

                {/* Eyebrow */}
                <span className="mobile-overview-eyebrow">CAMPUS COMPANION</span>

                {/* Headline */}
                <h1 className="mobile-overview-headline">
                  <span className="mobile-headline-accent">Never miss</span> a class,<br />
                  notice, or slide.
                </h1>

                {/* University-wide Summary Description */}
                <p className="mobile-overview-desc">
                  Timetables, learning resources, and campus updates, together in ClassMate.
                </p>

                {/* 4 Feature Capability Cards */}
                <div className="mobile-feature-grid">
                  <div className="mobile-feature-card">
                    <div className="mobile-feature-head text-blue">
                      <CalendarTileIcon />
                      <strong>Live Routine</strong>
                    </div>
                    <p>Class timetables, university bus schedules &amp; academic calendar.</p>
                  </div>

                  <div className="mobile-feature-card">
                    <div className="mobile-feature-head text-amber">
                      <MegaphoneTileIcon />
                      <strong>Notices</strong>
                    </div>
                    <p>Instant class alerts and batch notices.</p>
                  </div>

                  <div className="mobile-feature-card">
                    <div className="mobile-feature-head text-emerald">
                      <BookTileIcon />
                      <strong>Resources</strong>
                    </div>
                    <p>Course materials, lecture slides &amp; question banks.</p>
                  </div>

                  <div className="mobile-feature-card">
                    <div className="mobile-feature-head text-purple">
                      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
                        <path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M22 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/>
                      </svg>
                      <strong>Batch Community</strong>
                    </div>
                    <p>Batch attendance records, funds, and announcements.</p>
                  </div>
                </div>

                {/* Continue to Sign In Button (Prominent, solid blue, fully visible above bottom bar) */}
                <button
                  type="button"
                  className="mobile-overview-continue-btn"
                  onClick={() => setMobileLandingStep("signin")}
                >
                  <span>Continue to Sign In</span>
                  <ChevronRight size={18} />
                </button>
              </div>
            </div>
          ) : (
            <div className="mobile-landing-step mobile-landing-signin">
              <div className="mobile-signin-modal card">
                {/* Top Header Row with Back Button */}
                <div className="mobile-signin-header-row">
                  <button
                    type="button"
                    className="mobile-signin-back-pill"
                    onClick={() => setMobileLandingStep("overview")}
                    aria-label="Back to overview"
                  >
                    <ArrowLeft size={15} />
                    <span>Overview</span>
                  </button>
                </div>

                {/* Centered Title & Subtitle (No logo per request) */}
                <div className="mobile-signin-hero">
                  <h2>Sign in to ClassMate</h2>
                  <p>Access your department routines, notices, and academic materials.</p>
                </div>

                {/* Role Switcher */}
                <div className="signin-role-toggle" role="tablist" aria-label="Select your role">
                  <button
                    type="button"
                    role="tab"
                    aria-selected={roleMode === "student"}
                    className={`role-tab ${roleMode === "student" ? "active" : ""}`}
                    onClick={() => setRoleMode("student")}
                  >
                    Student
                  </button>
                  <button
                    type="button"
                    role="tab"
                    aria-selected={roleMode === "faculty"}
                    className={`role-tab ${roleMode === "faculty" ? "active" : ""}`}
                    onClick={() => setRoleMode("faculty")}
                  >
                    Faculty
                  </button>
                </div>

                <ErrorBox error={error} />

                {/* Primary Google Button */}
                <button
                  type="button"
                  className="mobile-google-btn"
                  disabled={!configured()}
                  onClick={handleGoogleSignIn}
                >
                  <GoogleIcon />
                  <span>Continue with Google</span>
                </button>

                {/* Domain Requirement Pill */}
                <p className="role-requirement-note">
                  <Lock size={12} aria-hidden="true" />
                  <span>
                    {roleMode === "student"
                      ? "Requires university Google account"
                      : "Requires verified mail account"}
                  </span>
                </p>

                {/* Install Web App */}
                <InstallWebApp />

                <div className="mobile-signin-divider" />

                {/* Three public links */}
                <nav className="signin-public-links" aria-label="About and policies">
                  <a href="/about">About ClassMate</a>
                  <a href="/privacy">Privacy Policy</a>
                  <a href="/terms">Terms of Service</a>
                </nav>

                {!configured() && (
                  <p className="desktop-unconfigured-note">
                    Server setup is required before sign-in is available.
                  </p>
                )}
              </div>
            </div>
          )}
        </div>
      </>
    );
  if (profile.verification_status !== "active")
    return (
      <>
        <main className="boot">
        <h1>
          {!profile.department_id
            ? "Find your department"
            : "Your account is awaiting approval"}
        </h1>
        <p>
          {profile.rejection_reason ||
            "Your university identity determines your batch and access."}
        </p>
        {!profile.department_id && (
          <DepartmentOnboarding
            complete={(p) => {
              setProfile(p);
              if (p.verification_status === "active") setStage("account");
            }}
          />
        )}
        <ErrorBox error={error} />
        <button
          onClick={() =>
            rpc("create_or_initialize_profile").then(setProfile).catch(setError)
          }
        >
          Refresh status
        </button>
        <button onClick={signOut}>Sign out</button>
      </main>
      </>
    );
  if (activeBan) {
    const isPerm = Boolean(activeBan.ends_at && new Date(activeBan.ends_at).getFullYear() >= new Date().getFullYear() + 50);
    return <main className="ban-gate" role="alertdialog" aria-modal="true" aria-labelledby="ban-title" aria-describedby="ban-reason">
      <section className="ban-gate-card">
        <div className="ban-gate-emblem"><ShieldAlert size={30} strokeWidth={1.8}/></div>
        <span className="ban-gate-kicker">ACCOUNT ACCESS NOTICE</span>
        <h1 id="ban-title">{isPerm ? "Account permanently restricted" : "ClassMate access is paused"}</h1>
        <p className="ban-gate-intro">{isPerm ? "Your account has been permanently restricted by batch administration." : "Your account has a temporary restriction for this batch."}</p>
        <div className="ban-gate-reason"><span>REASON</span><p id="ban-reason">{activeBan.reason?.trim() || "No reason was provided. Please contact your batch representative for details."}</p></div>
        <div className="ban-gate-return"><span>ACCESS EXPECTED TO RETURN</span><strong>{isPerm ? "Permanent restriction · Access revoked indefinitely" : (activeBan.ends_at ? new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeStyle: "short", timeZone: "Asia/Dhaka" }).format(new Date(activeBan.ends_at)) + " (Bangladesh time)" : "When the restriction expires")}</strong></div>
        <div className="ban-gate-help"><strong>Need a review?</strong><span>Contact your batch CR or a ClassMate administrator. They can review or remove the restriction.</span></div>
        <div className="ban-gate-lock"><Lock size={15}/> This notice stays until access is restored.</div>
      </section>
    </main>;
  }
  return (
    <>
      <AndroidInstallPopup />
      <Home
        user={user}
        profile={profile}
        refreshProfile={setProfile}
        signOut={signOut}
        theme={theme}
        setTheme={setTheme}
      />

      {pushError && (
        <div className="push-feedback" role="status">
          <ErrorBox error={pushError} />
          <button className="text-button" onClick={() => setPushError(null)}>
            Dismiss
          </button>
        </div>
      )}
      {stage === "account" && (
        <Modal title="We found your account" close={() => setStage("profile")}>
          <Avatar name={profile.full_name} url={profile.avatar_url} />
          <h3>{profile.full_name}</h3>
          <dl>
            {(profile.role==="teacher" ? ["role"] : ["student_id", "academic_session", "role"]).map((key) => (
              <div key={key}>
                <dt>{key.replace("_", " ")}</dt>
                <dd>
                  {key === "academic_session"
                    ? academicSession(profile[key])
                    : (profile[key] ?? "—")}
                </dd>
              </div>
            ))}
          </dl>
          <p>
            {profile.role==="teacher" ? "Your teaching access comes from the courses assigned by your administrator." : "Your department and batch are assigned by the university account rules."}
          </p>
          <button className="primary wide" onClick={() => setStage("profile")}>
            Continue
          </button>
        </Modal>
      )}
      {stage === "profile" && (
        <Modal
          title="Complete your profile"
          close={() => {
            rpc("defer_profile_completion").then(setProfile).catch(setError);
            setStage("notifications");
          }}
        >
          <p>Help your batchmates find and contact you.</p>
          <ProfileForm
            profile={profile}
            done={(p) => {
              setProfile(p);
              setStage("notifications");
            }}
          />
          <button
            className="text-button"
            onClick={async () => {
              try {
                setProfile(await rpc("defer_profile_completion"));
                setStage("notifications");
              } catch (e) {
                setError(e);
              }
            }}
          >
            Remind me later
          </button>
        </Modal>
      )}
      {stage === "notifications" && (
        <Modal title="Stay up to date" close={() => setStage("")}>
          <p>
            Get timely notices for your batch, even when ClassMate is closed.
          </p>
          <ErrorBox error={error} />
          <button
            className="primary wide"
            disabled={enablingPush}
            onClick={async () => {
              setEnablingPush(true);
              try {
                setError(null);
                setPushError(null);
                await enablePush(profile.id, () => setStage(""));
              } catch (e) {
                if (
                  "Notification" in window &&
                  Notification.permission === "granted"
                )
                  setPushError(e);
                else setError(e);
              } finally {
                setEnablingPush(false);
              }
            }}
          >
            Enable notifications
          </button>
          <button
            className="text-button"
            onClick={() => {
              sessionStorage.setItem("classmate:notif-dismissed", "1");
              setStage("");
            }}
          >
            Not now
          </button>
        </Modal>
      )}
    </>
  );
}
function DepartmentOnboarding({ complete }: { complete: (p: Row) => void }) {
  const departments = useQuery({
    queryKey: ["departments"],
    queryFn: () => rows("departments", { is_active: true }),
  });
  return (
    <Form
      fields={[
        {
          name: "selected_department",
          label: "Department",
          required: true,
          options: (departments.data || []).map((d) => ({
            value: d.id,
            label: d.name,
          })),
        },
        {
          name: "entered_student_id",
          label: "Student ID (if your email cannot be parsed)",
        },
        {
          name: "entered_batch_number",
          label: "Batch (manual profiles only)",
          type: "number",
        },
        {
          name: "entered_session",
          label: "Session (e.g. 24-25; manual profiles only)",
        },
      ]}
      label="Find my batch"
      submit={async (d) =>
        complete(
          await rpc("complete_student_onboarding", {
            selected_department: d.selected_department,
            entered_student_id: d.entered_student_id || null,
            entered_batch_number: d.entered_batch_number
              ? Number(d.entered_batch_number)
              : null,
            entered_session: d.entered_session
              ? sessionEnd(d.entered_session)
              : null,
          }),
        )
      }
    />
  );
}
function TabDeck({
  tab,
  ctx,
  theme,
  setTheme,
  signOut,
  desktop,
  resizeNotices,
}: {
  resizeNotices: ResizeHandleProps;
  desktop: boolean;
  tab: string;
  ctx: Context;
  theme: string;
  setTheme: (s: string) => void;
  signOut: () => Promise<void>;
}) {
  const current =
    tab === "ai" && !ctx.ai
      ? "profile"
      : desktop && tab === "notices"
        ? "timetable"
        : tab;
  const rail = useRef<HTMLDivElement>(null);
  const [visited, setVisited] = useState(() => new Set([current]));
  useEffect(() => {
    setVisited((old) => new Set([...old, current]));
  }, [current]);
  useEffect(() => {
    const restore = () => {
      if (ctx.profile.role !== "teacher" && document.visibilityState === "visible") void restorePush(ctx.user).catch(() => {});
    };
    restore();
    window.addEventListener("online", restore);
    window.addEventListener("focus", restore);
    document.addEventListener("visibilitychange", restore);
    return () => {
      window.removeEventListener("online", restore);
      window.removeEventListener("focus", restore);
      document.removeEventListener("visibilitychange", restore);
    };
  }, [ctx.user, ctx.profile.role]);
  const render = (value: string) => {
    const active = { ...ctx, active: value === current };
    if (value === "profile")
      return (
        <Profile
          ctx={active}
          theme={theme}
          setTheme={setTheme}
          signOut={signOut}
        />
      );
    if (value === "teachers") return <TeachersDirectory ctx={active} />;
    if (value === "manage")
      return (
        <Suspense fallback={<Skeleton />}>
          <Manage
            ctx={active}
            back={() => {
              ctx.leaveManage?.();
            }}
          />
        </Suspense>
      );
    if (value === "transit")
      return (
        <Suspense fallback={<Skeleton />}>
          <Transit ctx={active} />
        </Suspense>
      );
    if (!ctx.batch)
      return (
        <div className="card">
          <h2>No running batch available</h2>
          <p>
            Contact your administrator or configure your academic structure.
          </p>
          {ctx.owner && <button onClick={ctx.manage}>Open Manage</button>}
        </div>
      );
    if (value === "ai")
      return (
        <Suspense fallback={<Skeleton />}>
          <ClassMateAI ctx={active} />
        </Suspense>
      );
    if (value === "admin-attendance") {
      return (
        <Suspense fallback={<Skeleton />}>
          <AdminAttendance ctx={active} />
        </Suspense>
      );
    }
    if (value === "attendance") {
      if (ctx.profile.role !== "teacher") {
        return <Schedule ctx={active} />;
      }
      return (
        <Suspense fallback={<Skeleton />}>
          <TeacherAttendance ctx={active} />
        </Suspense>
      );
    }
    return value === "timetable" ? (
      <Schedule ctx={active} />
    ) : value === "upcoming" ? (
      <Upcoming ctx={active} />
    ) : value === "notices" ? (
      <Notices ctx={active} />
    ) : value === "library" ? (
      <Library ctx={active} />
    ) : (
      <Friends ctx={active} />
    );
  };
  return (
    <div className={`tab-layout ${current === "transit" ? "is-transit-layout" : ""}`}>
      <div className={`primary-pane ${current === "transit" ? "is-transit-pane" : ""}`}>
        {Array.from(new Set([...visited, current]))
          .filter((value) => value !== "notices")
          .map((value) => (
            <section
              hidden={value !== current}
              key={value}
              className={value === "transit" ? "transit-tab-section" : undefined}
            >
              {render(value)}
            </section>
          ))}
      </div>
      <ResizeHandle {...resizeNotices} className="notices-resizer" />
      <div
        ref={rail}
        className={`notice-pane ${tab === "notices" ? "mobile-active" : ""}`}
        role="complementary"
        tabIndex={desktop ? 0 : -1}
        aria-label="Batch notices"
        
      >
        {ctx.batch ? (
          <Notices
            ctx={{ ...ctx, active: desktop || tab === "notices" }}
            scrollContainer={desktop ? rail : undefined}
          />
        ) : tab === "notices" ? (
          render("notices")
        ) : null}
      </div>
    </div>
  );
}
function Home({
  user,
  profile,
  refreshProfile,
  signOut,
  theme,
  setTheme,
}: {
  user: string;
  profile: Row;
  refreshProfile: (p: Row) => void;
  signOut: () => Promise<void>;
  theme: string;
  setTheme: (s: string) => void;
}) {
  const panels = usePanelWidths();
  const [androidDownload, setAndroidDownload] = useState(false);
  const [aboutDeveloper, setAboutDeveloper] = useState(false),
    [signingOut, setSigningOut] = useState(false);
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [teachersModal, setTeachersModal] = useState(false);
  const [batchFundModal, setBatchFundModal] = useState(false);
  const [bloodNetworkModal, setBloodNetworkModal] = useState(false);
  const [desktop, setDesktop] = useState(false);
  const [foregroundToast, setForegroundToast] = useState<{
    id: string;
    title: string;
    body: string;
    kind?: string;
    record?: string;
    assessment_id?: string;
  } | null>(null);

  useEffect(() => {
    let timeout: ReturnType<typeof setTimeout>;
    const handler = (e: Event) => {
      const detail = (e as CustomEvent).detail;
      if (!detail) return;
      const title = detail.title && !/^ClassMate(?: update)?$/i.test(detail.title) ? detail.title : "ClassMate";
      const body = detail.body || "Your batch has a new update.";
      setForegroundToast({
        id: detail.event_id || String(Date.now()),
        title,
        body,
        kind: detail.kind,
        record: detail.record_id,
        assessment_id: detail.assessment_id,
      });
      clearTimeout(timeout);
      timeout = setTimeout(() => setForegroundToast(null), 6000);
    };
    window.addEventListener("classmate:push-in-app", handler);
    return () => {
      window.removeEventListener("classmate:push-in-app", handler);
      clearTimeout(timeout);
    };
  }, []);
  useEffect(() => {
    const media = matchMedia("(min-width: 1001px)");
    const update = () => setDesktop(media.matches);
    update();
    media.addEventListener("change", update);
    return () => media.removeEventListener("change", update);
  }, []);
  const [teacherEntered,setTeacherEntered]=useState(false);
  const [tab, setTab] = useState("timetable"),
    [batch, setBatch] = useState(""),
    [online, setOnline] = useState(true),
    [linked, setLinked] = useState<Row | null>(null),
    [linkError, setLinkError] = useState<unknown>(null);
  const qc = useQueryClient();
  const unread = useQuery({
    queryKey: [user, batch, "unread-activity"],
    queryFn: () => rpc<Row>("unread_activity", { target_batch: batch }),
    enabled: online && !!batch && profile.role !== "teacher", refetchInterval: 30_000,
  });
  function unreadCount(value: string) { return profile.role === "teacher" ? 0 : Number(value === "notices" ? unread.data?.notices : value === "friends" ? unread.data?.blood_requests : 0) || 0; }
  const owner = useQuery({
    queryKey: [user, "owner"],
    queryFn: () => rpc<boolean>("is_owner"),
  });
  const batches = useAcademic<Row[]>(user, "account", "batches", () => rpc<Row[]>("available_batches"));
  const courses = useAcademic<Row[]>(user, batch, "courses", () =>
    rpc<Row[]>("batch_course_catalog", { target_batch: batch }),
  );
  const aiAccess = useQuery({
    queryKey: [user, batch, "ai-access"],
    queryFn: () => rpc<boolean>("ai_can_write", { target_batch: batch }),
    enabled: !!batch,
    staleTime: 0,
  });
  useEffect(() => {
    const data = batches.data || [];
    if (!data.length) return;
    if(profile.role==="teacher" && !teacherEntered) return;
    setBatch((current) =>
      data.some((b) => b.id === current)
        ? current
        : profile.role === "student"
          ? data.find((b) => b.id === profile.batch_id)?.id || ""
          : data.find(
              (b) => b.id === localStorage.getItem(`classmate:batch:${user}`),
            )?.id || data[0].id,
    );
  }, [batches.data, profile, user, teacherEntered]);
  useEffect(() => {
    if (tab) {
      trackEvent("tab_view", { tab_name: tab, role: profile.role, batch_id: batch });
    }
  }, [tab, profile.role, batch]);
  useEffect(() => {
    const update = () => setOnline(navigator.onLine);
    update();
    window.addEventListener("online", update);
    window.addEventListener("offline", update);
    return () => {
      window.removeEventListener("online", update);
      window.removeEventListener("offline", update);
    };
  }, []);
  useEffect(() => {
    if (!batch) return;
    syncPushIdentity(user, batch);
    localStorage.setItem(`classmate:batch:${user}`, batch);
    const channel = supabase()
      .channel(`web:${user}:${batch}`)
      .on(
        "postgres_changes",
        {
          event: "*",
          schema: "classmate",
          table: "notices",
          filter: `batch_id=eq.${batch}`,
        },
        () => {
          qc.invalidateQueries({ queryKey: [user, batch, "notices"] });
          qc.invalidateQueries({ queryKey: [user, batch, "unread-activity"] });
        },
      )
      .subscribe();
    return () => {
      supabase().removeChannel(channel);
    };
  }, [user, batch, qc]);
  const info = batches.data?.find((b) => b.id === batch) || {};
  const hasBusTransit = Boolean((info as Row)?.institution?.has_bus_transit ?? true);
  useEffect(() => {
    let live = true;
    const navigate = async () => {
      const rawHash = location.hash.slice(1);
      const basePart = rawHash.split("?")[0];
      const queryPart = rawHash.includes("?") ? rawHash.split("?")[1] : "";
      const segments = basePart.split("/");
      const hash = segments[0];
      let id = segments[1] || null;
      if (!id && queryPart) {
        const params = new URLSearchParams(queryPart);
        id = params.get("file") || params.get("id");
      }
      const targetTab = hash === "batch" ? "friends" : hash === "settings" ? "profile" : hash === "courses" ? "library" : hash;
      if (
        [
          "timetable",
          "upcoming",
          "attendance",
          "admin-attendance",
          "notices",
          "library",
          "friends",
          "profile",
          "manage",
          "ai",
        "transit",
        ].includes(targetTab)
      ) {
        if (targetTab === "attendance" || targetTab === "admin-attendance") {
          if (profile.role === "admin" || owner.data === true) {
            setTab("admin-attendance");
          } else if (profile.role === "teacher" && info.attendance_enabled === true) {
            setTab("attendance");
          } else {
            setTab("timetable");
          }
        } else if (targetTab === "transit" && !hasBusTransit) {
          setTab("timetable");
        } else {
          setTab(targetTab);
        }
      }
      if (!id || !["notices", "library", "courses"].includes(hash) || !navigator.onLine)
        return;
      if (!/^[0-9a-f-]{36}$/i.test(id)) return;
      try {
        const records = await rows(
          hash === "library" || hash === "courses" ? "file_metadata" : "notices",
          { id },
        );
        const record = records[0];
        if (!live) return;
        if (!record)
          throw new Error(
            "This update is unavailable or your access has changed.",
          );
        if (record.batch_id) setBatch(record.batch_id);
        setLinked({ ...record, linkKind: hash });
      } catch (e) {
        if (live) setLinkError(e);
      }
    };
    navigate();
    window.addEventListener("hashchange", navigate);
    window.addEventListener("popstate", navigate);
    return () => {
      live = false;
      window.removeEventListener("hashchange", navigate);
      window.removeEventListener("popstate", navigate);
    };
  }, [user, info.attendance_enabled, profile.role, owner.data]);
  const ctx: Context = {
    user,
    profile,
    batch,
    batchInfo: info,
    batches: (batches.data || []).filter(
      (b) => profile.role !== "student" || b.id === profile.batch_id,
    ),
    changeBatch: setBatch,
    owner: owner.data === true,
    courses: courses.data || [],
    refreshProfile,
    ai: aiAccess.data === true ? () => select("ai") : undefined,
    manage: () => {
      history.replaceState({}, "", "/#profile");
      history.pushState({ classmateManage: true }, "", "/#manage");
      setTab("manage");
    },
    leaveManage: () => {
      if (history.state?.classmateManage) history.back();
      else {
        history.replaceState({}, "", "/#profile");
        setTab("profile");
      }
    },
    manageAttendance: () => {
      history.pushState({ classmateAttendance: true }, "", "/#attendance");
      setTab("admin-attendance");
    },
    transit: hasBusTransit ? () => {
      history.pushState({ classmateTransit: true }, "", "/#transit");
      setTab("transit");
    } : undefined,
    teachers: () => {
      history.pushState({ classmateTeachers: true }, "", "/#teachers");
      setTab("teachers");
    },
    openDrawer: () => setDrawerOpen(true),
    openBatchFund: () => setBatchFundModal(true),
  };
  const isTeacher = profile.role === "teacher";
  const isAdmin = profile.role === "admin" || owner.data === true;
  const desktopDestinations = isTeacher
    ? ([
        ["timetable", "Timetable", CalendarDays],
        ["attendance", "Attendance", Radio],
        ["upcoming", "Upcoming", Timer],
        ["library", "Courses", BookOpen],
        ["notices", "Notices", Bell],
        ["friends", "Students", Users],
        ["profile", "Settings", Settings],
      ] as const)
    : ([
        ["timetable", "Timetable", CalendarDays],
        ["upcoming", "Upcoming", Timer],
        ...(isAdmin ? [["admin-attendance", "Manage Attendance", Radio] as const] : []),
        ["notices", "Notices", Bell],
        ["library", "Courses", BookOpen],
        ["friends", "Batch", Users],
        ["profile", "Settings", Settings],
      ] as const);

  const mobileDestinations = isTeacher
    ? ([
        ["timetable", "Timetable", CalendarDays],
        ["attendance", "Attendance", Radio],
        ["upcoming", "Upcoming", Timer],
        ["library", "Courses", BookOpen],
        ["profile", "Profile", User],
      ] as const)
    : ([
        ["timetable", "Timetable", CalendarDays],
        ["notices", "Notices", Bell],
        ["upcoming", "Upcoming", Timer],
        ["library", "Courses", BookOpen],
        ["profile", "Profile", User],
      ] as const);
  const select = (value: string) => {
    if (value === tab) return;
    setTab(value);
    history.replaceState(
      {},
      "",
      `/#${
        value === "friends"
          ? "batch"
          : value === "profile"
          ? "profile"
          : value === "transit"
          ? "transit"
          : value === "library"
          ? "courses"
          : value === "admin-attendance"
          ? "attendance"
          : value === "upcoming"
          ? "upcoming"
          : value
      }`
    );
  };
  const navigationTab =
    tab === "ai" ||
    tab === "teachers" ||
    tab === "transit" ||
    (!desktop && (tab === "admin-attendance" || tab === "friends"))
      ? "profile"
      : desktop && tab === "notices"
      ? "timetable"
      : tab;
  if(profile.role==="teacher" && !teacherEntered) return <main className="teacher-batch-picker"><section className="card">
    <OrbitLogo/><span className="eyebrow">TEACHER WORKSPACE</span><h1>Choose your classroom.</h1><p>Select an assigned batch to open your teaching workspace.</p>
    <ErrorBox error={batches.error} retry={()=>batches.refetch()}/>
    {batches.isPending ? <Skeleton/> : !(batches.data || []).length ? <p>No active courses are assigned yet. Ask your administrator to assign a course, then refresh.</p> : <div className="teacher-batch-list">{batches.data!.map(b=><button className="secondary" key={b.id} onClick={()=>{setBatch(b.id);setTeacherEntered(true)}}><strong>{b.departments?.code?.toUpperCase()} Batch {b.batch_number}</strong><span>Session {academicSession(b.academic_session)} <ArrowRight size={18}/></span></button>)}</div>}
    <div className="actions"><button onClick={()=>batches.refetch()}>Refresh</button><button onClick={()=>signOut()}>Sign out</button></div>
  </section></main>;
  return (
    <div className="app" ref={panels.root} style={panels.style}>
      <aside className="sidebar">
        <a
          className="brand"
          href="/"
          onClick={(e) => {
            e.preventDefault();
            select("timetable");
          }}
        >
          <img src="/brand/classmate-sidebar-logo.png" alt="ClassMate" className="sidebar-brand-icon" />
          <span>
            ClassMate<small>University workspace</small>
          </span>
        </a>
        <span className="sidebar-label">Workspace</span>
        <nav aria-label="Desktop navigation">
          {desktopDestinations.map(([value, label, Icon]) => (
            <button
              key={value}
              data-destination={value}
              aria-current={
                navigationTab === value
                  ? "page"
                  : undefined
              }
              className={
                navigationTab === value
                  ? "selected"
                  : ""
              }
              onClick={() => select(value)}
            >
              <span className="nav-icon"><Icon size={21} />{unreadCount(value)>0 && <span className="unread-badge" aria-label={`${unreadCount(value)} unread`}>{unreadCount(value)>99 ? "99+" : unreadCount(value)}</span>}</span>
              <span>{label}</span>
            </button>
          ))}
        </nav>
        <div className="sidebar-apps-group">
          <span className="sidebar-label">Apps</span>
          <button
            className="sidebar-android"
            onClick={() => setAndroidDownload(true)}
          >
            <Smartphone size={19} />
            <span>Try Android app</span>
          </button>
          <InstallWebApp />
        </div>
        <div className="sidebar-foot">
          <button
            type="button"
            className="sidebar-theme-btn"
            aria-label={theme === "dark" ? "Switch to light mode" : "Switch to dark mode"}
            onClick={() => setTheme(theme === "dark" ? "light" : "dark")}
          >
            {theme === "dark" ? <Sun size={17} /> : <Moon size={17} />}
            <span>{theme === "dark" ? "Light mode" : "Dark mode"}</span>
          </button>
          <div className="sidebar-account-actions">
            <button onClick={() => setAboutDeveloper(true)}>
              <Info size={17} />
              <span>About developer</span>
            </button>
            <button
              disabled={signingOut}
              onClick={async () => {
                setSigningOut(true);
                try {
                  await signOut();
                } catch (e) {
                  setLinkError(e);
                  setSigningOut(false);
                }
              }}
            >
              <LogOut size={17} />
              <span>{signingOut ? "Signing out…" : "Sign out"}</span>
            </button>
          </div>
          {profile?.full_name && (
            <button
              type="button"
              className="sidebar-profile-chip"
              onClick={() => select("profile")}
              title="Open settings"
            >
              <span className="sidebar-profile-avatar">
                {String(profile.full_name).trim().charAt(0).toUpperCase() || "C"}
              </span>
              <span className="sidebar-profile-meta">
                <strong>{profile.full_name}</strong>
                <small>{profile.roll || profile.role || "Student"}</small>
              </span>
            </button>
          )}
        </div>
      </aside>
      <ResizeHandle {...panels.sidebar} className="sidebar-resizer" />
      <div className={`workspace ${tab === "transit" ? "is-transit-active" : ""}`}>
        {!online && (
          <div className="offline">
            <WifiOff size={15} />
            Offline · saved academic content
            {Math.max(
              ...["routine", "notices", "calendar", "buses"].map(
                (k) => readAcademic(user, batch, k)?.syncedAt || 0,
              ),
            ) > 0 && (
              <span>
                {" "}
                · Last sync{" "}
                {new Date(
                  Math.max(
                    ...["routine", "notices", "calendar", "buses"].map(
                      (k) => readAcademic(user, batch, k)?.syncedAt || 0,
                    ),
                  ),
                ).toLocaleString()}
              </span>
            )}
          </div>
        )}
        <ErrorBox error={batches.error || linkError} />
        <main className={`content ${tab === "transit" ? "is-transit-content" : ""}`}>
          <TabDeck
            key={batch}
            desktop={desktop}
            resizeNotices={panels.notices}
            tab={tab}
            ctx={ctx}
            theme={theme}
            setTheme={setTheme}
            signOut={signOut}
          />
        </main>
      </div>
      {linked && (
        <NoticeDetailModal
          notice={linked}
          close={() => setLinked(null)}
        />
      )}
      {androidDownload && (
        <AndroidDownload close={() => setAndroidDownload(false)} />
      )}
      {aboutDeveloper && (
        <AboutDeveloper user={user} close={() => setAboutDeveloper(false)} />
      )}
      <HamburgerDrawer
        ctx={ctx}
        isOpen={drawerOpen}
        onClose={() => setDrawerOpen(false)}
        theme={theme}
        setTheme={setTheme}
        signOut={signOut}
        onNavigateTab={(target) => {
          if (target === "teachers") {
            setTeachersModal(true);
          } else if (target === "batch-fund") {
            setBatchFundModal(true);
          } else if (target === "blood") {
            setBloodNetworkModal(true);
          } else {
            select(target);
          }
        }}
        onOpenTransit={hasBusTransit ? () => select("transit") : undefined}
        onOpenTeachers={() => setTeachersModal(true)}
        onOpenBatchFund={() => setBatchFundModal(true)}
        onOpenBloodNetwork={() => setBloodNetworkModal(true)}
        onOpenAboutDev={() => setAboutDeveloper(true)}
      />
      {teachersModal && (
        <Modal title="Teachers Directory" close={() => setTeachersModal(false)}>
          <TeachersDirectory ctx={ctx} />
        </Modal>
      )}
      {batchFundModal && (
        <Modal title="Batch Fund" close={() => setBatchFundModal(false)}>
          <BatchFund ctx={ctx} onBack={() => setBatchFundModal(false)} />
        </Modal>
      )}
      {bloodNetworkModal && (
        <BloodNetwork ctx={ctx} close={() => setBloodNetworkModal(false)} />
      )}
      <nav className="bottom-nav" aria-label="Main navigation">
        {mobileDestinations.map(([value, label, Icon]) => {
          const isSelected = navigationTab === value;
          const isProfile = value === "profile";
          return (
            <button
              key={value}
              aria-current={isSelected ? "page" : undefined}
              aria-label={label}
              className={isSelected ? "selected" : ""}
              onClick={() => {
                if (value === tab) {
                  window.scrollTo({ top: 0, behavior: "smooth" });
                  const mainEl = document.querySelector("main");
                  if (mainEl) mainEl.scrollTo({ top: 0, behavior: "smooth" });
                } else {
                  select(value);
                }
                if (typeof navigator !== "undefined" && navigator.vibrate) {
                  try {
                    navigator.vibrate(10);
                  } catch {}
                }
              }}
            >
              {isProfile ? (
                <span className={`ig-avatar-ring ${isSelected ? "active" : ""}`}>
                  <span className="ig-avatar-inner">
                    {profile.avatar_url ? (
                      <img
                        src={profile.avatar_url}
                        alt={profile.full_name || "Profile"}
                        referrerPolicy="no-referrer"
                      />
                    ) : profile.full_name?.trim() ? (
                      profile.full_name.trim()[0].toUpperCase()
                    ) : (
                      <User size={14} strokeWidth={2.4} />
                    )}
                  </span>
                </span>
              ) : (
                <span className="nav-icon">
                  <Icon size={24} strokeWidth={isSelected ? 2.5 : 1.8} />
                  {unreadCount(value) > 0 && (
                    <span
                      className="ig-badge-dot"
                      aria-label={`${unreadCount(value)} unread updates`}
                    />
                  )}
                </span>
              )}
            </button>
          );
        })}
      </nav>

      {foregroundToast && (
        <div className="in-app-push-toast" role="alert">
          <div className="in-app-push-icon">
            <Bell size={18} />
          </div>
          <div className="in-app-push-content">
            <strong>{foregroundToast.title}</strong>
            <span>{foregroundToast.body}</span>
          </div>
          <div className="in-app-push-actions">
            <button
              type="button"
              className="in-app-push-btn-view"
              onClick={() => {
                const t = foregroundToast;
                setForegroundToast(null);
                if (t.kind === "blood_request") {
                  select("friends");
                } else if (t.kind === "assessment_reminder" || t.kind === "assessment") {
                  select("upcoming");
                } else if (t.kind === "batch_fund_deposit" || t.kind === "batch_fund_update") {
                  select("friends");
                } else {
                  select("notices");
                }
              }}
            >
              View
            </button>
            <button
              type="button"
              className="in-app-push-btn-dismiss"
              onClick={() => setForegroundToast(null)}
              aria-label="Dismiss notification"
            >
              ✕
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
