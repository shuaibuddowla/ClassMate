"use client";

import { academicSession, sessionEnd } from "@/lib/academic-session";

import { formatYearSemesterShort } from "@/lib/academic-term";

import {

  ResizeHandle,

  usePanelWidths,

  type ResizeHandleProps,

} from "./panel-resize";

import { useEffect, useState, useRef, lazy, Suspense } from "react";

import { AndroidDownload } from "./android-download";

import { AboutDeveloper } from "./about-developer";

import { FeatureSpotlight, markFeatureSeen } from "./feature-spotlight";

import { TermPromptModal } from "./term-prompt-modal";

import { OrbitLogo } from "./orbit-logo";
import { LandingInteractiveCanvas } from "./landing-canvas";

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

  ClipboardList,

  Home as HomeIcon,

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

  ChevronDown,

  ChevronRight,

  MoreHorizontal,

  LayoutGrid,

  Bus,

  CircleHelp,

  GraduationCap,

  ShieldAlert,

  Menu,

  Sun,

  Moon,

  RefreshCw,

  Archive as ArchiveIcon,

  FileQuestion,

} from "lucide-react";

import { supabase, configured, rpc, rows, openFile, type Row } from "@/lib/api";

import {

  clearAcademic,

  clearAcademicForUser,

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

import { TeacherHome } from "./teacher-home";

import { HamburgerDrawer } from "./hamburger-drawer";

import { BatchFund } from "./batch-fund";

import { BloodNetwork } from "./blood-network";

import { enablePush, removePush, restorePush, syncPushIdentity } from "@/lib/push";
import { WebPushPrompt } from "./web-push-prompt";

import { trackEvent, trackUser, trackUserProperties } from "@/lib/analytics";

const ClassMateAI = lazy(() => import("./classmate-ai"));

const Manage = lazy(() => import("./manage"));

const TeacherAttendance = lazy(() => import("./teacher-attendance"));

const AdminAttendance = lazy(() => import("./admin-attendance"));

const StudentAttendance = lazy(() => import("./student-attendance"));

const Archive = lazy(() => import("./archive"));

const QuestionBank = lazy(() => import("./question-bank"));

const Wrapped2026Modal = lazy(() => import("./wrapped-2026"));

import dynamic from "next/dynamic";

const Transit = dynamic(() => import("./transit").then((m) => m.Transit), {

  ssr: false,

});



export type TeacherCourse = {

  offering_id: string;

  course_code: string;

  course_title: string;

  course_type?: string;

  credit?: number;

  batch_id: string;

  batch_label: string;

  semester_label?: string;

};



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

  openWrapped?: () => void;

  selectedCourse?: TeacherCourse | null;

  allTeacherCourses?: TeacherCourse[];

  onSelectTeacherCourse?: (course: TeacherCourse) => void;

  onClearTeacherCourse?: () => void;

  onNavigateTab?: (tab: string) => void;

  teacherCoursesLoading?: boolean;

  teacherCoursesError?: unknown;

  retryTeacherCourses?: () => void;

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

function ArchiveTileIcon() {

  return (

    <svg width="32" height="32" viewBox="0 0 36 36" fill="none" aria-hidden="true">

      <rect x="6" y="13.5" width="24" height="16.5" rx="4.5" fill="#6366f1" />

      <rect x="4" y="7" width="28" height="7" rx="3.5" fill="#4f46e5" />

      <rect x="8.5" y="16" width="19" height="11.5" rx="2.5" fill="#818cf8" opacity="0.28" />

      <rect x="13.5" y="18.8" width="9" height="3" rx="1.5" fill="#ffffff" />

      <rect x="10" y="9.2" width="16" height="2.4" rx="1.2" fill="#c7d2fe" opacity="0.7" />

    </svg>

  );

}

function QuestionBankTileIcon() {

  return (

    <svg width="32" height="32" viewBox="0 0 36 36" fill="none" aria-hidden="true">

      <rect x="9" y="5" width="20" height="24" rx="4.5" fill="#fde68a" />

      <rect x="6.5" y="7.5" width="20" height="24" rx="4.5" fill="#ffffff" stroke="#f59e0b" strokeWidth="1.8" />

      <path d="M13.6 15.2C13.6 13.6 14.9 12.5 16.5 12.5C18.2 12.5 19.4 13.5 19.4 15C19.4 16.4 18.4 17.1 17.4 17.6C16.7 18 16.5 18.4 16.5 19.2V19.6" stroke="#d97706" strokeWidth="2.3" strokeLinecap="round" />

      <circle cx="16.5" cy="22.8" r="1.4" fill="#d97706" />

      <rect x="11.5" y="26.2" width="10" height="2" rx="1" fill="#fcd34d" />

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

        const dbProfile = await rpc<Row>("create_or_initialize_profile");
        const resolvedAvatar =
          (typeof dbProfile?.avatar_url === "string" && dbProfile.avatar_url.trim()) ||
          metadata.avatar_url ||
          metadata.picture ||
          null;
        let p: Row = {
          ...dbProfile,
          avatar_url: resolvedAvatar,
        };

        if (p.role === "student" && !p.department_id) {

          const emailLower = String(p.email || "").toLowerCase();

          const prefix = /^([a-z]+)[0-9]{2}[0-9]{3,4}@[a-z0-9.-]+\.ac\.bd$/.exec(emailLower)?.[1];

          if (prefix) {

            const matches = (

              await rows("departments", { is_active: true }, "id,email_prefix")

            ).filter((d) => d.email_prefix === prefix);

            if (matches.length === 1) {

              const onboarded = await rpc<Row>("complete_student_onboarding", {
                selected_department: matches[0].id,
              });
              p = {
                ...onboarded,
                avatar_url:
                  (typeof onboarded?.avatar_url === "string" && onboarded.avatar_url.trim()) ||
                  p.avatar_url,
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

            p.role !== "teacher" &&

            !p.profile_completed_at &&

            (!p.profile_remind_after ||

              new Date(p.profile_remind_after) < new Date())

          )

            setStage("profile");

          else if (

            p.role !== "teacher" &&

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

        <div
          className="desktop-landing-root"
          onMouseMove={(e) => {
            const rect = e.currentTarget.getBoundingClientRect();
            const x = (e.clientX - rect.left) / Math.max(rect.width, 1);
            const y = (e.clientY - rect.top) / Math.max(rect.height, 1);
            const el = e.currentTarget.style;
            el.setProperty("--mx", `${(x * 100).toFixed(2)}%`);
            el.setProperty("--my", `${(y * 100).toFixed(2)}%`);
            el.setProperty("--px", ((x - 0.5) * 2).toFixed(3));
            el.setProperty("--py", ((y - 0.5) * 2).toFixed(3));

            const mascot = e.currentTarget.querySelector(".desktop-mascot-wrap") as HTMLElement | null;
            if (mascot) {
              const mr = mascot.getBoundingClientRect();
              const dx = e.clientX - (mr.left + mr.width / 2);
              const dy = e.clientY - (mr.top + mr.height / 2);
              const dist = Math.hypot(dx, dy) || 1;
              const strength = Math.min(1, dist / 240);
              const eyeX = ((dx / dist) * strength * 11).toFixed(2);
              const eyeY = ((dy / dist) * strength * 8).toFixed(2);
              el.setProperty("--eye-x", `${eyeX}px`);
              el.setProperty("--eye-y", `${eyeY}px`);
            }
          }}
          onMouseLeave={(e) => {
            const el = e.currentTarget.style;
            el.setProperty("--px", "0");
            el.setProperty("--py", "0");
            el.setProperty("--eye-x", "0px");
            el.setProperty("--eye-y", "0px");
          }}
        >
          <div className="cm-animated-campus" aria-hidden="true">
            <div className="cm-campus-art-layer cm-campus-light" />
            <div className="cm-campus-art-layer cm-campus-dark" />
            <div className="cm-campus-scrim" />
          </div>
          <div className="cm-cursor-spotlight" aria-hidden="true" />
          <LandingInteractiveCanvas />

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

                <img src="/brand/classmate-sidebar-logo.png?v=2" alt="ClassMate logo" className="desktop-brand-symbol" />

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



              {/* Mascot Hero Artwork Stage — Balanced 5-Feature Hover Orbit */}
              <div className="desktop-hero-stage desktop-orbit-stage" aria-label="ClassMate core features">
                <div className="desktop-pedestal-outer" />
                <div className="desktop-pedestal-disc" />
                <div className="desktop-orbit-track" aria-hidden="true" />
                <div
                  className="desktop-hero-emblem desktop-mascot-wrap"
                  onMouseEnter={(e) => {
                    const eye = e.currentTarget.querySelector(".mascot-eye-wink") as HTMLElement | null;
                    if (!eye) return;
                    eye.classList.remove("is-winking");
                    void eye.getBoundingClientRect();
                    eye.classList.add("is-winking");
                  }}
                >
                  <img
                    src="/logo.png?v=2"
                    alt="ClassMate mascot logo"
                    className="desktop-mascot-img"
                  />
                  <svg
                    className="desktop-mascot-eyes"
                    viewBox="0 0 512 512"
                    aria-hidden="true"
                  >
                    {/* Exact visor-colored patches hiding only the static eyes */}
                    <ellipse cx="207" cy="259" rx="33" ry="24" transform="rotate(-12 207 259)" fill="#020f3c" />
                    <ellipse cx="325" cy="232" rx="34" ry="23" transform="rotate(-12 325 232)" fill="#020f3c" />
                    {/* Live cursor-tracking eyes */}
                    <g className="mascot-eye-gaze">
                      <ellipse className="mascot-eye mascot-eye-left" cx="207" cy="259" rx="18" ry="20" transform="rotate(-12 207 259)" fill="#ffffff" />
                      <g className="mascot-eye-wink">
                        <ellipse className="mascot-eye mascot-eye-right" cx="325" cy="232" rx="18" ry="20" transform="rotate(-12 325 232)" fill="#ffffff" />
                      </g>
                    </g>
                  </svg>
                </div>

                <div className="desktop-orbit-ring">
                  {(
                    [
                      { id: "routine", label: "Live Routine", Icon: CalendarTileIcon, angle: -90 },
                      { id: "notices", label: "Instant Notices", Icon: MegaphoneTileIcon, angle: -18 },
                      { id: "materials", label: "Course Materials", Icon: BookTileIcon, angle: 54 },
                      { id: "qbank", label: "Question Bank", Icon: QuestionBankTileIcon, angle: 126 },
                      { id: "archive", label: "CSE Archive", Icon: ArchiveTileIcon, angle: 198 },
                    ] as const
                  ).map(({ id, label, Icon, angle }) => (
                    <div
                      key={id}
                      className="desktop-orbit-slot"
                      style={{ "--orbit-angle": `${angle}deg` } as React.CSSProperties}
                    >
                      <div className="desktop-orbit-counter">
                        <div className="desktop-orbit-chip" title={label === "Question Bank" ? "Dedicated Question Bank" : label}>
                          <Icon />
                          <span className="desktop-tile-label">{label}</span>
                        </div>
                      </div>
                    </div>
                  ))}
                </div>
              </div>

            </div>



            {/* Right Column: Sign-in Panel */}

            <section
              className="desktop-signin-panel"
              aria-label="Sign in to ClassMate"
              onMouseMove={(e) => {
                const rect = e.currentTarget.getBoundingClientRect();
                const x = (e.clientX - rect.left) / Math.max(rect.width, 1);
                const y = (e.clientY - rect.top) / Math.max(rect.height, 1);
                const el = e.currentTarget.style;
                el.setProperty("--card-mx", `${(x * 100).toFixed(2)}%`);
                el.setProperty("--card-my", `${(y * 100).toFixed(2)}%`);
                el.setProperty("--tilt-x", `${((0.5 - y) * 6).toFixed(2)}deg`);
                el.setProperty("--tilt-y", `${((x - 0.5) * 6).toFixed(2)}deg`);
              }}
              onMouseLeave={(e) => {
                const el = e.currentTarget.style;
                el.setProperty("--tilt-x", "0deg");
                el.setProperty("--tilt-y", "0deg");
                el.setProperty("--card-mx", "50%");
                el.setProperty("--card-my", "20%");
              }}
            >

              <img src="/logo.png?v=2" alt="" className="desktop-panel-emblem" />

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

          <footer className="desktop-dev-credit">
            Developed by{" "}
            <a
              href="https://github.com/shuaibuddowla"
              target="_blank"
              rel="noopener noreferrer"
              className="desktop-dev-link"
            >
              Shuaib Ud Dowla
            </a>
          </footer>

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

        <Modal

          title="We found your account"

          close={() => setStage(profile.role === "teacher" ? "" : "profile")}

        >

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

          <button

            className="primary wide"

            onClick={() => setStage(profile.role === "teacher" ? "" : "profile")}

          >

            Continue

          </button>

        </Modal>

      )}

      {stage === "profile" && profile.role !== "teacher" && (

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

      {stage === "notifications" && profile.role !== "teacher" && (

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

        ? ctx.profile.role === "teacher"

          ? "home"

          : "timetable"

        : tab;

  const isTeacher = ctx.profile.role === "teacher";

  const hideNoticesRail = isTeacher && !ctx.selectedCourse;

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

    if (value === "home" && isTeacher) {

      return (

        <TeacherHome

          ctx={active}

          loading={Boolean((active as any).teacherCoursesLoading)}

          error={(active as any).teacherCoursesError}

          onRetry={() => (active as any).retryTeacherCourses?.()}

          onSelectCourse={(c) => ctx.onSelectTeacherCourse?.(c)}

          onClearCourse={() => (ctx as any).onClearTeacherCourse?.()}

          onNavigateTab={(t) => ctx.onNavigateTab?.(t)}

        />

      );

    }

    if (value === "timetable" && isTeacher) {

      return <Schedule ctx={active} />;

    }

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

      return (

        <Suspense fallback={<Skeleton />}>

          {ctx.profile.role === "teacher" ? (

            <TeacherAttendance ctx={active} />

          ) : (

            <StudentAttendance ctx={active} />

          )}

        </Suspense>

      );

    }

    if (value === "archive") {

      if (ctx.profile.role === "teacher" && !ctx.owner) {

        return <Schedule ctx={active} />;

      }

      return (

        <Suspense fallback={<Skeleton />}>

          <Archive ctx={active} />

        </Suspense>

      );

    }

    if (value === "question-bank") {

      if (ctx.profile.role === "teacher" && !ctx.owner) {

        return <Schedule ctx={active} />;

      }

      return (

        <Suspense fallback={<Skeleton />}>

          <QuestionBank ctx={active} />

        </Suspense>

      );

    }

    return value === "timetable" ? (

      <Schedule ctx={active} />

    ) : value === "upcoming" ? (

      <Upcoming key={`${ctx.batch}:${ctx.selectedCourse?.offering_id || ""}`} ctx={active} />

    ) : value === "notices" ? (

      <Notices key={`${ctx.batch}:${ctx.selectedCourse?.offering_id || ""}`} ctx={active} />

    ) : value === "library" ? (

      <Library key={`${ctx.batch}:${ctx.selectedCourse?.offering_id || ""}`} ctx={active} />

    ) : value === "friends" && ctx.profile.role !== "teacher" ? (

      <Friends ctx={active} />

    ) : (

      <Schedule ctx={active} />

    );

  };

  return (

    <div

      className={`tab-layout ${current === "transit" ? "is-transit-layout" : ""}`}

      style={hideNoticesRail && desktop ? { gridTemplateColumns: "minmax(0, 1fr)" } : undefined}

    >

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

      {!hideNoticesRail && (

        <>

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

                key={`rail:${ctx.batch}:${ctx.selectedCourse?.offering_id || ""}`}

                ctx={{ ...ctx, active: desktop || tab === "notices" }}

                scrollContainer={desktop ? rail : undefined}

              />

            ) : tab === "notices" ? (

              render("notices")

            ) : null}

          </div>

        </>

      )}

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

  const [highlightArchive, setHighlightArchive] = useState(false);

  const [aboutDeveloper, setAboutDeveloper] = useState(false),

    [signingOut, setSigningOut] = useState(false);

  const [profileMenuOpen, setProfileMenuOpen] = useState(false);

  const profileMenuRef = useRef<HTMLDivElement | null>(null);

  const profileMenuCloseTimer = useRef<ReturnType<typeof setTimeout> | null>(null);

  const openProfileMenu = () => {

    if (profileMenuCloseTimer.current) {

      clearTimeout(profileMenuCloseTimer.current);

      profileMenuCloseTimer.current = null;

    }

    setProfileMenuOpen(true);

  };

  const scheduleCloseProfileMenu = () => {

    if (profileMenuCloseTimer.current) clearTimeout(profileMenuCloseTimer.current);

    profileMenuCloseTimer.current = setTimeout(() => {

      setProfileMenuOpen(false);

    }, 120);

  };

  useEffect(() => {

    return () => {

      if (profileMenuCloseTimer.current) clearTimeout(profileMenuCloseTimer.current);

    };

  }, []);

  useEffect(() => {

    if (!profileMenuOpen) return;

    const onDocClick = (e: MouseEvent) => {

      if (profileMenuRef.current && !profileMenuRef.current.contains(e.target as Node)) {

        setProfileMenuOpen(false);

      }

    };

    const onKey = (e: KeyboardEvent) => {

      if (e.key === "Escape") setProfileMenuOpen(false);

    };

    document.addEventListener("mousedown", onDocClick);

    document.addEventListener("keydown", onKey);

    return () => {

      document.removeEventListener("mousedown", onDocClick);

      document.removeEventListener("keydown", onKey);

    };

  }, [profileMenuOpen]);

  const [drawerOpen, setDrawerOpen] = useState(false);

  const [teachersModal, setTeachersModal] = useState(false);

  const [batchFundModal, setBatchFundModal] = useState(false);

  const [bloodNetworkModal, setBloodNetworkModal] = useState(false);

  const [wrappedOpen, setWrappedOpen] = useState(false);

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

  const [selectedTeacherCourse, setSelectedTeacherCourse] = useState<TeacherCourse | null>(null);

  const [teacherCoursesOpen, setTeacherCoursesOpen] = useState(true);

  const [tab, setTab] = useState(() =>

      profile.role === "teacher" ? "home" : "timetable",

    ),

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

  const classworkBadgeQuery = useQuery({

    queryKey: [user, batch, "assessments-badge"],

    enabled: online && !!batch && profile.role !== "teacher",

    refetchInterval: 60_000,

    queryFn: () => rows("assessments", { batch_id: batch }, "id,deadline_date", "deadline_date"),

  });

  const seenClassworkKey = `classmate:seen-classwork:${user}:${batch}`;

  const [seenClassworkIds, setSeenClassworkIds] = useState<string[]>([]);

  useEffect(() => {

    if (!user || !batch) {

      setSeenClassworkIds([]);

      return;

    }

    try {

      const raw = localStorage.getItem(seenClassworkKey);

      const parsed = raw ? JSON.parse(raw) : [];

      setSeenClassworkIds(Array.isArray(parsed) ? parsed : []);

    } catch {

      setSeenClassworkIds([]);

    }

  }, [user, batch, seenClassworkKey]);

  const todayIso = new Date().toLocaleDateString("en-CA", { timeZone: "Asia/Dhaka" });

  const upcomingAssessmentIds = (classworkBadgeQuery.data || [])

    .filter((a: Row) => !a.deadline_date || String(a.deadline_date).slice(0, 10) >= todayIso)

    .map((a: Row) => String(a.id));

  const unseenClassworkCount =

    tab === "upcoming" || profile.role === "teacher"

      ? 0

      : upcomingAssessmentIds.filter((id) => !seenClassworkIds.includes(id)).length;

  useEffect(() => {

    if (tab !== "upcoming" || !user || !batch || upcomingAssessmentIds.length === 0) return;

    const merged = Array.from(new Set([...seenClassworkIds, ...upcomingAssessmentIds]));

    if (merged.length !== seenClassworkIds.length) {

      setSeenClassworkIds(merged);

      try {

        localStorage.setItem(seenClassworkKey, JSON.stringify(merged));

      } catch {}

    }

  }, [tab, user, batch, seenClassworkKey, upcomingAssessmentIds.join(",")]);

  useEffect(() => {

    if (!batch || profile.role === "teacher") return;

    const ch = supabase()

      .channel(`assessments-badge:${batch}`)

      .on(

        "postgres_changes",

        { event: "*", schema: "classmate", table: "assessments", filter: `batch_id=eq.${batch}` },

        () => {

          qc.invalidateQueries({ queryKey: [user, batch, "assessments-badge"] });

        },

      )

      .subscribe();

    return () => {

      supabase().removeChannel(ch);

    };

  }, [user, batch, profile.role, qc]);

  function unreadCount(value: string) {

    if (profile.role === "teacher") return 0;

    if (value === "notices") return Number(unread.data?.notices) || 0;

    if (value === "friends") return Number(unread.data?.blood_requests) || 0;

    if (value === "upcoming") return unseenClassworkCount;

    return 0;

  }

  const owner = useQuery({

    queryKey: [user, "owner"],

    queryFn: () => rpc<boolean>("is_owner"),

  });

  const batches = useAcademic<Row[]>(user, "account", "batches", () => rpc<Row[]>("available_batches"));

  const courses = useAcademic<Row[]>(user, batch, "courses", () =>

    rpc<Row[]>("batch_course_catalog", { target_batch: batch }),

  );

  const teacherCoursesQuery = useQuery<TeacherCourse[]>({

    queryKey: [

      user,

      "teacher-all-courses",

      (batches.data || []).map((b) => b.id).join(","),

    ],

    enabled: profile.role === "teacher" && (batches.data || []).length > 0,

    queryFn: async () => {

      const list = batches.data || [];

      const perBatch = await Promise.all(

        list.map(async (b) => {

          const catalog = await rpc<Row[]>("batch_course_catalog", {

            target_batch: b.id,

          }).catch(() => []);

          const allowedChecks = await Promise.all(

            (catalog || []).map(async (c) => {

              try {

                const ok = await rpc<boolean>("can_post", {

                  target_batch: b.id,

                  target_course: c.offering_id,

                });

                return ok ? c : null;

              } catch {

                return null;

              }

            }),

          );

          const deptCode = b.departments?.code?.toUpperCase() || "";

          const batchLabel = `${deptCode ? `${deptCode} ` : ""}Batch ${b.batch_number}`.trim();

          const semLabel = b.active_semester_number

            ? formatYearSemesterShort(Number(b.active_semester_number))

            : b.semester_label || "";

          return allowedChecks

            .filter((c): c is Row => Boolean(c))

            .map((c) => ({

              offering_id: c.offering_id,

              course_code: String(c.course_code || ""),

              course_title: String(c.course_title || ""),

              course_type: c.course_type ? String(c.course_type) : undefined,

              credit: typeof c.credit === "number" ? c.credit : undefined,

              batch_id: b.id,

              batch_label: batchLabel,

              semester_label: semLabel,

            }));

        }),

      );

      return perBatch.flat().sort((a, b) =>

        `${a.course_code} ${a.batch_label}`.localeCompare(

          `${b.course_code} ${b.batch_label}`,

          undefined,

          { numeric: true, sensitivity: "base" },

        ),

      );

    },

  });

  const aiAccess = useQuery({

    queryKey: [user, batch, "ai-access"],

    queryFn: () => rpc<boolean>("ai_can_write", { target_batch: batch }),

    enabled: !!batch,

    staleTime: 0,

  });

  useEffect(() => {

    const data = batches.data || [];

    if (!data.length) return;

    if(profile.role==="teacher") return;

    setBatch((current) =>

      data.some((b) => b.id === current)

        ? current

        : profile.role === "student"

          ? data.find((b) => b.id === profile.batch_id)?.id || ""

          : data.find(

              (b) => b.id === localStorage.getItem(`classmate:batch:${user}`),

            )?.id || data[0].id,

    );

  }, [batches.data, profile, user]);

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

  useEffect(() => {

    if (profile.role !== "teacher") return;

    const refreshTeacherScope = () => {

      qc.invalidateQueries({ queryKey: [user, "account", "batches"] });

      qc.invalidateQueries({ queryKey: [user, "teacher-all-courses"] });

      qc.invalidateQueries({

        predicate: (q) =>

          q.queryKey[0] === user &&

          (q.queryKey[2] === "courses" ||

            q.queryKey[2] === "routine" ||

            q.queryKey[2] === "post-permissions"),

      });

    };

    const channel = supabase()

      .channel(`web:teacher-semesters:${user}`)

      .on(

        "postgres_changes",

        { event: "*", schema: "classmate", table: "semesters" },

        refreshTeacherScope,

      )

      .on(

        "postgres_changes",

        { event: "*", schema: "classmate", table: "semester_courses" },

        refreshTeacherScope,

      )

      .on(

        "postgres_changes",

        { event: "*", schema: "classmate", table: "course_teachers" },

        refreshTeacherScope,

      )

      .on(

        "postgres_changes",

        { event: "*", schema: "classmate", table: "teacher_course_assignments" },

        refreshTeacherScope,

      )

      .subscribe();

    return () => {

      supabase().removeChannel(channel);

    };

  }, [profile.role, user, qc]);

  useEffect(() => {

    if (profile.role !== "teacher" || !online) return;

    if (batches.isPending || batches.isFetching || batches.error) return;

    const activeBatches = batches.data || [];

    const coursesReady =

      activeBatches.length > 0 &&

      !teacherCoursesQuery.isPending &&

      !teacherCoursesQuery.isFetching &&

      !teacherCoursesQuery.error &&

      Array.isArray(teacherCoursesQuery.data);

    const hasZeroActiveCourses =

      activeBatches.length === 0 ||

      (coursesReady && teacherCoursesQuery.data!.length === 0);



    if (hasZeroActiveCourses) {

      clearAcademicForUser(user);

      if (selectedTeacherCourse || batch) {

        setSelectedTeacherCourse(null);

        setBatch("");

        setTab((curr) =>

          ["upcoming", "attendance", "library", "notices"].includes(curr)

            ? "home"

            : curr,

        );

        setForegroundToast({

          id: `semester-update-${Date.now()}`,

          title: "Semester updated",

          body: "No active courses are assigned to you right now. Previous semester data is hidden.",

          kind: "semester_update",

        });

      }

      return;

    }



    if (!selectedTeacherCourse) return;

    const batchStillAvailable = activeBatches.some(

      (b) => b.id === selectedTeacherCourse.batch_id,

    );

    const courseStillActive = coursesReady

      ? teacherCoursesQuery.data!.some(

          (c) => c.offering_id === selectedTeacherCourse.offering_id,

        )

      : true;

    if (!batchStillAvailable || (coursesReady && !courseStillActive)) {

      setSelectedTeacherCourse(null);

      setBatch("");

      setTab((curr) =>

        ["upcoming", "attendance", "library", "notices"].includes(curr)

          ? "home"

          : curr,

      );

      setForegroundToast({

        id: `semester-update-${Date.now()}`,

        title: "Semester updated",

        body: "Semester updated — please select an active course on Home.",

        kind: "semester_update",

      });

    }

  }, [

    profile.role,

    selectedTeacherCourse,

    batch,

    user,

    online,

    batches.isPending,

    batches.isFetching,

    batches.error,

    batches.data,

    teacherCoursesQuery.isPending,

    teacherCoursesQuery.isFetching,

    teacherCoursesQuery.error,

    teacherCoursesQuery.data,

  ]);

  const info = batches.data?.find((b) => b.id === batch) || {};

  const hasBusTransit = Boolean((info as Row)?.institution?.has_bus_transit ?? true);

  const selectedTeacherCourseRef = useRef(selectedTeacherCourse);

  const hasBusTransitRef = useRef(hasBusTransit);

  useEffect(() => {

    selectedTeacherCourseRef.current = selectedTeacherCourse;

  }, [selectedTeacherCourse]);

  useEffect(() => {

    hasBusTransitRef.current = hasBusTransit;

  }, [hasBusTransit]);

  const tabToHash = (value: string) =>

    value === "friends"

      ? "batch"

      : value === "library"

        ? "courses"

        : value === "admin-attendance"

          ? "attendance"

          : value;

  useEffect(() => {

    let live = true;

    const navigate = async () => {

      const rawHash = location.hash.slice(1);

      if (!rawHash) {

        setTab(profile.role === "teacher" ? "home" : "timetable");

        if (profile.role === "teacher") setSelectedTeacherCourse(null);

        return;

      }

      const basePart = rawHash.split("?")[0];

      const queryPart = rawHash.includes("?") ? rawHash.split("?")[1] : "";

      const segments = basePart.split("/");

      const hash = segments[0];

      let id = segments[1] || null;

      if (!id && queryPart) {

        const params = new URLSearchParams(queryPart);

        id = params.get("file") || params.get("id");

      }

      const targetTab =

        hash === "batch"

          ? "friends"

          : hash === "settings"

            ? "profile"

            : hash === "courses"

              ? "library"

              : hash;

      if (

        [

          "home",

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

          "teachers",

          "archive",

          "question-bank",

        ].includes(targetTab)

      ) {

        if (targetTab === "attendance" || targetTab === "admin-attendance") {

          if (profile.role === "admin" || owner.data === true) {

            setTab("admin-attendance");

          } else {

            setTab("attendance");

          }

        } else if (targetTab === "transit" && !hasBusTransitRef.current) {

          setTab(profile.role === "teacher" ? "home" : "timetable");

        } else if (

          profile.role === "teacher" &&

          (targetTab === "friends" ||

            targetTab === "archive" ||

            targetTab === "question-bank" ||

            (!selectedTeacherCourseRef.current &&

              ["upcoming", "attendance", "library", "notices"].includes(targetTab)))

        ) {

          setTab("home");

        } else {

          setTab(targetTab);

          if (profile.role === "teacher" && targetTab === "home" && segments[1] !== "course") {

            setSelectedTeacherCourse(null);

          }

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

    selectedCourse: selectedTeacherCourse,

    allTeacherCourses: teacherCoursesQuery.data || [],

    onSelectTeacherCourse: (course) => {

      setSelectedTeacherCourse(course);

      setBatch(course.batch_id);

      if (location.hash !== `#home/course/${course.offering_id}`) {

        history.pushState(

          { classmateTab: "home", classmateTeacherCourse: course.offering_id },

          "",

          `/#home/course/${course.offering_id}`,

        );

      }

      if (typeof navigator !== "undefined" && navigator.vibrate) {

        try {

          navigator.vibrate(10);

        } catch {}

      }

    },

    onClearTeacherCourse: () => {

      if (history.state?.classmateTeacherCourse) {

        history.back();

      } else {

        setSelectedTeacherCourse(null);

        history.replaceState({ classmateTab: "home" }, "", "/#home");

      }

    },

    onNavigateTab: (target) => select(target),

    teacherCoursesLoading:

      batches.isPending ||

      ((batches.data || []).length > 0 && teacherCoursesQuery.isPending),

    teacherCoursesError: batches.error || teacherCoursesQuery.error,

    retryTeacherCourses: async () => {

      await batches.refetch();

      if ((batches.data || []).length > 0) await teacherCoursesQuery.refetch();

    },

    refreshProfile,

    ai: aiAccess.data === true ? () => select("ai") : undefined,

    manage: () => {

      if (tab === "manage") return;

      history.pushState({ classmateManage: true, classmateTab: "manage" }, "", "/#manage");

      setTab("manage");

    },

    leaveManage: () => {

      if (history.state?.classmateManage) history.back();

      else {

        history.replaceState({ classmateTab: "profile" }, "", "/#settings");

        setTab("profile");

      }

    },

    manageAttendance: () => {

      if (tab === "admin-attendance") return;

      history.pushState({ classmateAttendance: true, classmateTab: "admin-attendance" }, "", "/#attendance");

      setTab("admin-attendance");

    },

    transit: hasBusTransit ? () => {

      if (tab === "transit") return;

      history.pushState({ classmateTransit: true, classmateTab: "transit" }, "", "/#transit");

      setTab("transit");

    } : undefined,

    teachers: () => {

      if (tab === "teachers") return;

      history.pushState({ classmateTeachers: true, classmateTab: "teachers" }, "", "/#teachers");

      setTab("teachers");

    },

    openDrawer: () => setDrawerOpen(true),

    openBatchFund: () => setBatchFundModal(true),

    openWrapped: () => setWrappedOpen(true),

  };

  const isTeacher = profile.role === "teacher";

  const isAdmin = profile.role === "admin" || owner.data === true;

  const studentAttendanceCheck = useQuery({

    queryKey: [user, batch, "student-my-attendance"],

    enabled: Boolean(user && batch && !isTeacher && !isAdmin),

    staleTime: 60_000,

    queryFn: () =>

      rpc<{ total_classes_held?: number }>("student_my_attendance", {

        target_batch: batch,

      }),

  });

  const hasBatchAttendance = Boolean(

    (studentAttendanceCheck.data?.total_classes_held ?? 0) > 0,

  );

  useEffect(() => {

    if (

      !isTeacher &&

      !isAdmin &&

      studentAttendanceCheck.isSuccess &&

      !hasBatchAttendance &&

      tab === "attendance"

    ) {

      setTab("timetable");

    }

  }, [isTeacher, isAdmin, studentAttendanceCheck.isSuccess, hasBatchAttendance, tab]);

  const isTeacherLockedTab = (value: string) =>

    isTeacher &&

    !selectedTeacherCourse &&

    ["upcoming", "attendance", "library", "notices"].includes(value);

  const showTeacherNoticesTab =

    isTeacher && Boolean(selectedTeacherCourse) && tab !== "home";

  const deptArchiveLabel = `${String((info as Row)?.departments?.code || "CSE").toUpperCase()} Archive`;

  const desktopDestinations = isTeacher

    ? ([

        ["home", "Home", HomeIcon],

        ["timetable", "Timetable", CalendarDays],

        ["upcoming", "Classwork", ClipboardList],

        ["attendance", "Attendance", Radio],

        ["library", "Materials", BookOpen],

        ...(showTeacherNoticesTab ? ([["notices", "Notices", Bell]] as const) : []),

      ] as const)

    : ([

        ["timetable", "Timetable", CalendarDays],

        ["upcoming", "Classwork", ClipboardList],

        ...(isAdmin

          ? ([["admin-attendance", "Manage Attendance", Radio]] as const)

          : hasBatchAttendance

            ? ([["attendance", "Attendance", Radio]] as const)

            : []),

        ["notices", "Notices", Bell],

        ["library", "Course Materials", BookOpen],

        ["archive", deptArchiveLabel, ArchiveIcon],

        ["question-bank", "Question Bank", FileQuestion],

        ...(isAdmin || profile.is_cr

          ? ([["manage", "Batch Admin", LayoutGrid]] as const)

          : []),

      ] as const);



  const mobileDestinations = isTeacher

    ? ([

        ["home", "Home", HomeIcon],

        ["timetable", "Timetable", CalendarDays],

        ["upcoming", "Classwork", ClipboardList],

        ["attendance", "Attendance", Radio],

        ["library", "Materials", BookOpen],

        ...(showTeacherNoticesTab ? ([["notices", "Notices", Bell]] as const) : []),

        ["profile", "Profile", User],

      ] as const)

    : ([

        ["timetable", "Timetable", CalendarDays],

        ["notices", "Notices", Bell],

        ["library", "Courses", BookOpen],

        ["upcoming", "Tests", ClipboardList],

        ["profile", "Profile", User],

      ] as const);

  const select = (value: string) => {

    if (isTeacherLockedTab(value)) return;

    if (value === "archive") {

      setHighlightArchive(false);

      markFeatureSeen("department-archive-v1");

    }

    if (value === tab) return;

    setTab(value);

    const nextHash = `/#${

      isTeacher && value === "home" && selectedTeacherCourse

        ? `home/course/${selectedTeacherCourse.offering_id}`

        : tabToHash(value)

    }`;

    if (location.hash !== nextHash.slice(1)) {

      history.pushState({ classmateTab: value }, "", nextHash);

    }

  };

  const navigationTab =

    tab === "ai" ||

    tab === "teachers" ||

    tab === "transit" ||

    (!desktop && (tab === "admin-attendance" || tab === "friends"))

      ? "profile"

      : desktop && tab === "notices"

      ? isTeacher

        ? "home"

        : "timetable"

      : tab;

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

          {desktopDestinations.map(([value, label, Icon]) => {

            const locked = isTeacherLockedTab(value);

            return (

              <button

                key={value}

                data-destination={value}

                disabled={locked}

                title={locked ? "Select a course on Home to unlock" : undefined}

                aria-current={

                  navigationTab === value

                    ? "page"

                    : undefined

                }

                className={`${

                  navigationTab === value ? "selected" : ""

                }${value === "archive" && highlightArchive ? " feature-spotlight-pulse" : ""}`}

                style={locked ? { opacity: 0.45, cursor: "not-allowed" } : undefined}

                onClick={() => select(value)}

              >

                <span className="nav-icon"><Icon size={21} />{unreadCount(value)>0 && <span className="unread-badge" aria-label={`${unreadCount(value)} unread`}>{unreadCount(value)>99 ? "99+" : unreadCount(value)}</span>}</span>

                <span style={{ flex: 1, textAlign: "left" }}>{label}</span>

                {value === "archive" && highlightArchive && (

                  <span className="nav-new-pill">NEW</span>

                )}

                {locked && <Lock size={13} style={{ opacity: 0.7 }} />}

              </button>

            );

          })}

        </nav>

        {isTeacher && (teacherCoursesQuery.data || []).length > 0 && (

          <div className="sidebar-teacher-courses">

            <button

              type="button"

              className="sidebar-teacher-courses-head"

              onClick={() => setTeacherCoursesOpen((o) => !o)}

            >

              <span>Courses</span>

              {teacherCoursesOpen ? <ChevronDown size={14} /> : <ChevronRight size={14} />}

            </button>

            {teacherCoursesOpen && (

              <div className="sidebar-teacher-courses-list">

                {(teacherCoursesQuery.data || []).map((c) => {

                  const isActiveCourse = selectedTeacherCourse?.offering_id === c.offering_id;

                  return (

                    <button

                      key={c.offering_id}

                      type="button"

                      className={`sidebar-teacher-course-btn ${isActiveCourse ? "active" : ""}`}

                      onClick={() => {

                        ctx.onSelectTeacherCourse?.(c);

                      }}

                      title={`${c.course_code} · ${c.course_title} (${c.batch_label})`}

                    >

                      <span className="sidebar-teacher-course-badge">

                        {(c.course_code || c.course_title || "C")[0].toUpperCase()}

                      </span>

                      <span className="sidebar-teacher-course-label">

                        {c.course_code ? `${c.course_code} · ${c.course_title}` : c.course_title}

                      </span>

                    </button>

                  );

                })}

              </div>

            )}

          </div>

        )}

        <div

          className="sidebar-foot sidebar-foot-compact"

          ref={profileMenuRef}

          onMouseLeave={scheduleCloseProfileMenu}

        >

          {profileMenuOpen && (

            <div

              className="sidebar-profile-popover"

              role="menu"

              aria-label="Account menu"

              onMouseEnter={openProfileMenu}

            >

              <button

                type="button"

                role="menuitem"

                onClick={() => {

                  setProfileMenuOpen(false);

                  select("profile");

                }}

              >

                <Settings size={16} />

                <span>Settings</span>

              </button>

              {!isTeacher && (

                <>

                  <button

                    type="button"

                    role="menuitem"

                    onClick={() => {

                      setProfileMenuOpen(false);

                      setAndroidDownload(true);

                    }}

                  >

                    <Smartphone size={16} />

                    <span>Get Android app</span>

                  </button>

                  <div className="sidebar-popover-install">

                    <InstallWebApp />

                  </div>

                </>

              )}

              <button

                type="button"

                role="menuitem"

                onClick={() => {

                  setProfileMenuOpen(false);

                  setAboutDeveloper(true);

                }}

              >

                <Info size={16} />

                <span>About developer</span>

              </button>

              <div className="sidebar-popover-divider" />

              <button

                type="button"

                role="menuitem"

                className="danger"

                disabled={signingOut}

                onClick={async () => {

                  setProfileMenuOpen(false);

                  setSigningOut(true);

                  try {

                    await signOut();

                  } catch (e) {

                    setLinkError(e);

                    setSigningOut(false);

                  }

                }}

              >

                <LogOut size={16} />

                <span>{signingOut ? "Signing out…" : "Sign out"}</span>

              </button>

            </div>

          )}

          <div className="sidebar-profile-bar">

            <button

              type="button"

              className="sidebar-profile-main"

              onClick={() => select("profile")}

              title="Open settings"

            >

              <span className="sidebar-profile-avatar">

                {profile?.avatar_url ? (

                  <img

                    src={profile.avatar_url}

                    alt={profile.full_name || "Profile"}

                    className="sidebar-profile-avatar-img"

                  />

                ) : (

                  String(profile?.full_name || "C").trim().charAt(0).toUpperCase() || "C"

                )}

              </span>

              <span className="sidebar-profile-meta">

                <strong>{profile?.full_name || "Account"}</strong>

                <small>{profile?.roll || profile?.role || "Student"}</small>

              </span>

            </button>

            <button

              type="button"

              className="sidebar-bar-icon-btn"

              aria-label={theme === "dark" ? "Switch to light mode" : "Switch to dark mode"}

              title={theme === "dark" ? "Light mode" : "Dark mode"}

              onClick={() => setTheme(theme === "dark" ? "light" : "dark")}

            >

              {theme === "dark" ? <Sun size={16} /> : <Moon size={16} />}

            </button>

            <button

              type="button"

              className={`sidebar-bar-icon-btn more ${profileMenuOpen ? "active" : ""}`}

              aria-label="More account actions"

              aria-haspopup="menu"

              aria-expanded={profileMenuOpen}

              onMouseEnter={openProfileMenu}

              onClick={() => setProfileMenuOpen((v) => !v)}

            >

              <MoreHorizontal size={17} />

            </button>

          </div>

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

            key={isTeacher ? "teacher-workspace" : batch}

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

      <FeatureSpotlight

        deptCode={String((info as Row)?.departments?.code || "CSE").toUpperCase()}

        enabled={!isTeacher && Boolean(batch)}

        onHighlightTab={setHighlightArchive}

        onExplore={() => {

          setHighlightArchive(false);

          select("archive");

        }}

      />

      {(profile.is_cr || profile.role === "admin" || owner.data === true) &&

        Boolean((info as Row)?.id) &&

        "term_confirmed_at" in (info as Row) &&

        !(info as Row).term_confirmed_at && (

          <TermPromptModal

            batchInfo={info as Row}

            batchLabel={`${String((info as Row)?.departments?.code || "").toUpperCase()} Batch ${(info as Row)?.batch_number || ""}`.trim()}

            onDone={async () => {

              await qc.invalidateQueries({ queryKey: [user] });

              await batches.refetch();

            }}

          />

        )}

      <HamburgerDrawer

        ctx={ctx}

        isOpen={drawerOpen}

        onClose={() => setDrawerOpen(false)}

        theme={theme}

        setTheme={setTheme}

        signOut={signOut}

        showAttendance={hasBatchAttendance}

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

        onOpenWrapped={() => setWrappedOpen(true)}

      />

      {wrappedOpen && (

        <Suspense fallback={null}>

          <Wrapped2026Modal ctx={ctx} onClose={() => setWrappedOpen(false)} />

        </Suspense>

      )}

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

          const locked = isTeacherLockedTab(value);

          return (

            <button

              key={value}

              disabled={locked}

              title={locked ? "Select a course on Home to unlock" : undefined}

              aria-current={isSelected ? "page" : undefined}

              aria-label={label}

              className={isSelected ? "selected" : ""}

              style={locked ? { opacity: 0.42, cursor: "not-allowed" } : undefined}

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
                  <Icon size={21} strokeWidth={isSelected ? 2.4 : 1.9} />
                  {value !== "notices" && unreadCount(value) > 0 && (
                    <span
                      className="ig-badge-dot"
                      aria-label={`${unreadCount(value)} unread updates`}
                    />
                  )}
                </span>
              )}
              <span className="bottom-nav-label">{label}</span>
            </button>

          );

        })}

      </nav>



      <WebPushPrompt userId={profile?.id} />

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

                if (t.kind === "semester_update") {

                  select("home");

                } else if (t.kind === "blood_request") {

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

