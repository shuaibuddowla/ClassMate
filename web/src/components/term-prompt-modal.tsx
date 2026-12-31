"use client";

import { useState } from "react";
import { GraduationCap, Check } from "lucide-react";
import { rpc, type Row } from "@/lib/api";
import {
  formatYearSemester,
  ordinal,
  toSemesterNumber,
  toYearSemester,
} from "@/lib/academic-term";

/**
 * One-time Year & Semester confirmation dialog for CR, interim CR, and Admin.
 * - For existing batches (already has an active semester): shows "Update".
 * - For new/unconfigured batches: shows "Save".
 * Once confirmed by one manager of the batch, `term_confirmed_at` is set on the
 * server so no other CR/Admin of that batch is prompted again.
 */
export function TermPromptModal({
  batchInfo,
  batchLabel,
  onDone,
}: {
  batchInfo: Row;
  batchLabel: string;
  onDone: () => Promise<void>;
}) {
  const existingSem = Number(batchInfo?.active_semester_number) || 0;
  const initial = toYearSemester(existingSem || 1);
  const [year, setYear] = useState<number>(initial.year);
  const [semester, setSemester] = useState<1 | 2>(initial.semester);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const isExistingBatch = existingSem > 0;
  const targetSemesterNumber = toSemesterNumber(year, semester);

  const submit = async () => {
    setBusy(true);
    setError(null);
    try {
      await rpc("confirm_batch_year_semester", {
        target_batch: batchInfo.id,
        target_year: year,
        target_semester: semester,
      });
      await onDone();
    } catch (err) {
      setError(
        err instanceof Error
          ? err.message
          : "Could not save year and semester.",
      );
    } finally {
      setBusy(false);
    }
  };

  return (
    <div
      className="cm-spotlight-backdrop"
      role="dialog"
      aria-modal="true"
      aria-label="Confirm current year and semester"
    >
      <div className="cm-spotlight-card" style={{ maxWidth: "460px" }}>
        <div className="cm-spotlight-hero">
          <div className="cm-spotlight-icon-ring">
            <div className="cm-spotlight-icon-box">
              <GraduationCap size={26} />
            </div>
          </div>
          <span className="cm-spotlight-badge">YEAR &amp; SEMESTER</span>
          <h2>
            {isExistingBatch
              ? `Confirm ${batchLabel}'s current term`
              : `Set ${batchLabel}'s running term`}
          </h2>
          <p>
            Select the current Academic Year and Semester so ClassMate and the
            Archive organize courses, routines, and Question Banks properly.
          </p>
        </div>

        {error && (
          <div
            style={{
              marginTop: "14px",
              padding: "10px 12px",
              borderRadius: "10px",
              background: "rgba(239, 68, 68, 0.1)",
              color: "#dc2626",
              fontSize: "0.84rem",
            }}
          >
            {error}
          </div>
        )}

        <div style={{ display: "flex", flexDirection: "column", gap: "10px", margin: "20px 0 18px" }}>
          {[1, 2, 3, 4].map((y) => {
            const isSelectedYear = year === y;
            return (
              <div
                key={y}
                onClick={() => setYear(y)}
                role="button"
                tabIndex={0}
                onKeyDown={(e) => {
                  if (e.key === "Enter" || e.key === " ") setYear(y);
                }}
                style={{
                  display: "flex",
                  alignItems: "center",
                  justifyContent: "space-between",
                  gap: "10px",
                  flexWrap: "wrap",
                  padding: "11px 14px",
                  borderRadius: "14px",
                  cursor: "pointer",
                  border: isSelectedYear
                    ? "1.5px solid #4f46e5"
                    : "1px solid var(--border, rgba(15, 23, 42, 0.1))",
                  background: isSelectedYear
                    ? "rgba(79, 70, 229, 0.06)"
                    : "transparent",
                }}
              >
                <div style={{ display: "flex", alignItems: "center", gap: "10px" }}>
                  <span
                    style={{
                      width: "20px",
                      height: "20px",
                      borderRadius: "6px",
                      display: "inline-flex",
                      alignItems: "center",
                      justifyContent: "center",
                      border: isSelectedYear
                        ? "none"
                        : "1.5px solid var(--muted, #94a3b8)",
                      background: isSelectedYear ? "#4f46e5" : "transparent",
                      color: "#fff",
                      flexShrink: 0,
                    }}
                  >
                    {isSelectedYear && <Check size={13} strokeWidth={3} />}
                  </span>
                  <strong style={{ fontSize: "0.9rem", color: "var(--ink)" }}>
                    {ordinal(y)} Year
                  </strong>
                </div>

                <div
                  style={{ display: "flex", alignItems: "center", gap: "12px" }}
                  onClick={(e) => e.stopPropagation()}
                >
                  {([1, 2] as const).map((s) => {
                    const checked = isSelectedYear && semester === s;
                    return (
                      <label
                        key={s}
                        style={{
                          display: "inline-flex",
                          alignItems: "center",
                          gap: "5px",
                          fontSize: "0.82rem",
                          fontWeight: checked ? 700 : 500,
                          color: checked ? "#4f46e5" : "var(--muted)",
                          cursor: "pointer",
                          userSelect: "none",
                        }}
                      >
                        <input
                          type="radio"
                          name="cm-term-semester"
                          checked={checked}
                          onChange={() => {
                            setYear(y);
                            setSemester(s);
                          }}
                          style={{ accentColor: "#4f46e5", cursor: "pointer" }}
                        />
                        <span>{s === 1 ? "1st Sem" : "2nd Sem"}</span>
                      </label>
                    );
                  })}
                </div>
              </div>
            );
          })}
        </div>

        <div
          style={{
            textAlign: "center",
            fontSize: "0.8rem",
            color: "var(--muted)",
            marginBottom: "14px",
          }}
        >
          Selected:{" "}
          <strong style={{ color: "var(--ink)" }}>
            {formatYearSemester(targetSemesterNumber)}
          </strong>
        </div>

        <button
          type="button"
          className="cm-spotlight-primary-btn"
          disabled={busy}
          onClick={submit}
        >
          {busy ? "Saving…" : isExistingBatch ? "Update" : "Save"}
        </button>
      </div>
    </div>
  );
}
