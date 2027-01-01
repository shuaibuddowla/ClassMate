"use client";

import React, { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  X,
  Play,
  Pause,
  ChevronLeft,
  ChevronRight,
  Download,
  Share2,
  RotateCcw,
  Sparkles,
  Bell,
  ClipboardCheck,
  BookOpen,
  GraduationCap,
  Flame,
  Award,
  Users,
  Calendar,
} from "lucide-react";
import type { Context } from "./app";
import { supabase, rpc } from "@/lib/api";
import { academicSession } from "@/lib/academic-session";
import "./wrapped-2026.css";

const TOTAL_SLIDES = 8;
const SLIDE_DURATION_MS = 6200;
const MONTH_LABELS = ["J", "F", "M", "A", "M", "J", "J", "A", "S", "O", "N", "D"];
const FULL_MONTHS = [
  "January",
  "February",
  "March",
  "April",
  "May",
  "June",
  "July",
  "August",
  "September",
  "October",
  "November",
  "December",
];
const DAY_NAMES = [
  "Sunday",
  "Monday",
  "Tuesday",
  "Wednesday",
  "Thursday",
  "Friday",
  "Saturday",
];

type WrappedStats = {
  loaded: boolean;
  yearLabel: string;
  noticeCount: number;
  pollCount: number;
  monthlyNotices: number[];
  peakMonthIndex: number;
  peakDayIndex: number;
  peakHour: number;
  latestNoticeTitle: string;
  assessmentCount: number;
  upcomingCount: number;
  resourceCount: number;
  resourceMb: number;
  topCategory: string;
  batchmateCount: number;
  courseCount: number;
  courseCodes: string[];
};

function useCountUp(target: number, active: boolean, durationMs = 800): number {
  const [value, setValue] = useState(0);
  useEffect(() => {
    if (!active) return;
    let raf = 0;
    const start = performance.now();
    const tick = (now: number) => {
      const p = Math.min(1, (now - start) / durationMs);
      const eased = 1 - Math.pow(1 - p, 3);
      setValue(Math.round(target * eased));
      if (p < 1) raf = requestAnimationFrame(tick);
    };
    raf = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(raf);
  }, [target, active, durationMs]);
  return value;
}

function getBatchLabel(ctx: Context): string {
  const bi = ctx.batchInfo as Record<string, any> | undefined;
  const dept = bi?.departments?.code?.toUpperCase() || "CSE";
  const num = bi?.batch_number ? `Batch ${bi.batch_number}` : "";
  if (num) return `${dept} ${num}`;
  if (bi?.academic_session) return `Session ${academicSession(bi.academic_session)}`;
  return "MBSTU";
}

function getRoleLabel(ctx: Context): string {
  if (ctx.owner || ctx.profile?.role === "admin") return "Admin";
  if (ctx.profile?.role === "teacher") return "Faculty";
  if (ctx.profile?.is_cr) return "Class Representative";
  return "Student";
}

function computePersona(stats: WrappedStats, roleLabel: string) {
  if (roleLabel === "Faculty") {
    return {
      title: "The Campus Mentor",
      tagline: "Guiding sessions, dropping clarity, and keeping the syllabus sharp all year long.",
      traits: ["Syllabus Pro", "Notice Beacon", "2026 Icon"],
      color: "#60a5fa",
    };
  }
  if (roleLabel === "Class Representative" || roleLabel === "Admin") {
    return {
      title: "The Batch Captain",
      tagline: "The signal in the noise. When the batch needed an update, you kept everyone synced.",
      traits: ["Quick Responder", "Schedule Keeper", "Team Anchor"],
      color: "#a78bfa",
    };
  }
  if (stats.resourceCount >= 20) {
    return {
      title: "The Archive Scholar",
      tagline: "Fueling exam nights with slides, notes, and shared knowledge across every course.",
      traits: ["Resource Collector", "Exam Ready", "Night Studier"],
      color: "#38bdf8",
    };
  }
  if (stats.assessmentCount >= 12) {
    return {
      title: "The Deadline Ninja",
      tagline: "Dodging surprise quizzes, conquering lab reports, and crossing the 2026 finish line.",
      traits: ["CT Survivor", "Lab Ready", "Momentum Built"],
      color: "#34d399",
    };
  }
  return {
    title: "The Campus Strategist",
    tagline: "Zero chaos, full context. You stayed ahead of every routine, bus, and notice in 2026.",
    traits: ["Synced Up", "Smart Routine", "2027 Ready"],
    color: "#fbbf24",
  };
}

function getVibeLabel(peakHour: number): string {
  if (peakHour >= 21 || peakHour < 5) return "Late-Night Crew";
  if (peakHour < 11) return "Early Bird Squad";
  if (peakHour < 17) return "Midday Hustlers";
  return "Evening Planners";
}

function initialsOf(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  if (!parts.length) return "CM";
  return (parts[0][0] + (parts[1]?.[0] || "")).toUpperCase();
}

export function Wrapped2026Modal({
  ctx,
  onClose,
}: {
  ctx: Context;
  onClose: () => void;
}) {
  const [slide, setSlide] = useState(0);
  const [paused, setPaused] = useState(false);
  const [progress, setProgress] = useState(0);
  const [toast, setToast] = useState<string | null>(null);
  const [downloading, setDownloading] = useState(false);
  const holdPausedRef = useRef(false);

  const fullName = ctx.profile?.full_name?.trim() || "ClassMate Explorer";
  const studentId = ctx.profile?.student_id?.trim() || "";
  const batchLabel = getBatchLabel(ctx);
  const roleLabel = getRoleLabel(ctx);

  const fallbackCourseCodes = useMemo(
    () =>
      (ctx.courses || [])
        .map((c) => String(c.course_code || c.code || "").trim())
        .filter(Boolean)
        .slice(0, 12),
    [ctx.courses],
  );

  const [stats, setStats] = useState<WrappedStats>(() => ({
    loaded: false,
    yearLabel: "2026",
    noticeCount: 0,
    pollCount: 0,
    monthlyNotices: Array(12).fill(0),
    peakMonthIndex: 10,
    peakDayIndex: 2,
    peakHour: 20,
    latestNoticeTitle: "",
    assessmentCount: 0,
    upcomingCount: 0,
    resourceCount: 0,
    resourceMb: 0,
    topCategory: "Slides & Notes",
    batchmateCount: 0,
    courseCount: fallbackCourseCodes.length || ctx.courses?.length || 0,
    courseCodes: fallbackCourseCodes,
  }));

  const showToast = useCallback((msg: string) => {
    setToast(msg);
    window.setTimeout(() => {
      setToast((curr) => (curr === msg ? null : curr));
    }, 2400);
  }, []);

  // Load real batch stats safely (read-only)
  useEffect(() => {
    let active = true;
    const loadStats = async () => {
      if (!ctx.batch || typeof navigator === "undefined" || !navigator.onLine) {
        if (active) setStats((s) => ({ ...s, loaded: true }));
        return;
      }

      const db = supabase().schema("classmate");
      const yearStart = "2026-01-01T00:00:00.000Z";

      const [noticesRes, assessmentsRes, filesRes, friendsRes] =
        await Promise.allSettled([
          db
            .from("notices")
            .select("id,title,published_at,poll_id")
            .eq("batch_id", ctx.batch)
            .order("published_at", { ascending: false })
            .limit(400),
          db
            .from("assessments")
            .select("id,due_at,title")
            .eq("batch_id", ctx.batch)
            .limit(300),
          db
            .from("file_metadata")
            .select("id,category,size_bytes,created_at")
            .eq("batch_id", ctx.batch)
            .eq("status", "active")
            .limit(400),
          rpc<any[]>("batch_friend_details", { target_batch: ctx.batch }),
        ]);

      if (!active) return;

      const monthly = Array(12).fill(0);
      const dayCounts = Array(7).fill(0);
      const hourCounts = Array(24).fill(0);
      let noticeCount = 0;
      let pollCount = 0;
      let latestNoticeTitle = "";
      let yearLabel = "2026";

      if (noticesRes.status === "fulfilled" && Array.isArray(noticesRes.value.data)) {
        const allNotices = noticesRes.value.data as any[];
        const notices2026 = allNotices.filter(
          (n) => typeof n.published_at === "string" && n.published_at >= yearStart,
        );
        const target = notices2026.length > 0 ? notices2026 : allNotices;
        if (notices2026.length === 0 && allNotices.length > 0) {
          yearLabel = "All-Time";
        }
        noticeCount = target.length;
        latestNoticeTitle = String(target[0]?.title || "").trim();
        for (const n of target) {
          if (n.poll_id) pollCount += 1;
          if (n.published_at) {
            const d = new Date(n.published_at);
            if (!Number.isNaN(d.getTime())) {
              monthly[d.getMonth()] += 1;
              dayCounts[d.getDay()] += 1;
              hourCounts[d.getHours()] += 1;
            }
          }
        }
      }

      const maxMonth = Math.max(...monthly);
      const peakMonthIndex = maxMonth > 0 ? monthly.indexOf(maxMonth) : 10;
      const maxDay = Math.max(...dayCounts);
      const peakDayIndex = maxDay > 0 ? dayCounts.indexOf(maxDay) : 2;
      const maxHour = Math.max(...hourCounts);
      const peakHour = maxHour > 0 ? hourCounts.indexOf(maxHour) : 20;

      let assessmentCount = 0;
      let upcomingCount = 0;
      if (
        assessmentsRes.status === "fulfilled" &&
        Array.isArray(assessmentsRes.value.data)
      ) {
        const list = assessmentsRes.value.data as any[];
        const nowIso = new Date().toISOString();
        const in2026 = list.filter(
          (a) => typeof a.due_at === "string" && a.due_at.startsWith("2026"),
        );
        const chosen = in2026.length > 0 ? in2026 : list;
        assessmentCount = chosen.length;
        upcomingCount = list.filter(
          (a) => typeof a.due_at === "string" && a.due_at >= nowIso,
        ).length;
      }

      let resourceCount = 0;
      let resourceMb = 0;
      let topCategory = "Slides & Notes";
      if (filesRes.status === "fulfilled" && Array.isArray(filesRes.value.data)) {
        const list = filesRes.value.data as any[];
        const in2026 = list.filter(
          (f) => typeof f.created_at === "string" && f.created_at >= yearStart,
        );
        const chosen = in2026.length > 0 ? in2026 : list;
        resourceCount = chosen.length;
        const totalBytes = chosen.reduce(
          (acc, f) => acc + (Number(f.size_bytes) || 0),
          0,
        );
        resourceMb = Math.round((totalBytes / (1024 * 1024)) * 10) / 10;
        const catMap: Record<string, number> = {};
        for (const f of chosen) {
          const cat = String(f.category || "").trim();
          if (cat) catMap[cat] = (catMap[cat] || 0) + 1;
        }
        const top = Object.entries(catMap).sort((a, b) => b[1] - a[1])[0];
        if (top) {
          topCategory = top[0]
            .replace(/[_-]+/g, " ")
            .replace(/\b\w/g, (m) => m.toUpperCase());
        }
      }

      let batchmateCount = 0;
      if (friendsRes.status === "fulfilled" && Array.isArray(friendsRes.value)) {
        batchmateCount = friendsRes.value.length;
      }

      setStats({
        loaded: true,
        yearLabel,
        noticeCount,
        pollCount,
        monthlyNotices: monthly,
        peakMonthIndex,
        peakDayIndex,
        peakHour,
        latestNoticeTitle,
        assessmentCount,
        upcomingCount,
        resourceCount,
        resourceMb,
        topCategory,
        batchmateCount,
        courseCount: fallbackCourseCodes.length || ctx.courses?.length || 0,
        courseCodes: fallbackCourseCodes,
      });
    };

    loadStats().catch(() => {
      if (active) setStats((s) => ({ ...s, loaded: true }));
    });
    return () => {
      active = false;
    };
  }, [ctx.batch, ctx.courses, fallbackCourseCodes]);

  const goNext = useCallback(() => {
    setProgress(0);
    setSlide((s) => (s < TOTAL_SLIDES - 1 ? s + 1 : s));
  }, []);

  const goPrev = useCallback(() => {
    setProgress(0);
    setSlide((s) => (s > 0 ? s - 1 : 0));
  }, []);

  // Auto-advance timer (stops on final summary slide)
  useEffect(() => {
    if (paused || slide >= TOTAL_SLIDES - 1) return;
    const stepMs = 50;
    const timer = window.setInterval(() => {
      if (holdPausedRef.current) return;
      setProgress((prev) => {
        const next = prev + (stepMs / SLIDE_DURATION_MS) * 100;
        if (next >= 100) {
          setSlide((s) => Math.min(TOTAL_SLIDES - 1, s + 1));
          return 0;
        }
        return next;
      });
    }, stepMs);
    return () => window.clearInterval(timer);
  }, [paused, slide]);

  // Keyboard shortcuts
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
      else if (e.key === "ArrowRight") goNext();
      else if (e.key === "ArrowLeft") goPrev();
      else if (e.key === " ") {
        e.preventDefault();
        setPaused((p) => !p);
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [goNext, goPrev, onClose]);

  const persona = useMemo(() => computePersona(stats, roleLabel), [stats, roleLabel]);
  const vibe = getVibeLabel(stats.peakHour);

  const animatedNotices = useCountUp(stats.noticeCount, slide === 1);
  const animatedAssessments = useCountUp(stats.assessmentCount, slide === 2);
  const animatedResources = useCountUp(stats.resourceCount, slide === 3);
  const animatedCourses = useCountUp(stats.courseCount, slide === 4);
  const animatedBatchmates = useCountUp(stats.batchmateCount, slide === 5);

  // Download 1080x1920 vertical story PNG via HTML5 Canvas
  const handleDownloadCard = useCallback(async () => {
    setDownloading(true);
    try {
      const canvas = document.createElement("canvas");
      canvas.width = 1080;
      canvas.height = 1920;
      const g = canvas.getContext("2d");
      if (!g) throw new Error("Canvas unavailable");

      // Rich vertical gradient background
      const bg = g.createLinearGradient(0, 0, 1080, 1920);
      bg.addColorStop(0, "#1e1b4b");
      bg.addColorStop(0.45, "#0f172a");
      bg.addColorStop(1, "#020617");
      g.fillStyle = bg;
      g.fillRect(0, 0, 1080, 1920);

      // Decorative glow circles
      const drawGlow = (x: number, y: number, r: number, color: string) => {
        const rad = g.createRadialGradient(x, y, 0, x, y, r);
        rad.addColorStop(0, color);
        rad.addColorStop(1, "rgba(0,0,0,0)");
        g.fillStyle = rad;
        g.beginPath();
        g.arc(x, y, r, 0, Math.PI * 2);
        g.fill();
      };
      drawGlow(200, 260, 460, "rgba(168, 85, 247, 0.45)");
      drawGlow(900, 1520, 500, "rgba(236, 72, 153, 0.35)");
      drawGlow(860, 420, 340, "rgba(56, 189, 248, 0.28)");

      // Brand header pill
      g.fillStyle = "rgba(255,255,255,0.12)";
      roundRect(g, 90, 130, 380, 70, 35);
      g.fill();
      g.fillStyle = "#f8fafc";
      g.font = "800 30px system-ui, -apple-system, sans-serif";
      g.fillText("CLASSMATE · 2026", 132, 176);

      // Hero heading
      g.fillStyle = "#fde047";
      g.font = "800 32px system-ui, -apple-system, sans-serif";
      g.fillText("YEAR IN REVIEW", 96, 330);

      g.fillStyle = "#ffffff";
      g.font = "900 84px system-ui, -apple-system, sans-serif";
      g.fillText(fullName.slice(0, 22), 96, 430);

      g.fillStyle = "rgba(226,232,240,0.82)";
      g.font = "600 36px system-ui, -apple-system, sans-serif";
      g.fillText(
        [batchLabel, studentId || roleLabel].filter(Boolean).join(" · "),
        96,
        490,
      );

      // 2x2 Stats Grid
      const cards = [
        { label: "NOTICES", value: String(stats.noticeCount), sub: `Peak: ${FULL_MONTHS[stats.peakMonthIndex]}` },
        { label: "ASSESSMENTS", value: String(stats.assessmentCount), sub: `${stats.upcomingCount} upcoming` },
        { label: "RESOURCES", value: String(stats.resourceCount), sub: stats.resourceMb > 0 ? `${stats.resourceMb} MB shared` : stats.topCategory },
        { label: "COURSES", value: String(stats.courseCount), sub: stats.batchmateCount > 0 ? `${stats.batchmateCount} batchmates` : vibe },
      ];

      cards.forEach((c, idx) => {
        const col = idx % 2;
        const row = Math.floor(idx / 2);
        const x = 90 + col * 462;
        const y = 600 + row * 310;
        g.fillStyle = "rgba(255,255,255,0.09)";
        roundRect(g, x, y, 438, 280, 36);
        g.fill();
        g.strokeStyle = "rgba(255,255,255,0.16)";
        g.lineWidth = 2;
        g.stroke();

        g.fillStyle = "rgba(226,232,240,0.75)";
        g.font = "800 26px system-ui, -apple-system, sans-serif";
        g.fillText(c.label, x + 36, y + 66);

        g.fillStyle = "#ffffff";
        g.font = "900 104px system-ui, -apple-system, sans-serif";
        g.fillText(c.value, x + 36, y + 186);

        g.fillStyle = "#fde68a";
        g.font = "600 28px system-ui, -apple-system, sans-serif";
        g.fillText(c.sub, x + 36, y + 236);
      });

      // Persona banner
      g.fillStyle = "rgba(255,255,255,0.11)";
      roundRect(g, 90, 1270, 900, 290, 40);
      g.fill();
      g.strokeStyle = "rgba(253,224,71,0.45)";
      g.lineWidth = 3;
      g.stroke();

      g.fillStyle = "#fde047";
      g.font = "800 26px system-ui, -apple-system, sans-serif";
      g.fillText("MY 2026 CLASSMATE PERSONA", 136, 1340);

      g.fillStyle = "#ffffff";
      g.font = "900 56px system-ui, -apple-system, sans-serif";
      g.fillText(persona.title, 136, 1418);

      g.fillStyle = "rgba(241,245,249,0.85)";
      g.font = "600 28px system-ui, -apple-system, sans-serif";
      g.fillText(`${DAY_NAMES[stats.peakDayIndex]} Peak · ${vibe}`, 136, 1490);

      // Footer
      g.fillStyle = "rgba(226,232,240,0.68)";
      g.font = "700 28px system-ui, -apple-system, sans-serif";
      g.fillText("classmatebd.vercel.app · Happy New Year 2027", 96, 1790);

      const url = canvas.toDataURL("image/png");
      const a = document.createElement("a");
      a.href = url;
      a.download = `classmate-2026-wrapped-${batchLabel.toLowerCase().replace(/\s+/g, "-")}.png`;
      a.click();
      showToast("Story card downloaded!");
    } catch {
      showToast("Could not generate image.");
    } finally {
      setDownloading(false);
    }
  }, [batchLabel, fullName, persona.title, roleLabel, showToast, stats, studentId, vibe]);

  const handleShareCaption = useCallback(async () => {
    const caption = [
      `My ClassMate 2026 Wrapped (${batchLabel})`,
      `• ${stats.noticeCount} notices stayed on top of`,
      `• ${stats.assessmentCount} assessments tracked`,
      `• ${stats.resourceCount} library resources shared`,
      `• Persona: ${persona.title}`,
      `Ready for 2027 on ClassMate!`,
    ].join("\n");

    try {
      if (navigator.share) {
        await navigator.share({ title: "ClassMate 2026 Wrapped", text: caption });
        showToast("Shared!");
      } else {
        await navigator.clipboard.writeText(caption);
        showToast("Summary copied to clipboard!");
      }
    } catch {
      // User cancelled share dialog
    }
  }, [batchLabel, persona.title, showToast, stats]);

  const maxBar = Math.max(1, ...stats.monthlyNotices);

  return (
    <div
      className="cmw-backdrop"
      role="dialog"
      aria-modal="true"
      aria-label="ClassMate 2026 Wrapped"
      onMouseDown={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
    >
      <div
        className={`cmw-stage cmw-theme-${slide}`}
        onPointerDown={() => {
          holdPausedRef.current = true;
        }}
        onPointerUp={() => {
          holdPausedRef.current = false;
        }}
        onPointerLeave={() => {
          holdPausedRef.current = false;
        }}
      >
        <div className="cmw-orb cmw-orb-1" />
        <div className="cmw-orb cmw-orb-2" />
        <div className="cmw-orb cmw-orb-3" />

        {/* Progress + Header */}
        <div className="cmw-top">
          <div className="cmw-progress-row">
            {Array.from({ length: TOTAL_SLIDES }).map((_, i) => (
              <div
                key={i}
                className={`cmw-progress-track ${i < slide ? "done" : ""}`}
              >
                <div
                  className="cmw-progress-fill"
                  style={{
                    width:
                      i < slide
                        ? "100%"
                        : i === slide
                        ? slide === TOTAL_SLIDES - 1
                          ? "100%"
                          : `${progress}%`
                        : "0%",
                  }}
                />
              </div>
            ))}
          </div>

          <div className="cmw-header-row">
            <span className="cmw-brand-pill">
              <Sparkles size={13} />
              ClassMate Wrapped · {stats.yearLabel}
            </span>
            <div className="cmw-controls">
              {slide < TOTAL_SLIDES - 1 && (
                <button
                  type="button"
                  className="cmw-icon-btn"
                  onClick={() => setPaused((p) => !p)}
                  aria-label={paused ? "Resume story" : "Pause story"}
                >
                  {paused ? <Play size={15} /> : <Pause size={15} />}
                </button>
              )}
              <button
                type="button"
                className="cmw-icon-btn"
                onClick={onClose}
                aria-label="Close Wrapped"
              >
                <X size={17} />
              </button>
            </div>
          </div>
        </div>

        {/* Left / Right tap zones */}
        {slide < TOTAL_SLIDES - 1 && (
          <>
            <button
              type="button"
              className="cmw-tap-zone cmw-tap-left"
              onClick={goPrev}
              aria-label="Previous slide"
            />
            <button
              type="button"
              className="cmw-tap-zone cmw-tap-right"
              onClick={goNext}
              aria-label="Next slide"
            />
          </>
        )}

        {/* Active Slide */}
        <div className="cmw-body" key={slide}>
          {slide === 0 && (
            <>
              <div className="cmw-avatar-ring">
                <div className="cmw-avatar-inner">
                  {ctx.profile?.avatar_url ? (
                    <img src={String(ctx.profile.avatar_url)} alt={fullName} />
                  ) : (
                    initialsOf(fullName)
                  )}
                </div>
              </div>
              <span className="cmw-eyebrow">
                <Sparkles size={13} /> Happy New Year&apos;s Eve
              </span>
              <h2 className="cmw-hero-title">
                Your {stats.yearLabel} on ClassMate.
              </h2>
              <p className="cmw-hero-sub">
                Hey <strong>{fullName.split(" ")[0]}</strong> — here&apos;s a quick
                recap of what <strong>{batchLabel}</strong> accomplished together
                this year.
              </p>
              <div className="cmw-glass-grid">
                <div className="cmw-glass-tile">
                  <strong>{roleLabel === "Class Representative" ? "CR" : roleLabel}</strong>
                  <span>Your Role</span>
                </div>
                <div className="cmw-glass-tile">
                  <strong>{batchLabel}</strong>
                  <span>Active Batch</span>
                </div>
              </div>
            </>
          )}

          {slide === 1 && (
            <>
              <span className="cmw-eyebrow">
                <Bell size={13} /> The Notice Pulse
              </span>
              <div className="cmw-big-num">{animatedNotices}</div>
              <div className="cmw-stat-label">
                {stats.noticeCount === 1 ? "notice" : "notices"} kept your batch in sync
              </div>
              <p className="cmw-hero-sub">
                {stats.pollCount > 0
                  ? `Including ${stats.pollCount} interactive batch poll${stats.pollCount === 1 ? "" : "s"} where everyone had a voice.`
                  : `Your loudest month was ${FULL_MONTHS[stats.peakMonthIndex]}.`}
              </p>

              <div className="cmw-bars-card">
                <div className="cmw-bars-header">
                  <span>Monthly Notice Activity</span>
                  <span>Peak: {FULL_MONTHS[stats.peakMonthIndex].slice(0, 3)}</span>
                </div>
                <div className="cmw-bars-grid">
                  {stats.monthlyNotices.map((count, i) => {
                    const pct = count > 0 ? Math.max(14, (count / maxBar) * 100) : 8;
                    return (
                      <div className="cmw-bar-col" key={i}>
                        <div
                          className={`cmw-bar ${i === stats.peakMonthIndex && count > 0 ? "peak" : ""}`}
                          style={{ height: `${pct}%` }}
                          title={`${FULL_MONTHS[i]}: ${count}`}
                        />
                        <span className="cmw-bar-month">{MONTH_LABELS[i]}</span>
                      </div>
                    );
                  })}
                </div>
              </div>
            </>
          )}

          {slide === 2 && (
            <>
              <span className="cmw-eyebrow">
                <ClipboardCheck size={13} /> Assessments Survived
              </span>
              <div className="cmw-big-num">{animatedAssessments}</div>
              <div className="cmw-stat-label">
                class tests, labs &amp; deadlines tracked
              </div>
              <p className="cmw-hero-sub">
                From surprise quizzes to semester finals — you showed up, kept the
                countdown moving, and made it through.
              </p>
              <div className="cmw-glass-grid">
                <div className="cmw-glass-tile">
                  <strong>{stats.upcomingCount}</strong>
                  <span>Still Ahead</span>
                </div>
                <div className="cmw-glass-tile">
                  <strong>{Math.max(0, stats.assessmentCount - stats.upcomingCount)}</strong>
                  <span>Behind You</span>
                </div>
              </div>
              {stats.latestNoticeTitle && (
                <div className="cmw-quote-card">
                  Latest buzz: &ldquo;{stats.latestNoticeTitle.slice(0, 90)}&rdquo;
                </div>
              )}
            </>
          )}

          {slide === 3 && (
            <>
              <span className="cmw-eyebrow">
                <BookOpen size={13} /> Knowledge Library
              </span>
              <div className="cmw-big-num">{animatedResources}</div>
              <div className="cmw-stat-label">
                slides, PDFs &amp; notes ready anytime
              </div>
              <div className="cmw-glass-grid">
                <div className="cmw-glass-tile">
                  <strong>{stats.resourceMb > 0 ? `${stats.resourceMb} MB` : "Cloud"}</strong>
                  <span>Shared Material</span>
                </div>
                <div className="cmw-glass-tile">
                  <strong style={{ fontSize: 16 }}>{stats.topCategory}</strong>
                  <span>Top Category</span>
                </div>
              </div>
              <div className="cmw-quote-card">
                Exam-eve PDF hunts hit different when everything is organized in one place.
              </div>
            </>
          )}

          {slide === 4 && (
            <>
              <span className="cmw-eyebrow">
                <GraduationCap size={13} /> Your Course Lineup
              </span>
              <div className="cmw-big-num">{animatedCourses}</div>
              <div className="cmw-stat-label">
                active courses on your radar
              </div>
              <p className="cmw-hero-sub">
                Every lecture, lab, and attendance session lined up in your pocket.
              </p>
              {stats.courseCodes.length > 0 ? (
                <div className="cmw-course-wrap">
                  {stats.courseCodes.map((code) => (
                    <span className="cmw-course-pill" key={code}>
                      {code}
                    </span>
                  ))}
                </div>
              ) : (
                <div className="cmw-quote-card">
                  Your courses are synced automatically whenever your semester opens.
                </div>
              )}
            </>
          )}

          {slide === 5 && (
            <>
              <span className="cmw-eyebrow">
                <Flame size={13} /> Batch Rhythm
              </span>
              <h2 className="cmw-hero-title">
                Peak {DAY_NAMES[stats.peakDayIndex]} energy.
              </h2>
              <p className="cmw-hero-sub">
                Your batch hits its stride as the <strong>{vibe}</strong> — keeping
                everyone updated when it matters most.
              </p>
              <div className="cmw-glass-grid">
                <div className="cmw-glass-tile">
                  <strong>{animatedBatchmates || "Your"}</strong>
                  <span>{stats.batchmateCount ? "Batchmates" : "Squad Synced"}</span>
                </div>
                <div className="cmw-glass-tile">
                  <strong>
                    <Calendar size={18} style={{ display: "inline", marginRight: 6 }} />
                    {DAY_NAMES[stats.peakDayIndex].slice(0, 3)}
                  </strong>
                  <span>Busiest Day</span>
                </div>
              </div>
              <div className="cmw-quote-card">
                <Users size={14} style={{ display: "inline", marginRight: 6 }} />
                Here&apos;s to fewer canceled buses and 100% lab attendance in 2027.
              </div>
            </>
          )}

          {slide === 6 && (
            <>
              <div className="cmw-persona-badge" style={{ color: persona.color }}>
                <Award size={40} />
              </div>
              <span className="cmw-eyebrow">
                <Sparkles size={13} /> Your {stats.yearLabel} Persona
              </span>
              <h2 className="cmw-hero-title">{persona.title}</h2>
              <p className="cmw-hero-sub">{persona.tagline}</p>
              <div className="cmw-trait-row">
                {persona.traits.map((t) => (
                  <span className="cmw-trait-chip" key={t}>
                    {t}
                  </span>
                ))}
              </div>
            </>
          )}

          {slide === 7 && (
            <>
              <div className="cmw-poster">
                <div className="cmw-poster-head">
                  <div className="cmw-poster-user">
                    <div
                      className="cmw-avatar-inner"
                      style={{ width: 42, height: 42, fontSize: 15, border: "2px solid rgba(255,255,255,0.28)" }}
                    >
                      {ctx.profile?.avatar_url ? (
                        <img src={String(ctx.profile.avatar_url)} alt={fullName} />
                      ) : (
                        initialsOf(fullName)
                      )}
                    </div>
                    <div>
                      <strong>{fullName}</strong>
                      <small>{batchLabel}</small>
                    </div>
                  </div>
                  <span className="cmw-poster-year">{stats.yearLabel}</span>
                </div>

                <div className="cmw-poster-stats">
                  <div className="cmw-poster-cell">
                    <strong>{stats.noticeCount}</strong>
                    <span>Notices</span>
                  </div>
                  <div className="cmw-poster-cell">
                    <strong>{stats.assessmentCount}</strong>
                    <span>Assessments</span>
                  </div>
                  <div className="cmw-poster-cell">
                    <strong>{stats.resourceCount}</strong>
                    <span>Resources</span>
                  </div>
                  <div className="cmw-poster-cell">
                    <strong>{stats.courseCount}</strong>
                    <span>Courses</span>
                  </div>
                </div>

                <div className="cmw-poster-persona">
                  <span>{persona.title}</span>
                  <span style={{ color: "#fde047" }}>
                    {FULL_MONTHS[stats.peakMonthIndex].slice(0, 3)} Peak
                  </span>
                </div>
              </div>

              <div className="cmw-actions">
                <button
                  type="button"
                  className="cmw-btn-primary"
                  onClick={handleDownloadCard}
                  disabled={downloading}
                >
                  <Download size={17} />
                  {downloading ? "Generating Story..." : "Download Story Card (PNG)"}
                </button>
                <div className="cmw-btn-row">
                  <button
                    type="button"
                    className="cmw-btn-secondary"
                    onClick={handleShareCaption}
                  >
                    <Share2 size={15} /> Share
                  </button>
                  <button
                    type="button"
                    className="cmw-btn-secondary"
                    onClick={() => {
                      setSlide(0);
                      setProgress(0);
                      setPaused(false);
                    }}
                  >
                    <RotateCcw size={15} /> Replay
                  </button>
                </div>
              </div>
            </>
          )}
        </div>

        {toast && <div className="cmw-toast">{toast}</div>}

        {/* Footer Controls */}
        <div className="cmw-footer">
          <button
            type="button"
            className="cmw-nav-pill"
            onClick={goPrev}
            disabled={slide === 0}
          >
            <ChevronLeft size={14} /> Back
          </button>
          <span>
            {slide + 1} / {TOTAL_SLIDES}
          </span>
          <button
            type="button"
            className="cmw-nav-pill"
            onClick={slide === TOTAL_SLIDES - 1 ? onClose : goNext}
          >
            {slide === TOTAL_SLIDES - 1 ? "Done" : "Next"}
            {slide < TOTAL_SLIDES - 1 && <ChevronRight size={14} />}
          </button>
        </div>
      </div>
    </div>
  );
}

function roundRect(
  ctx: CanvasRenderingContext2D,
  x: number,
  y: number,
  w: number,
  h: number,
  r: number,
) {
  ctx.beginPath();
  ctx.moveTo(x + r, y);
  ctx.lineTo(x + w - r, y);
  ctx.quadraticCurveTo(x + w, y, x + w, y + r);
  ctx.lineTo(x + w, y + h - r);
  ctx.quadraticCurveTo(x + w, y + h, x + w - r, y + h);
  ctx.lineTo(x + r, y + h);
  ctx.quadraticCurveTo(x, y + h, x, y + h - r);
  ctx.lineTo(x, y + r);
  ctx.quadraticCurveTo(x, y, x + r, y);
  ctx.closePath();
}

export default Wrapped2026Modal;
