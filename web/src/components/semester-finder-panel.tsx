"use client";

import { useEffect, useState } from "react";
import { formatYearSemester } from "@/lib/academic-term";

export type SemesterOption = {
  semesterNumber: number;
  coursesCount: number;
  filesCount: number;
  years?: string[];
};

export function SemesterFinderPanel({
  title = "Select Semester",
  subtitle,
  options,
  buttonLabel,
  accentColor = "var(--primary)",
  onFind,
}: {
  title?: string;
  subtitle: string;
  options: SemesterOption[];
  buttonLabel: string;
  accentColor?: string;
  onFind: (semesterNumber: number) => void;
}) {
  const [picked, setPicked] = useState<number | null>(
    options.length > 0 ? options[0].semesterNumber : null,
  );

  useEffect(() => {
    if (options.length === 0) {
      setPicked(null);
      return;
    }
    if (picked === null || !options.some((o) => o.semesterNumber === picked)) {
      setPicked(options[0].semesterNumber);
    }
  }, [options, picked]);

  const active = options.find((o) => o.semesterNumber === picked);

  return (
    <div
      style={{
        background: "var(--surface)",
        border: "1px solid var(--border)",
        borderRadius: 20,
        padding: 20,
        display: "flex",
        flexDirection: "column",
        gap: 16,
      }}
    >
      <div style={{ display: "flex", flexDirection: "column", gap: 4 }}>
        <h2 style={{ margin: 0, fontSize: "1.08rem", fontWeight: 700, color: "var(--text)" }}>
          {title}
        </h2>
        <p style={{ margin: 0, fontSize: "0.85rem", color: "var(--muted)" }}>{subtitle}</p>
      </div>

      {/* 2-column clean pill selector — no table lines or dividers */}
      <div
        style={{
          display: "grid",
          gridTemplateColumns: "repeat(2, minmax(0, 1fr))",
          gap: 10,
        }}
      >
        {options.map((opt) => {
          const isSelected = picked === opt.semesterNumber;
          return (
            <button
              key={opt.semesterNumber}
              type="button"
              onClick={() => setPicked(opt.semesterNumber)}
              style={{
                display: "flex",
                flexDirection: "column",
                alignItems: "center",
                justifyContent: "center",
                textAlign: "center",
                gap: 4,
                padding: "12px 10px",
                borderRadius: 14,
                cursor: "pointer",
                border: isSelected
                  ? `1.5px solid ${accentColor}`
                  : "1px solid var(--border)",
                background: isSelected
                  ? `color-mix(in srgb, ${accentColor} 12%, var(--surface))`
                  : "var(--soft)",
                transition: "background 140ms ease, border-color 140ms ease, transform 120ms ease",
              }}
            >
              <strong
                style={{
                  fontSize: "0.86rem",
                  lineHeight: 1.3,
                  color: isSelected ? accentColor : "var(--text)",
                }}
              >
                {formatYearSemester(opt.semesterNumber)}
              </strong>
              <span
                style={{
                  fontSize: "0.73rem",
                  color: isSelected ? accentColor : "var(--muted)",
                  opacity: isSelected ? 0.92 : 1,
                }}
              >
                {opt.coursesCount} {opt.coursesCount === 1 ? "course" : "courses"} ·{" "}
                {opt.filesCount} {opt.filesCount === 1 ? "file" : "files"}
              </span>
            </button>
          );
        })}
      </div>

      {active?.years && active.years.length > 0 && (
        <div style={{ fontSize: "0.78rem", color: "var(--muted)" }}>
          Available years: {active.years.join(", ")}
        </div>
      )}

      <button
        type="button"
        disabled={picked === null}
        onClick={() => picked !== null && onFind(picked)}
        style={{
          width: "100%",
          height: 46,
          borderRadius: 14,
          border: "none",
          cursor: picked === null ? "not-allowed" : "pointer",
          background: accentColor,
          color: "#ffffff",
          fontWeight: 600,
          fontSize: "0.94rem",
          opacity: picked === null ? 0.5 : 1,
        }}
      >
        {buttonLabel}
      </button>
    </div>
  );
}
