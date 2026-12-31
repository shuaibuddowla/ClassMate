"use client";

import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { ChevronRight, Menu, RefreshCw } from "lucide-react";
import { rpc } from "@/lib/api";
import { type Context } from "./app";
import { ErrorBox, Skeleton } from "./ui";

interface SessionHistoryItem {
  session_id: string;
  date: string;
  time?: string;
  room?: string;
  status: "present" | "absent" | "late";
  marked_at?: string;
}

interface StudentCourseAttendance {
  semester_course_id: string;
  course_code: string;
  course_title: string;
  course_type: string;
  teacher_name?: string;
  classes_held: number;
  classes_attended: number;
  percentage: number;
  history?: SessionHistoryItem[];
}

interface StudentAttendanceResponse {
  overall_percentage: number;
  total_classes_held: number;
  total_classes_attended: number;
  courses: StudentCourseAttendance[];
}

function statusMeta(pct: number) {
  if (pct >= 75) {
    return {
      color: "#059669",
      bg: "rgba(16, 185, 129, 0.1)",
      bar: "#10b981",
      label: "Eligible",
    };
  }
  if (pct >= 60) {
    return {
      color: "#b45309",
      bg: "rgba(245, 158, 11, 0.12)",
      bar: "#f59e0b",
      label: "Warning",
    };
  }
  return {
    color: "#dc2626",
    bg: "rgba(239, 68, 68, 0.1)",
    bar: "#ef4444",
    label: "At Risk",
  };
}

export default function StudentAttendanceDashboard({ ctx }: { ctx: Context }) {
  const [openCourseId, setOpenCourseId] = useState<string | null>(null);
  const [showAllHistory, setShowAllHistory] = useState<Record<string, boolean>>({});

  const query = useQuery({
    queryKey: [ctx.user, ctx.batch, "student-my-attendance"],
    queryFn: () =>
      rpc<StudentAttendanceResponse>("student_my_attendance", {
        target_batch: ctx.batch,
      }),
  });

  if (query.isError) {
    return <ErrorBox error={query.error} retry={() => query.refetch()} />;
  }

  if (query.isLoading) {
    return (
      <div className="attendance-loading">
        <Skeleton />
      </div>
    );
  }

  const data = query.data;
  const courses = data?.courses || [];
  const overallPct = data?.overall_percentage ?? 0;
  const totalHeld = data?.total_classes_held ?? 0;
  const totalAttended = data?.total_classes_attended ?? 0;
  const overall = statusMeta(overallPct);

  return (
    <div className="att-page">
      <header className="att-header">
        <div className="page-heading-left">
          {ctx.openDrawer && (
            <button
              type="button"
              className="icon hamburger-btn"
              aria-label="Open navigation menu"
              onClick={ctx.openDrawer}
            >
              <Menu size={22} strokeWidth={2.2} />
            </button>
          )}
          <h1>Attendance</h1>
        </div>
        <button
          type="button"
          className="att-refresh-btn"
          onClick={() => query.refetch()}
          disabled={query.isFetching}
          aria-label="Refresh attendance"
        >
          <RefreshCw size={14} className={query.isFetching ? "spin" : undefined} />
          <span>Refresh</span>
        </button>
      </header>

      {/* Minimal Hero Badge */}
      <section className="att-hero-badge">
        <div className="att-hero-left">
          <strong className="att-hero-pct" style={{ color: overall.color }}>
            {overallPct}%
          </strong>
          <span
            className="att-status-chip"
            style={{ color: overall.color, background: overall.bg }}
          >
            {overall.label}
          </span>
        </div>
        <span className="att-hero-sub">
          {totalAttended} / {totalHeld} classes · {courses.length}{" "}
          {courses.length === 1 ? "course" : "courses"}
        </span>
      </section>

      {/* Coursewise Collapsible List */}
      {courses.length === 0 ? (
        <div className="att-empty-card">
          <p>No attendance records yet.</p>
        </div>
      ) : (
        <div className="att-course-list">
          {courses.map((c) => {
            const isOpen = openCourseId === c.semester_course_id;
            const pct = c.percentage ?? 0;
            const meta = statusMeta(pct);
            const history = c.history || [];

            return (
              <article
                key={c.semester_course_id}
                className={`att-course-card ${isOpen ? "open" : ""}`}
              >
                <button
                  type="button"
                  className="att-course-btn"
                  onClick={() =>
                    setOpenCourseId(isOpen ? null : c.semester_course_id)
                  }
                  aria-expanded={isOpen}
                >
                  <div className="att-course-row">
                    <div className="att-course-titles">
                      <h3>{c.course_title}</h3>
                      <span className="att-course-meta">
                        {c.course_code}
                        {c.teacher_name && c.teacher_name !== "null"
                          ? ` · ${c.teacher_name}`
                          : ""}
                      </span>
                    </div>
                    <div className="att-course-right">
                      <span
                        className="att-pct-badge"
                        style={{ color: meta.color, background: meta.bg }}
                      >
                        {pct}%
                      </span>
                      <ChevronRight
                        size={16}
                        className={`att-chevron ${isOpen ? "rotated" : ""}`}
                      />
                    </div>
                  </div>

                  <div className="att-progress-row">
                    <div className="att-bar-track">
                      <div
                        className="att-bar-fill"
                        style={{
                          width: `${Math.min(100, Math.max(0, pct))}%`,
                          background: meta.bar,
                        }}
                      />
                    </div>
                    <span className="att-count">
                      {c.classes_attended} / {c.classes_held}
                    </span>
                  </div>
                </button>

                {isOpen && (
                  <div className="att-history">
                    {history.length === 0 ? (
                      <p className="att-history-empty">No sessions recorded yet.</p>
                    ) : (
                      <>
                        {(showAllHistory[c.semester_course_id]
                          ? history
                          : history.slice(0, 6)
                        ).map((h, idx) => {
                          const dObj = new Date(h.date);
                          const dateStr = !isNaN(dObj.getTime())
                            ? dObj.toLocaleDateString("en-US", {
                                weekday: "short",
                                month: "short",
                                day: "numeric",
                              })
                            : h.date;
                          const label =
                            h.status === "present"
                              ? "Present"
                              : h.status === "late"
                              ? "Late"
                              : "Absent";
                          return (
                            <div
                              key={h.session_id || idx}
                              className="att-history-row"
                            >
                              <div className="att-history-meta">
                                <span>{dateStr}</span>
                                {(h.time || h.room) && (
                                  <small>
                                    {[h.time, h.room].filter(Boolean).join(" · ")}
                                  </small>
                                )}
                              </div>
                              <span className={`att-history-pill ${h.status}`}>
                                {label}
                              </span>
                            </div>
                          );
                        })}
                        {history.length > 6 && (
                          <button
                            type="button"
                            className="att-view-all"
                            onClick={() =>
                              setShowAllHistory((prev) => ({
                                ...prev,
                                [c.semester_course_id]: !prev[c.semester_course_id],
                              }))
                            }
                          >
                            {showAllHistory[c.semester_course_id]
                              ? "Show less"
                              : `Show all ${history.length} sessions`}
                          </button>
                        )}
                      </>
                    )}
                  </div>
                )}
              </article>
            );
          })}
        </div>
      )}
    </div>
  );
}
