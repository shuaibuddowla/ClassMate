"use client";

import { useState } from "react";
import {
  ArrowLeft,
  BookOpen,
  ClipboardList,
  Lock,
  Radio,
  GraduationCap,
  ChevronRight,
  RefreshCw,
} from "lucide-react";
import { rpc } from "@/lib/api";
import type { Context, TeacherCourse } from "./app";
import { Empty, ErrorBox, Modal, Skeleton } from "./ui";

const CARD_THEMES = [
  {
    bg: "linear-gradient(135deg, #4f46e5 0%, #6366f1 100%)",
    tint: "rgba(79, 70, 229, 0.14)",
    accent: "#4f46e5",
  },
  {
    bg: "linear-gradient(135deg, #0d9488 0%, #14b8a6 100%)",
    tint: "rgba(13, 148, 136, 0.14)",
    accent: "#0d9488",
  },
  {
    bg: "linear-gradient(135deg, #7c3aed 0%, #8b5cf6 100%)",
    tint: "rgba(124, 58, 237, 0.14)",
    accent: "#7c3aed",
  },
  {
    bg: "linear-gradient(135deg, #d97706 0%, #f59e0b 100%)",
    tint: "rgba(217, 119, 6, 0.14)",
    accent: "#d97706",
  },
  {
    bg: "linear-gradient(135deg, #2563eb 0%, #3b82f6 100%)",
    tint: "rgba(37, 99, 235, 0.14)",
    accent: "#2563eb",
  },
  {
    bg: "linear-gradient(135deg, #db2777 0%, #ec4899 100%)",
    tint: "rgba(219, 39, 119, 0.14)",
    accent: "#db2777",
  },
];

export function TeacherHome({
  ctx,
  loading,
  error,
  onRetry,
  onSelectCourse,
  onClearCourse,
  onNavigateTab,
}: {
  ctx: Context;
  loading: boolean;
  error: unknown;
  onRetry: () => void;
  onSelectCourse: (course: TeacherCourse) => void;
  onClearCourse: () => void;
  onNavigateTab: (tab: string) => void;
}) {
  const courses = ctx.allTeacherCourses || [];
  const selected = ctx.selectedCourse || null;
  const batchCount = new Set(courses.map((c) => c.batch_id)).size;

  const [confirmAttendanceOpen, setConfirmAttendanceOpen] = useState(false);
  const [startingAttendance, setStartingAttendance] = useState(false);
  const [attendanceError, setAttendanceError] = useState<string | null>(null);

  const handleStartAttendance = async () => {
    if (!selected) return;
    setStartingAttendance(true);
    setAttendanceError(null);
    try {
      await rpc("start_adhoc_attendance_session", {
        target_semester_course: selected.offering_id,
      });
      setConfirmAttendanceOpen(false);
      onNavigateTab("attendance");
    } catch (err: unknown) {
      setConfirmAttendanceOpen(false);
      setAttendanceError(
        err instanceof Error ? err.message : "Failed to start attendance session.",
      );
    } finally {
      setStartingAttendance(false);
    }
  };

  if (selected) {
    const idx = Math.max(
      0,
      courses.findIndex((c) => c.offering_id === selected.offering_id),
    );
    const theme = CARD_THEMES[idx % CARD_THEMES.length];

    return (
      <div style={{ display: "flex", flexDirection: "column", gap: "18px", paddingBottom: "24px" }}>
        <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", gap: "12px" }}>
          <button
            type="button"
            className="secondary"
            onClick={onClearCourse}
            style={{
              display: "inline-flex",
              alignItems: "center",
              gap: "6px",
              padding: "7px 12px",
              fontSize: "13px",
              borderRadius: "10px",
            }}
          >
            <ArrowLeft size={15} /> All classes
          </button>
        </div>

        {/* Selected Course Hero Card */}
        <div
          style={{
            borderRadius: "20px",
            overflow: "hidden",
            border: "1px solid var(--border)",
            background: "var(--card)",
            boxShadow: "0 10px 28px -12px rgba(15, 23, 42, 0.14)",
          }}
        >
          <div
            style={{
              background: theme.bg,
              color: "#ffffff",
              padding: "22px 22px 20px",
              display: "flex",
              flexDirection: "column",
              gap: "10px",
            }}
          >
            <div style={{ display: "flex", flexWrap: "wrap", alignItems: "center", gap: "8px" }}>
              <span
                style={{
                  fontSize: "12px",
                  fontWeight: 700,
                  background: "rgba(255,255,255,0.22)",
                  padding: "4px 10px",
                  borderRadius: "999px",
                }}
              >
                {selected.batch_label}
                {selected.semester_label ? ` · ${selected.semester_label}` : ""}
              </span>
              {selected.course_type && (
                <span
                  style={{
                    fontSize: "11.5px",
                    fontWeight: 600,
                    background: "rgba(255,255,255,0.16)",
                    padding: "4px 10px",
                    borderRadius: "999px",
                    textTransform: "uppercase",
                  }}
                >
                  {selected.course_type}
                  {selected.credit ? ` · ${selected.credit} cr` : ""}
                </span>
              )}
            </div>
            <div style={{ fontSize: "1.5rem", fontWeight: 800, letterSpacing: "-0.02em" }}>
              {selected.course_code}
            </div>
            <div style={{ fontSize: "1rem", fontWeight: 600, opacity: 0.96, lineHeight: 1.35 }}>
              {selected.course_title}
            </div>
          </div>

          <div
            style={{
              padding: "14px 22px",
              fontSize: "12.5px",
              color: "var(--muted)",
              display: "flex",
              alignItems: "center",
              justifyContent: "space-between",
              gap: "8px",
            }}
          >
            <span>All workspace tabs & the notice feed are synced to this course.</span>
          </div>
        </div>

        {attendanceError && (
          <div
            style={{
              padding: "11px 14px",
              borderRadius: "12px",
              background: "rgba(239, 68, 68, 0.1)",
              border: "1px solid rgba(239, 68, 68, 0.3)",
              color: "var(--danger, #ef4444)",
              fontSize: "13px",
            }}
          >
            {attendanceError}
          </div>
        )}

        {/* Course Quick Actions */}
        <div
          style={{
            display: "grid",
            gridTemplateColumns: "repeat(auto-fit, minmax(210px, 1fr))",
            gap: "12px",
          }}
        >
          <button
            type="button"
            onClick={() => onNavigateTab("upcoming")}
            style={{
              textAlign: "left",
              padding: "16px",
              borderRadius: "16px",
              border: "1px solid var(--border)",
              background: "var(--card)",
              cursor: "pointer",
              display: "flex",
              alignItems: "center",
              gap: "14px",
              width: "100%",
            }}
          >
            <span
              style={{
                width: "42px",
                height: "42px",
                borderRadius: "12px",
                background: "rgba(79, 70, 229, 0.12)",
                color: "#4f46e5",
                display: "inline-flex",
                alignItems: "center",
                justifyContent: "center",
                flexShrink: 0,
              }}
            >
              <ClipboardList size={20} />
            </span>
            <div style={{ flex: 1, minWidth: 0 }}>
              <div style={{ fontSize: "14.5px", fontWeight: 700, color: "var(--ink)" }}>
                Classwork
              </div>
              <div style={{ fontSize: "12px", color: "var(--muted)", marginTop: "2px" }}>
                Assignments, CTs & deadlines
              </div>
            </div>
            <ChevronRight size={16} style={{ color: "var(--muted)" }} />
          </button>

          <button
            type="button"
            onClick={() => onNavigateTab("library")}
            style={{
              textAlign: "left",
              padding: "16px",
              borderRadius: "16px",
              border: "1px solid var(--border)",
              background: "var(--card)",
              cursor: "pointer",
              display: "flex",
              alignItems: "center",
              gap: "14px",
              width: "100%",
            }}
          >
            <span
              style={{
                width: "42px",
                height: "42px",
                borderRadius: "12px",
                background: "rgba(13, 148, 136, 0.12)",
                color: "#0d9488",
                display: "inline-flex",
                alignItems: "center",
                justifyContent: "center",
                flexShrink: 0,
              }}
            >
              <BookOpen size={20} />
            </span>
            <div style={{ flex: 1, minWidth: 0 }}>
              <div style={{ fontSize: "14.5px", fontWeight: 700, color: "var(--ink)" }}>
                Materials
              </div>
              <div style={{ fontSize: "12px", color: "var(--muted)", marginTop: "2px" }}>
                Lecture notes, slides & links
              </div>
            </div>
            <ChevronRight size={16} style={{ color: "var(--muted)" }} />
          </button>

          <button
            type="button"
            onClick={() => setConfirmAttendanceOpen(true)}
            disabled={startingAttendance}
            style={{
              textAlign: "left",
              padding: "16px",
              borderRadius: "16px",
              border: "1px solid rgba(16, 185, 129, 0.35)",
              background: "rgba(16, 185, 129, 0.08)",
              cursor: "pointer",
              display: "flex",
              alignItems: "center",
              gap: "14px",
              width: "100%",
            }}
          >
            <span
              style={{
                width: "42px",
                height: "42px",
                borderRadius: "12px",
                background: "rgba(16, 185, 129, 0.18)",
                color: "#10b981",
                display: "inline-flex",
                alignItems: "center",
                justifyContent: "center",
                flexShrink: 0,
              }}
            >
              <Radio size={20} />
            </span>
            <div style={{ flex: 1, minWidth: 0 }}>
              <div style={{ fontSize: "14.5px", fontWeight: 700, color: "var(--ink)" }}>
                Take Attendance
              </div>
              <div style={{ fontSize: "12px", color: "var(--muted)", marginTop: "2px" }}>
                Start live session now
              </div>
            </div>
            <ChevronRight size={16} style={{ color: "#10b981" }} />
          </button>
        </div>

        {confirmAttendanceOpen && (
          <Modal
            title="Start attendance session?"
            close={() => {
              if (!startingAttendance) setConfirmAttendanceOpen(false);
            }}
          >
            <div style={{ display: "flex", flexDirection: "column", gap: "16px" }}>
              <p style={{ margin: 0, fontSize: "14px", color: "var(--muted)", lineHeight: 1.5 }}>
                Launch a live attendance session for{" "}
                <strong style={{ color: "var(--ink)" }}>
                  {selected.course_code} · {selected.course_title}
                </strong>{" "}
                ({selected.batch_label})? Students in this batch will be able to mark their attendance right away.
              </p>
              <div style={{ display: "flex", gap: "10px", justifyContent: "flex-end" }}>
                <button
                  type="button"
                  className="secondary"
                  disabled={startingAttendance}
                  onClick={() => setConfirmAttendanceOpen(false)}
                >
                  Cancel
                </button>
                <button
                  type="button"
                  disabled={startingAttendance}
                  onClick={handleStartAttendance}
                >
                  {startingAttendance ? "Starting…" : "Yes, Start Session"}
                </button>
              </div>
            </div>
          </Modal>
        )}
      </div>
    );
  }

  if (!loading && !error && courses.length === 0) {
    return (
      <div
        style={{
          minHeight: "62vh",
          display: "flex",
          alignItems: "center",
          justifyContent: "center",
          padding: "24px 16px",
        }}
      >
        <div
          style={{
            maxWidth: "520px",
            width: "100%",
            textAlign: "center",
            padding: "36px 28px",
            borderRadius: "20px",
            border: "1px solid var(--border)",
            background: "var(--card)",
            boxShadow: "0 10px 30px -18px rgba(15, 23, 42, 0.16)",
            display: "flex",
            flexDirection: "column",
            alignItems: "center",
            gap: "14px",
          }}
        >
          <span
            style={{
              width: "56px",
              height: "56px",
              borderRadius: "16px",
              display: "inline-flex",
              alignItems: "center",
              justifyContent: "center",
              background: "rgba(100, 116, 139, 0.12)",
              color: "var(--muted)",
            }}
          >
            <GraduationCap size={28} />
          </span>
          <h1
            style={{
              margin: 0,
              fontSize: "1.35rem",
              fontWeight: 800,
              letterSpacing: "-0.02em",
              color: "var(--ink)",
            }}
          >
            No assigned courses right now
          </h1>
          <p
            style={{
              margin: 0,
              fontSize: "14px",
              lineHeight: 1.65,
              color: "var(--muted)",
            }}
          >
            You are not currently assigned to any courses in the active semester
            of any existing batch in ClassMate. If a batch you previously taught
            switched to a new semester and you have no course assigned there,
            previous and other semesters are hidden and unavailable.
          </p>
          <p
            style={{
              margin: 0,
              fontSize: "13px",
              lineHeight: 1.55,
              color: "var(--muted)",
            }}
          >
            Once a batch CR or administrator assigns you to a course in an active
            semester, your classes, timetable, and workspace tabs will appear
            here automatically.
          </p>
          <button
            type="button"
            className="secondary"
            onClick={onRetry}
            style={{
              marginTop: "6px",
              display: "inline-flex",
              alignItems: "center",
              gap: "8px",
              padding: "9px 18px",
              borderRadius: "12px",
              fontSize: "13.5px",
              fontWeight: 600,
            }}
          >
            <RefreshCw size={15} /> Refresh
          </button>
        </div>
      </div>
    );
  }

  return (
    <div style={{ display: "flex", flexDirection: "column", gap: "18px", paddingBottom: "24px" }}>
      <div>
        <div
          style={{
            fontSize: "11px",
            fontWeight: 700,
            letterSpacing: "0.08em",
            textTransform: "uppercase",
            color: "var(--primary)",
            marginBottom: "4px",
          }}
        >
          Teacher Workspace
        </div>
        <h1 style={{ margin: 0, fontSize: "1.6rem", fontWeight: 800, letterSpacing: "-0.02em" }}>
          Your Classes
        </h1>
        <p style={{ margin: "4px 0 0", fontSize: "13.5px", color: "var(--muted)" }}>
          {courses.length > 0
            ? `${courses.length} assigned ${courses.length === 1 ? "course" : "courses"} across ${batchCount} ${batchCount === 1 ? "batch" : "batches"}`
            : "Assigned courses from your batches will appear here"}
        </p>
      </div>

      <div
        style={{
          display: "flex",
          alignItems: "center",
          gap: "12px",
          padding: "12px 16px",
          borderRadius: "14px",
          border: "1px dashed var(--border)",
          background: "var(--card)",
        }}
      >
        <span
          style={{
            width: "36px",
            height: "36px",
            borderRadius: "10px",
            display: "inline-flex",
            alignItems: "center",
            justifyContent: "center",
            background: "rgba(245, 158, 11, 0.14)",
            color: "#d97706",
            flexShrink: 0,
          }}
        >
          <Lock size={18} />
        </span>
        <div style={{ flex: 1, minWidth: 0 }}>
          <div style={{ fontSize: "13.5px", fontWeight: 700 }}>
            Select a course to unlock Classwork, Attendance, Materials & Notices
          </div>
          <div style={{ fontSize: "12.5px", color: "var(--muted)", marginTop: "2px" }}>
            Timetable and Profile are always available.
          </div>
        </div>
      </div>

      <ErrorBox error={error} retry={onRetry} />

      {loading && courses.length === 0 ? (
        <Skeleton />
      ) : courses.length === 0 ? (
        <Empty
          illustration={<GraduationCap size={40} />}
          title="No assigned courses yet"
          body="Ask your administrator to assign your courses, then refresh."
        />
      ) : (
        <div
          style={{
            display: "grid",
            gridTemplateColumns: "repeat(auto-fill, minmax(280px, 1fr))",
            gap: "16px",
          }}
        >
          {courses.map((course, idx) => {
            const theme = CARD_THEMES[idx % CARD_THEMES.length];
            return (
              <button
                key={course.offering_id}
                type="button"
                onClick={() => onSelectCourse(course)}
                style={{
                  width: "100%",
                  textAlign: "left",
                  padding: 0,
                  borderRadius: "18px",
                  overflow: "hidden",
                  background: "var(--card)",
                  border: "1px solid var(--border)",
                  boxShadow: "0 4px 14px rgba(15, 23, 42, 0.05)",
                  cursor: "pointer",
                  display: "flex",
                  flexDirection: "column",
                  alignItems: "stretch",
                  transition: "transform 140ms ease, box-shadow 140ms ease",
                }}
              >
                <div
                  style={{
                    width: "100%",
                    boxSizing: "border-box",
                    background: theme.bg,
                    color: "#ffffff",
                    padding: "16px 18px 15px",
                    display: "flex",
                    flexDirection: "column",
                    gap: "8px",
                  }}
                >
                  <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", gap: "8px" }}>
                    <span
                      style={{
                        fontSize: "11.5px",
                        fontWeight: 700,
                        letterSpacing: "0.03em",
                        background: "rgba(255,255,255,0.22)",
                        padding: "3px 9px",
                        borderRadius: "999px",
                      }}
                    >
                      {course.batch_label}
                      {course.semester_label ? ` · ${course.semester_label}` : ""}
                    </span>
                  </div>
                  <div style={{ fontSize: "1.25rem", fontWeight: 800, letterSpacing: "-0.01em" }}>
                    {course.course_code || "COURSE"}
                  </div>
                </div>

                <div
                  style={{
                    width: "100%",
                    boxSizing: "border-box",
                    padding: "14px 18px 16px",
                    display: "flex",
                    flexDirection: "column",
                    gap: "12px",
                    flex: 1,
                  }}
                >
                  <div
                    style={{
                      fontSize: "15px",
                      fontWeight: 700,
                      color: "var(--ink)",
                      lineHeight: 1.35,
                    }}
                  >
                    {course.course_title}
                  </div>
                  <div
                    style={{
                      marginTop: "auto",
                      paddingTop: "10px",
                      borderTop: "1px solid var(--border)",
                      display: "flex",
                      alignItems: "center",
                      justifyContent: "space-between",
                      fontSize: "12px",
                      color: "var(--muted)",
                      fontWeight: 600,
                    }}
                  >
                    <span>
                      {course.course_type ? String(course.course_type).toUpperCase() : "COURSE"}
                      {course.credit ? ` · ${course.credit} cr` : ""}
                    </span>
                    <span style={{ color: theme.accent }}>Open course →</span>
                  </div>
                </div>
              </button>
            );
          })}
        </div>
      )}
    </div>
  );
}
