"use client";

import { useEffect, useMemo, useState } from "react";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import {
  ArrowLeft,
  BookOpen,
  Check,
  ChevronRight,
  Download,
  ExternalLink,
  HelpCircle,
  Link2,
  LoaderCircle,
  Menu,
  MoreVertical,
  Plus,
  RotateCcw,
  Search,
  Share2,
  Trash2,
  Upload,
} from "lucide-react";
import { shareProtectedFile, shareProtectedFolder } from "@/lib/share-link";
import {
  downloadFile,
  edge,
  isGoogleDriveFolderUrl,
  openFile,
  rpc,
  supabase,
  type Row,
} from "@/lib/api";
import { trackEvent } from "@/lib/analytics";
import {
  formatYearSemester,
  formatYearSemesterShort,
  formatYearSemesterTag,
  toSemesterNumber,
  toYearSemester,
} from "@/lib/academic-term";
import type { Context } from "./app";
import { Confirm, Empty, ErrorBox, Modal, Skeleton } from "./ui";
import { SemesterFinderPanel } from "./semester-finder-panel";

type QbView = "courses" | "latest";
type QbType = "all" | "final" | "ct";

function normCode(code?: string | null): string {
  return String(code || "GENERAL")
    .toUpperCase()
    .replace(/[^A-Z0-9]/g, "") || "GENERAL";
}

function isLabLike(code?: string | null, title?: string | null): boolean {
  const t = String(title || "").toLowerCase();
  if (/\b(lab|laboratory|sessional|practical)\b/.test(t)) return true;
  const digits = normCode(code).match(/\d+$/);
  if (digits && digits[0].length >= 3) {
    const n = Number(digits[0]);
    if (Number.isFinite(n) && n % 2 === 0) return true;
  }
  return false;
}

function normTitle(title?: string | null): string {
  return String(title || "")
    .toLowerCase()
    .replace(/&/g, " and ")
    .replace(/[^a-z0-9\s]/g, " ")
    .replace(/\s+/g, " ")
    .trim();
}

function sameCourseSmart(
  aCode?: string | null,
  aTitle?: string | null,
  bCode?: string | null,
  bTitle?: string | null,
): boolean {
  const ca = normCode(aCode);
  const cb = normCode(bCode);
  const ta = normTitle(aTitle);
  const tb = normTitle(bTitle);
  if (ca !== "GENERAL" && cb !== "GENERAL" && ca === cb) {
    // Keep genuinely different optional subjects (e.g. CSE2109 Sociology vs Bangladesh Studies) distinct
    if (ta && tb && ta !== tb) return false;
    return true;
  }
  // Never merge theory and lab courses by title
  if (isLabLike(aCode, aTitle) !== isLabLike(bCode, bTitle)) return false;
  if (ta && tb && ta === tb) return true;
  // Also handle minor typos/singular-plural differences (e.g. "Calculas" vs "Calculus", "Coordinate" vs "Coordinates")
  const stop = new Set(["and", "of", "the", "in", "for", "to", "with", "i", "ii", "iii", "iv"]);
  const wa = new Set(ta.split(" ").filter((w) => w && !stop.has(w)));
  const wb = new Set(tb.split(" ").filter((w) => w && !stop.has(w)));
  if (wa.size >= 2 && wb.size >= 2) {
    let shared = 0;
    for (const w of wa) {
      if (wb.has(w)) shared += 1;
    }
    const union = wa.size + wb.size - shared;
    if (shared >= 2 && union > 0 && shared / union >= 0.6) return true;
  }
  return false;
}

function toTitleCase(input: string): string {
  return input.replace(/\b([a-zA-Z])/g, (ch) => ch.toUpperCase());
}

function isDriveUrl(url?: string | null, provider?: string | null): boolean {
  return Boolean(
    (url && /drive\.google\.com|docs\.google\.com|google\.com\/drive/i.test(url)) ||
      provider === "drive",
  );
}

function expandYears(raw?: string | null): number[] {
  const s = String(raw || "").trim();
  if (!s) return [];
  const set = new Set<number>();
  const rangeRegex = /\b(19\d{2}|20\d{2})\s*(?:-|–|—|to)\s*(19\d{2}|20\d{2})\b/gi;
  let m: RegExpExecArray | null;
  while ((m = rangeRegex.exec(s)) !== null) {
    const a = Number(m[1]);
    const b = Number(m[2]);
    const start = Math.min(a, b);
    const end = Math.max(a, b);
    if (end - start <= 20) {
      for (let y = start; y <= end; y += 1) set.add(y);
    }
  }
  const singleRegex = /\b(19\d{2}|20\d{2})\b/g;
  while ((m = singleRegex.exec(s)) !== null) set.add(Number(m[1]));
  return Array.from(set).sort((a, b) => b - a);
}

function formatYearCoverage(years: number[]): string {
  if (years.length === 0) return "";
  const sorted = Array.from(new Set(years)).sort((a, b) => a - b);
  if (sorted.length === 1) return String(sorted[0]);
  return `${sorted[0]}–${sorted[sorted.length - 1]}`;
}

function latestYearScore(raw?: string | null): number {
  const ys = expandYears(raw);
  return ys.length > 0 ? Math.max(...ys) : 0;
}

function isMultiYear(f: Row): boolean {
  return expandYears(f.exam_year).length > 1 || Number(f.batch_number) === 0;
}

function examSort(a: Row, b: Row): number {
  // Prioritize combined/multi-year Semester Finals, then latest exam year, then newest upload
  const aMaster = a.question_type === "final" && isMultiYear(a) ? 1 : 0;
  const bMaster = b.question_type === "final" && isMultiYear(b) ? 1 : 0;
  if (aMaster !== bMaster) return bMaster - aMaster;
  const ya = latestYearScore(a.exam_year);
  const yb = latestYearScore(b.exam_year);
  if (ya !== yb) return yb - ya;
  return String(b.created_at || "").localeCompare(String(a.created_at || ""));
}

export default function QuestionBank({ ctx }: { ctx: Context }) {
  const qc = useQueryClient();
  const deptCode = String(ctx.batchInfo?.departments?.code || "CSE").toUpperCase();
  const canContribute = Boolean(
    ctx.owner ||
      ctx.profile.role === "admin" ||
      ctx.profile.role === "teacher" ||
      ctx.profile.is_cr,
  );

  const [view, setView] = useState<QbView>("courses");
  const [typeFilter, setTypeFilter] = useState<QbType>("all");
  const [termFilter, setTermFilter] = useState("");
  const [yearFilter, setYearFilter] = useState("");
  const [batchFilter, setBatchFilter] = useState("");
  const [search, setSearch] = useState("");
  const [selectedCourseCode, setSelectedCourseCode] = useState<string | null>(null);
  const [addOpen, setAddOpen] = useState(false);

  // Support deep-links from Course Materials and shared Question Bank links
  useEffect(() => {
    try {
      const targetCourse = sessionStorage.getItem("cm_qb_course");
      const targetTerm = sessionStorage.getItem("cm_qb_term");
      if (targetCourse || targetTerm) {
        if (targetCourse) sessionStorage.removeItem("cm_qb_course");
        if (targetTerm) sessionStorage.removeItem("cm_qb_term");
        if (targetCourse) setSelectedCourseCode(normCode(targetCourse));
        if (targetTerm) setTermFilter(targetTerm);
        setTypeFilter("all");
        setYearFilter("");
        setBatchFilter("");
        setSearch("");
      }
    } catch {
      // ignore storage errors
    }
  }, []);
  const [deleting, setDeleting] = useState<Row | null>(null);
  const [downloadingId, setDownloadingId] = useState<string | null>(null);
  const [sharedId, setSharedId] = useState<string | null>(null);
  const [folderCopied, setFolderCopied] = useState(false);
  const [actionError, setActionError] = useState<unknown>(null);

  const batchesQuery = useQuery({
    queryKey: [ctx.user, "archive-batches"],
    queryFn: () => rpc<Row[]>("department_archive_batches"),
  });

  const questionsQuery = useQuery({
    queryKey: [ctx.user, "question-bank-files"],
    queryFn: () =>
      rpc<Row[]>("department_archive_files", {
        target_batch: null,
        target_semester_number: null,
        target_course_code: null,
        target_section: "questions",
        target_question_type: null,
        target_exam_year: null,
        target_search: null,
        page_limit: 200,
      }),
  });

  const allQuestions = questionsQuery.data || [];
  const realBatches = batchesQuery.data || [];

  const courseGroups = useMemo(() => {
    const groups: {
      norm: string;
      code: string;
      codes: string[];
      title: string;
      semesterNumber: number | null;
      finals: number;
      cts: number;
      years: number[];
      batches: number[];
      hasCombined: boolean;
      total: number;
      items: Row[];
    }[] = [];
    for (const f of allQuestions) {
      const codeUpper = String(f.course_code || "GENERAL").toUpperCase().trim();
      const titleStr = String(f.course_title || codeUpper).trim();
      let g = groups.find((grp) =>
        sameCourseSmart(grp.code, grp.title, codeUpper, titleStr),
      );
      if (!g) {
        const key = `${normCode(codeUpper)}::${normTitle(titleStr) || "general"}`;
        g = {
          norm: key,
          code: codeUpper,
          codes: [codeUpper],
          title: titleStr,
          semesterNumber: f.semester_number ? Number(f.semester_number) : null,
          finals: 0,
          cts: 0,
          years: [],
          batches: [],
          hasCombined: false,
          total: 0,
          items: [],
        };
        groups.push(g);
      } else if (!g.codes.includes(codeUpper)) {
        g.codes.push(codeUpper);
      }
      g.items.push(f);
    }
    return groups;
  }, [allQuestions]);

  const activeGroup = useMemo(() => {
    if (!selectedCourseCode) return null;
    const [selCode, selTitle] = selectedCourseCode.includes("::")
      ? selectedCourseCode.split("::")
      : [selectedCourseCode, ""];
    return (
      courseGroups.find(
        (g) =>
          g.norm === selectedCourseCode ||
          g.codes.some((c) => normCode(c) === normCode(selCode)) ||
          (selTitle && sameCourseSmart(g.code, g.title, selCode, selTitle)),
      ) || null
    );
  }, [courseGroups, selectedCourseCode]);

  const scopedQuestions = useMemo(
    () => (selectedCourseCode ? activeGroup?.items || [] : allQuestions),
    [allQuestions, selectedCourseCode, activeGroup],
  );

  const totalFinals = useMemo(
    () => scopedQuestions.filter((q) => q.question_type === "final").length,
    [scopedQuestions],
  );
  const totalCts = useMemo(
    () => scopedQuestions.filter((q) => q.question_type === "ct").length,
    [scopedQuestions],
  );

  const availableTerms = useMemo(() => {
    const s = new Set<number>();
    for (const f of scopedQuestions) {
      if (f.semester_number) s.add(Number(f.semester_number));
    }
    return Array.from(s).sort((a, b) => a - b);
  }, [scopedQuestions]);

  const availableYears = useMemo(() => {
    const s = new Set<number>();
    for (const f of scopedQuestions) {
      for (const y of expandYears(f.exam_year)) s.add(y);
    }
    return Array.from(s).sort((a, b) => b - a);
  }, [scopedQuestions]);

  const availableBatches = useMemo(() => {
    const s = new Set<number>();
    for (const f of scopedQuestions) {
      const bn = Number(f.batch_number);
      if (Number.isFinite(bn) && bn > 0) s.add(bn);
    }
    return Array.from(s).sort((a, b) => b - a);
  }, [scopedQuestions]);

  const filteredQuestions = useMemo(() => {
    const q = search.trim().toLowerCase();
    return scopedQuestions
      .filter((f) => {
        if (typeFilter !== "all" && f.question_type !== typeFilter) return false;
        if (termFilter && Number(f.semester_number) !== Number(termFilter)) return false;
        if (yearFilter && !expandYears(f.exam_year).includes(Number(yearFilter))) return false;
        if (batchFilter === "combined" && Number(f.batch_number) !== 0 && !isMultiYear(f)) return false;
        if (batchFilter && batchFilter !== "combined" && String(f.batch_number) !== batchFilter) return false;
        if (q) {
          const hay = [
            f.title,
            f.course_code,
            f.course_title,
            f.exam_year,
            f.uploader_name,
            Number(f.batch_number) === 0 ? "combined all batches" : `batch ${f.batch_number}`,
            f.semester_number ? formatYearSemester(Number(f.semester_number)) : "",
          ]
            .filter(Boolean)
            .join(" ")
            .toLowerCase();
          if (!hay.includes(q)) return false;
        }
        return true;
      })
      .sort(examSort);
  }, [scopedQuestions, typeFilter, termFilter, yearFilter, batchFilter, search]);

  const displayedCourseGroups = useMemo(() => {
    const groups: {
      norm: string;
      code: string;
      codes: string[];
      title: string;
      semesterNumber: number | null;
      finals: number;
      cts: number;
      years: number[];
      batches: number[];
      hasCombined: boolean;
      total: number;
    }[] = [];
    for (const f of filteredQuestions) {
      const codeUpper = String(f.course_code || "GENERAL").toUpperCase().trim();
      const titleStr = String(f.course_title || codeUpper).trim();
      let g = groups.find((grp) =>
        sameCourseSmart(grp.code, grp.title, codeUpper, titleStr),
      );
      if (!g) {
        const key = `${normCode(codeUpper)}::${normTitle(titleStr) || "general"}`;
        g = {
          norm: key,
          code: codeUpper,
          codes: [codeUpper],
          title: titleStr,
          semesterNumber: f.semester_number ? Number(f.semester_number) : null,
          finals: 0,
          cts: 0,
          years: [],
          batches: [],
          hasCombined: false,
          total: 0,
        };
        groups.push(g);
      } else if (!g.codes.includes(codeUpper)) {
        g.codes.push(codeUpper);
      }
      g.total += 1;
      if (f.question_type === "final") g.finals += 1;
      if (f.question_type === "ct") g.cts += 1;
      for (const y of expandYears(f.exam_year)) g.years.push(y);
      const bn = Number(f.batch_number);
      if (bn === 0 || isMultiYear(f)) {
        g.hasCombined = true;
      } else if (bn > 0 && !g.batches.includes(bn)) {
        g.batches.push(bn);
      }
    }
    return groups
      .map((g) => ({
        ...g,
        codes: [...g.codes].sort((a, b) => a.localeCompare(b, undefined, { numeric: true })),
        batches: [...g.batches].sort((a, b) => b - a),
      }))
      .sort((a, b) => a.code.localeCompare(b.code, undefined, { numeric: true }));
  }, [filteredQuestions]);

  const hasActiveFilters = Boolean(termFilter || yearFilter || batchFilter || search.trim() || typeFilter !== "all");

  const resetFilters = () => {
    setTermFilter("");
    setYearFilter("");
    setBatchFilter("");
    setSearch("");
    setTypeFilter("all");
  };

  const refresh = () => {
    qc.invalidateQueries({ queryKey: [ctx.user, "question-bank-files"] });
    qc.invalidateQueries({ queryKey: [ctx.user, "archive-all-files"] });
    qc.invalidateQueries({ queryKey: [ctx.user, "archive-batches"] });
  };

  const canModify = (f: Row) =>
    Boolean(
      canContribute &&
        (ctx.owner ||
          ctx.profile.role === "admin" ||
          f.uploaded_by === ctx.user ||
          (ctx.profile.is_cr &&
            (ctx.profile.cr_batch_id === f.batch_id || ctx.profile.batch_id === f.batch_id))),
    );

  const handleOpen = (f: Row) => {
    setActionError(null);
    trackEvent("resource_open", {
      resource_id: f.id,
      title: f.title,
      source: "question_bank",
    });
    openFile(f).catch(setActionError);
  };

  const handleShare = async (f: Row) => {
    setActionError(null);
    try {
      const result = await shareProtectedFile(f);
      if (result === "copied") {
        setSharedId(f.id);
        setTimeout(() => setSharedId((c) => (c === f.id ? null : c)), 1800);
      }
    } catch (err) {
      setActionError(err);
    }
  };

  const handleDownload = async (f: Row) => {
    if (isDriveUrl(f.link_url, f.provider) && isGoogleDriveFolderUrl(f.link_url)) {
      handleOpen(f);
      return;
    }
    setDownloadingId(f.id);
    setActionError(null);
    try {
      await downloadFile(f);
    } catch (err) {
      setActionError(err);
    } finally {
      setDownloadingId((c) => (c === f.id ? null : c));
    }
  };

  const showSemesterPicker =
    !selectedCourseCode &&
    view === "courses" &&
    !termFilter &&
    !search.trim() &&
    !questionsQuery.isPending &&
    availableTerms.length > 0;

  return (
    <div className="archive-screen qb-screen">
      <header className="library-header">
        <div className="library-header-left">
          {ctx.openDrawer && !selectedCourseCode && !termFilter && (
            <button
              type="button"
              className="icon hamburger-btn"
              aria-label="Open navigation menu"
              onClick={ctx.openDrawer}
            >
              <Menu size={22} strokeWidth={2.2} />
            </button>
          )}
          <div className="library-title-block">
            {selectedCourseCode ? (
              <button
                type="button"
                className="library-back-pill"
                onClick={() => setSelectedCourseCode(null)}
              >
                <ArrowLeft size={14} />{" "}
                {termFilter ? formatYearSemesterShort(Number(termFilter)) : "Question Bank"}
              </button>
            ) : termFilter ? (
              <button
                type="button"
                className="library-back-pill"
                onClick={() => {
                  setTermFilter("");
                  setYearFilter("");
                  setBatchFilter("");
                  setTypeFilter("all");
                }}
              >
                <ArrowLeft size={14} /> All Semesters
              </button>
            ) : null}
            <h1>
              {activeGroup
                ? activeGroup.title
                : termFilter
                  ? formatYearSemester(Number(termFilter))
                  : "Question Bank"}
            </h1>
            <p>
              {activeGroup
                ? `${activeGroup.code}${
                    activeGroup.years.length > 0
                      ? ` · ${formatYearCoverage(activeGroup.years)}`
                      : ""
                  }`
                : termFilter
                  ? `${deptCode} · ${displayedCourseGroups.length} ${displayedCourseGroups.length === 1 ? "course" : "courses"}`
                  : `${deptCode} · ${availableTerms.length} ${availableTerms.length === 1 ? "semester" : "semesters"} with questions`}
            </p>
          </div>
        </div>
        <div className="library-heading-actions">
          {(termFilter || activeGroup) && (
            <button
              type="button"
              className="file-action-btn share"
              style={{
                height: "32px",
                minHeight: "32px",
                padding: "0 11px",
                borderRadius: "10px",
                border: "1px solid var(--border)",
                background: "var(--card)",
                color: folderCopied ? "#10b981" : "var(--text)",
                fontSize: "12.5px",
                fontWeight: 600,
              }}
              onClick={async () => {
                const label = activeGroup
                  ? `${activeGroup.title} (${activeGroup.code})`
                  : `${formatYearSemester(Number(termFilter))} · Question Bank`;
                const res = await shareProtectedFolder(
                  {
                    tab: "question-bank",
                    term: termFilter || activeGroup?.semesterNumber || null,
                    course: activeGroup?.code || null,
                    courseTitle: activeGroup?.title || null,
                  },
                  label,
                );
                if (res === "copied") {
                  setFolderCopied(true);
                  setTimeout(() => setFolderCopied(false), 1800);
                }
              }}
              aria-label="Share this folder"
              title="Share link to this Question Bank folder (sign-in required)"
            >
              {folderCopied ? <Check size={14} strokeWidth={2.3} /> : <Share2 size={14} strokeWidth={2.1} />}
              <span>{folderCopied ? "Copied" : "Share"}</span>
            </button>
          )}
          {canContribute && (
            <button
              type="button"
              className="library-add-btn"
              onClick={() => setAddOpen(true)}
            >
              <Plus size={16} strokeWidth={2.5} />
              <span>Add</span>
            </button>
          )}
        </div>
      </header>

      <label className="search library-search-bar open">
        <Search size={16} />
        <input
          value={search}
          maxLength={100}
          aria-label="Search Question Bank"
          placeholder="Search courses, titles, or exam years…"
          onChange={(e) => setSearch(e.target.value)}
        />
      </label>

      {/* One-Tap Type Pills + View Mode — hidden on initial Semester Picker screen */}
      {!showSemesterPicker && (
        <div className="qb-toolbar">
          <div className="qb-type-pills" role="tablist" aria-label="Question type">
            {(
              [
                ["all", "All", scopedQuestions.length],
                ["final", "Semester Final", totalFinals],
                ["ct", "Class Test", totalCts],
              ] as const
            ).map(([id, label, count]) => (
              <button
                key={id}
                type="button"
                role="tab"
                aria-selected={typeFilter === id}
                className={`qb-pill ${typeFilter === id ? "active" : ""}`}
                onClick={() => setTypeFilter(id)}
              >
                <span>{label}</span>
                <small>{count}</small>
              </button>
            ))}
          </div>
          {!selectedCourseCode && (
            <div className="library-segmented qb-view-toggle" role="tablist" aria-label="Question Bank layout">
              <button
                type="button"
                role="tab"
                aria-selected={view === "courses"}
                className={`library-segment-btn ${view === "courses" ? "active" : ""}`}
                onClick={() => setView("courses")}
              >
                By Course
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={view === "latest"}
                className={`library-segment-btn ${view === "latest" ? "active" : ""}`}
                onClick={() => setView("latest")}
              >
                Latest
              </button>
            </div>
          )}
        </div>
      )}

      {/* Contextual Secondary Filters — hidden on Semester Picker; no redundant Term dropdown */}
      {!showSemesterPicker &&
        (availableYears.length > 1 ||
          availableBatches.length > 1 ||
          yearFilter ||
          batchFilter ||
          Boolean(search.trim() || typeFilter !== "all")) && (
          <div className="archive-smart-filters">
            {(availableYears.length > 1 || yearFilter) && (
              <select
                className="archive-year-select"
                aria-label="Filter by exam year"
                value={yearFilter}
                onChange={(e) => setYearFilter(e.target.value)}
              >
                <option value="">All years</option>
                {availableYears.map((y) => (
                  <option key={y} value={String(y)}>
                    {y}
                  </option>
                ))}
              </select>
            )}
            {(availableBatches.length > 1 || batchFilter) && (
              <select
                className="archive-year-select"
                aria-label="Filter by batch"
                value={batchFilter}
                onChange={(e) => setBatchFilter(e.target.value)}
              >
                <option value="">All batches</option>
                <option value="combined">Combined / Multi-year</option>
                {availableBatches.map((bn) => (
                  <option key={bn} value={String(bn)}>
                    Batch {bn}
                  </option>
                ))}
              </select>
            )}
            {(yearFilter || batchFilter || search.trim() || typeFilter !== "all") && (
              <button
                type="button"
                className="archive-reset-btn"
                onClick={() => {
                  setYearFilter("");
                  setBatchFilter("");
                  setSearch("");
                  setTypeFilter("all");
                }}
              >
                <RotateCcw size={12} />
                <span>Reset</span>
              </button>
            )}
          </div>
        )}

      <ErrorBox error={actionError || questionsQuery.error} retry={refresh} />

      {questionsQuery.isPending ? (
        <Skeleton />
      ) : filteredQuestions.length === 0 ? (
        <Empty
          illustration={<HelpCircle size={32} />}
          title="No question papers found"
          body={
            canContribute
              ? "Try resetting your filters or click + Add to upload a Class Test or Semester Final question."
              : "No question papers match your current filters yet."
          }
        />
      ) : showSemesterPicker ? (
        <SemesterFinderPanel
          subtitle="Only semesters with uploaded question papers are shown below."
          buttonLabel="Find All Questions"
          accentColor="#7C3AED"
          options={availableTerms.map((sem) => {
            const semRows = scopedQuestions.filter((q) => Number(q.semester_number || 0) === sem);
            const courseSet = new Set(semRows.map((q) => normCode(q.course_code)));
            const years = Array.from(
              new Set(semRows.flatMap((q) => expandYears(q.exam_year).map(String))),
            ).sort();
            return {
              semesterNumber: sem,
              coursesCount: courseSet.size,
              filesCount: semRows.length,
              years,
            };
          })}
          onFind={(sem) => setTermFilter(String(sem))}
        />
      ) : !selectedCourseCode && view === "courses" ? (
        <div className="library-course-grid">
          {displayedCourseGroups.map((g) => {
            const coverage = formatYearCoverage(g.years);
            const codeLabel =
              g.codes.length <= 2
                ? g.codes.join(" · ")
                : `${g.codes.slice(0, 2).join(" · ")} +${g.codes.length - 2}`;
            const batchLabel =
              g.batches.length === 0
                ? g.hasCombined
                  ? "Combined"
                  : ""
                : g.batches.length <= 2
                ? `Batch ${g.batches.join(", ")}${g.hasCombined ? " · Combined" : ""}`
                : `Batch ${g.batches.slice(0, 2).join(", ")} +${g.batches.length - 2}`;
            return (
              <button
                key={g.norm}
                type="button"
                className="library-course-card"
                onClick={() => setSelectedCourseCode(g.norm)}
              >
                <div className="library-course-card-top">
                  <span className="library-course-icon" style={{ background: "var(--soft)", color: "var(--muted)" }}>
                    <BookOpen size={17} strokeWidth={2} />
                  </span>
                  <span className="library-course-code" style={{ background: "var(--soft)", color: "var(--muted)" }}>
                    {codeLabel}
                  </span>
                  {batchLabel && (
                    <span className="library-course-code" style={{ background: "var(--soft)", color: "var(--text)" }}>
                      {batchLabel}
                    </span>
                  )}
                  <ChevronRight size={16} className="library-course-chevron" />
                </div>
                <strong className="library-course-title">{g.title}</strong>
                <div className="library-course-meta archive-card-footer">
                  <span>
                    {g.finals} Final · {g.cts} CT
                  </span>
                  {coverage && <span className="archive-freshness">{coverage}</span>}
                </div>
              </button>
            );
          })}
        </div>
      ) : (
        <div className="file-list">
          {filteredQuestions.map((f) => {
            const isDrive = isDriveUrl(f.link_url, f.provider);
            const isFolder = isDrive && isGoogleDriveFolderUrl(f.link_url);
            const combined = Number(f.batch_number) === 0 || isMultiYear(f);
            return (
              <div className="card file-row" key={f.id}>
                <button type="button" className="file-open" onClick={() => handleOpen(f)}>
                  <span className="file-icon archive-tile-question">
                    <HelpCircle size={20} />
                  </span>
                  <span className="archive-file-body">
                    <strong className="archive-file-title">{f.title}</strong>
                    <span className="archive-meta-tags">
                      <span className="archive-pill question">
                        {f.question_type === "ct" ? "CT" : f.question_type === "final" ? "Final" : "Question"}
                      </span>
                      {f.exam_year && <span className="archive-pill year">{f.exam_year}</span>}
                      <span className="archive-pill neutral">
                        {combined ? "Combined" : `Batch ${f.batch_number}`}
                        {f.semester_number ? ` · ${formatYearSemesterTag(Number(f.semester_number))}` : ""}
                        {!selectedCourseCode && f.course_code ? ` · ${f.course_code}` : ""}
                      </span>
                    </span>
                    {f.uploader_name && (
                      <small className="archive-file-uploader">{f.uploader_name}</small>
                    )}
                  </span>
                </button>
                <div className="file-row-actions">
                  <button
                    type="button"
                    className="file-action-btn share"
                    onClick={() => void handleShare(f)}
                    aria-label={`Share ${f.title}`}
                    title="Copy shareable link (sign-in required)"
                  >
                    {sharedId === f.id ? (
                      <Check size={15} strokeWidth={2.3} />
                    ) : (
                      <Share2 size={15} strokeWidth={2.1} />
                    )}
                    <span>{sharedId === f.id ? "Copied" : "Share"}</span>
                  </button>
                  <button
                    type="button"
                    className="file-action-btn open"
                    onClick={() => handleOpen(f)}
                    aria-label={`Open ${f.title}`}
                  >
                    <ExternalLink size={15} strokeWidth={2.2} />
                    <span>Open</span>
                  </button>
                  {!isFolder && (
                    <button
                      type="button"
                      className="file-action-btn download"
                      onClick={() => handleDownload(f)}
                      disabled={downloadingId === f.id}
                      aria-label={`Download ${f.title}`}
                    >
                      {downloadingId === f.id ? (
                        <LoaderCircle size={15} className="spin" />
                      ) : (
                        <Download size={15} strokeWidth={2.2} />
                      )}
                      <span>Download</span>
                    </button>
                  )}
                  {canModify(f) && (
                    <button
                      type="button"
                      className="icon danger"
                      aria-label="Delete question"
                      onClick={() => setDeleting(f)}
                    >
                      <Trash2 size={17} />
                    </button>
                  )}
                </div>
              </div>
            );
          })}
        </div>
      )}

      {canContribute && addOpen && (
        <Modal title="Add to Question Bank" close={() => setAddOpen(false)}>
          <QuickQuestionUploadForm
            ctx={ctx}
            batches={realBatches}
            defaultCourseCode={activeGroup?.code || ""}
            defaultCourseTitle={activeGroup?.title || ""}
            defaultSemester={
              activeGroup?.semesterNumber || Number(ctx.batchInfo?.active_semester_number) || 1
            }
            done={() => {
              setAddOpen(false);
              refresh();
            }}
          />
        </Modal>
      )}

      {deleting && (
        <Confirm
          title="Delete question paper?"
          body={`Permanently delete "${deleting.title}" from the Question Bank?`}
          close={() => setDeleting(null)}
          action={async () => {
            if (deleting.link_url) {
              await rpc("delete_archive_file", { target_file: deleting.id });
            } else {
              await edge("upload-classmate-resource", {
                action: "delete",
                resource_id: deleting.id,
              });
            }
            setDeleting(null);
            refresh();
          }}
        />
      )}
    </div>
  );
}

function QuickQuestionUploadForm({
  ctx,
  batches,
  defaultCourseCode,
  defaultCourseTitle,
  defaultSemester,
  done,
}: {
  ctx: Context;
  batches: Row[];
  defaultCourseCode: string;
  defaultCourseTitle: string;
  defaultSemester: number;
  done: () => void;
}) {
  const [batchChoice, setBatchChoice] = useState("combined");
  const [customBatchNum, setCustomBatchNum] = useState("");
  const [semesterNumber, setSemesterNumber] = useState(defaultSemester);
  const [courseCode, setCourseCode] = useState(defaultCourseCode.toUpperCase());
  const [courseTitle, setCourseTitle] = useState(toTitleCase(defaultCourseTitle));
  const [courseQuery, setCourseQuery] = useState("");
  const [coursePickerOpen, setCoursePickerOpen] = useState(false);
  const [questionType, setQuestionType] = useState<"" | "final" | "ct">("");
  const [examYear, setExamYear] = useState("");
  const [examYearActive, setExamYearActive] = useState(false);
  const [title, setTitle] = useState("");
  const [sourceType, setSourceType] = useState<"file" | "link">("file");
  const [file, setFile] = useState<File | null>(null);
  const [linkUrl, setLinkUrl] = useState("");
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);

  const isCombined = batchChoice === "combined";
  const isOther = batchChoice === "__other__";
  const selectedBatchObj = !isCombined && !isOther ? batches.find((b) => b.id === batchChoice) : null;
  const selectedBatchNumber = isOther
    ? Number(customBatchNum) || null
    : selectedBatchObj
    ? Number(selectedBatchObj.batch_number)
    : null;
  const targetBatchId =
    isCombined || isOther ? ctx.batch || batches[0]?.id || "" : batchChoice;
  const archiveBatchNumber = isOther ? Number(customBatchNum) || null : null;

  // Load ALL seeded courses for the selected batch (or union across catalog for Combined)
  const catalogQuery = useQuery({
    queryKey: [ctx.user, "qb-course-catalog", isCombined ? "all" : selectedBatchNumber, semesterNumber, targetBatchId],
    enabled: Boolean(isCombined || (selectedBatchNumber && selectedBatchNumber > 0) || targetBatchId),
    queryFn: async () => {
      let rows: Row[] = [];
      try {
        let q = supabase()
          .schema("classmate")
          .from("archive_course_catalog")
          .select("batch_number,semester_number,course_code,course_title,is_optional")
          .order("semester_number", { ascending: true })
          .order("course_code", { ascending: true })
          .order("course_title", { ascending: true });
        if (!isCombined && selectedBatchNumber) {
          q = q.eq("batch_number", selectedBatchNumber);
        }
        const { data, error } = await q;
        if (!error && data && data.length > 0) {
          rows = data as Row[];
        }
      } catch {
        // fallback below
      }
      // Fallback: use SECURITY DEFINER RPC (works even if direct table grant is pending)
      if (rows.length === 0 && !isCombined && !isOther && targetBatchId) {
        try {
          const allSems = [1, 2, 3, 4, 5, 6, 7, 8];
          const results = await Promise.all(
            allSems.map((sn) =>
              rpc<Row[]>("department_archive_course_options", {
                target_batch: targetBatchId,
                target_semester_number: sn,
              })
                .then((list) => (list || []).map((item) => ({ ...item, semester_number: sn })))
                .catch(() => [] as Row[]),
            ),
          );
          rows = results.flat();
        } catch {
          // ignore
        }
      }
      const seen = new Set<string>();
      const out: Row[] = [];
      for (const r of rows) {
        const key = `${r.semester_number}|${String(r.course_code || "").toUpperCase()}|${String(r.course_title || "").toLowerCase()}`;
        if (seen.has(key)) continue;
        seen.add(key);
        out.push(r);
      }
      return out;
    },
  });

  const matchingCourses = useMemo(() => {
    const list = catalogQuery.data || [];
    const q = courseQuery.trim().toLowerCase();
    if (!q) return list;
    return list.filter((c) => {
      const hay = [
        c.course_code,
        c.course_title,
        c.semester_number ? formatYearSemesterTag(Number(c.semester_number)) : "",
        c.is_optional ? "optional" : "",
      ]
        .filter(Boolean)
        .join(" ")
        .toLowerCase();
      return hay.includes(q);
    });
  }, [catalogQuery.data, courseQuery]);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!targetBatchId) return setErr("No active batch found.");
    if (isOther && (!archiveBatchNumber || archiveBatchNumber < 1 || archiveBatchNumber > 99)) {
      return setErr("Enter a valid batch number (1–99).");
    }
    if (!questionType) return setErr("Please select a question type.");
    if (!courseCode.trim()) return setErr("Please enter a course code.");
    if (!title.trim()) return setErr("Please enter a title.");

    setBusy(true);
    setErr(null);
    try {
      if (sourceType === "link") {
        if (!/^https?:\/\//i.test(linkUrl.trim())) {
          throw new Error("Please enter a valid http:// or https:// link.");
        }
        await rpc("add_archive_link", {
          target_batch: targetBatchId,
          target_semester_number: semesterNumber,
          target_course_code: courseCode.trim().toUpperCase(),
          target_course_title: courseTitle.trim() || courseCode.trim().toUpperCase(),
          target_title: title.trim(),
          target_link_url: linkUrl.trim(),
          target_category: "questions",
          target_question_type: questionType,
          target_exam_year: examYear.trim() || null,
          target_semester_course: null,
          target_archive_batch_number: archiveBatchNumber,
        });
      } else {
        if (!file || file.size < 1) throw new Error("Please choose a valid file to upload.");
        const start = await edge("upload-classmate-resource", {
          action: "start",
          is_archive: true,
          batch_id: targetBatchId,
          semester_number: semesterNumber,
          archive_batch_number: archiveBatchNumber,
          semester_course_id: null,
          archive_course_code: courseCode.trim().toUpperCase(),
          archive_course_title: courseTitle.trim() || courseCode.trim().toUpperCase(),
          title: title.trim(),
          category: "questions",
          question_type: questionType,
          exam_year: examYear.trim() || null,
          file_type: file.name.split(".").pop()?.toLowerCase() || "file",
          mime_type: file.type || "application/octet-stream",
          size_bytes: file.size,
        });
        const put = await fetch(start.upload_url, {
          method: "PUT",
          headers: { "Content-Type": file.type || "application/octet-stream" },
          body: file,
        });
        if (!put.ok) throw new Error("File upload interrupted. Please try again.");
        await edge("upload-classmate-resource", {
          action: "finish",
          resource_id: start.resource_id,
        });
      }
      done();
    } catch (error) {
      setErr(error instanceof Error ? error.message : "Could not save question paper.");
    } finally {
      setBusy(false);
    }
  };

  return (
    <form className="upcoming-form" onSubmit={handleSubmit}>
      {err && <div style={{ color: "#dc2626", fontSize: "0.84rem" }}>{err}</div>}
      <div className="upcoming-form-row">
        <div className="upcoming-form-group">
          <label>Batch</label>
          <select value={batchChoice} onChange={(e) => setBatchChoice(e.target.value)}>
            <option value="combined">All batches (Combined)</option>
            {batches.map((b) => (
              <option key={b.id} value={b.id}>
                Batch {b.batch_number}
              </option>
            ))}
            <option value="__other__">Other batch</option>
          </select>
          {isOther && (
            <input
              type="text"
              inputMode="numeric"
              value={customBatchNum}
              onChange={(e) => setCustomBatchNum(e.target.value.replace(/\D/g, "").slice(0, 2))}
              placeholder="e.g. 21"
              style={{ marginTop: "8px" }}
              required
            />
          )}
        </div>
        <div className="upcoming-form-group">
          <label>Year</label>
          <select
            value={toYearSemester(semesterNumber).year}
            onChange={(e) =>
              setSemesterNumber(
                toSemesterNumber(Number(e.target.value), toYearSemester(semesterNumber).semester),
              )
            }
          >
            {[1, 2, 3, 4].map((y) => (
              <option key={y} value={y}>
                {y === 1 ? "1st" : y === 2 ? "2nd" : y === 3 ? "3rd" : "4th"} Year
              </option>
            ))}
          </select>
        </div>
      </div>

      <div className="upcoming-form-group">
        <label>Semester</label>
        <div className="library-segmented" style={{ width: "100%" }}>
          {([1, 2] as const).map((s) => {
            const cur = toYearSemester(semesterNumber);
            return (
              <button
                key={s}
                type="button"
                className={`library-segment-btn ${cur.semester === s ? "active" : ""}`}
                style={{ flex: 1, justifyContent: "center" }}
                onClick={() => setSemesterNumber(toSemesterNumber(cur.year, s))}
              >
                {s === 1 ? "1st Semester" : "2nd Semester"}
              </button>
            );
          })}
        </div>
      </div>

      {(catalogQuery.data || []).length > 0 && (
        <div className="upcoming-form-group qb-course-picker">
          <label>
            Search &amp; pick course{" "}
            <small style={{ color: "var(--muted)", fontWeight: 500 }}>
              ({catalogQuery.data?.length} loaded
              {selectedBatchNumber ? ` for Batch ${selectedBatchNumber}` : " across batches"})
            </small>
          </label>
          <div className="qb-picker-input-wrap">
            <Search size={15} className="qb-picker-icon" />
            <input
              type="text"
              value={courseQuery}
              placeholder="Type keyword, e.g. OOP, CSE2101, Database, Y2 S1…"
              onFocus={() => setCoursePickerOpen(true)}
              onBlur={() => setTimeout(() => setCoursePickerOpen(false), 160)}
              onChange={(e) => {
                setCourseQuery(e.target.value);
                setCoursePickerOpen(true);
              }}
            />
          </div>
          {coursePickerOpen && (
            <div className="qb-picker-list" role="listbox" aria-label="Matching courses">
              {matchingCourses.length === 0 ? (
                <div className="qb-picker-empty">No matching courses found.</div>
              ) : (
                matchingCourses.slice(0, 40).map((c) => {
                  const key = `${c.semester_number}|${c.course_code}|${c.course_title}`;
                  return (
                    <button
                      key={key}
                      type="button"
                      className="qb-picker-item"
                      onMouseDown={(e) => {
                        e.preventDefault();
                        setCourseCode(String(c.course_code || "").toUpperCase());
                        setCourseTitle(String(c.course_title || ""));
                        if (c.semester_number) setSemesterNumber(Number(c.semester_number));
                        setCourseQuery("");
                        setCoursePickerOpen(false);
                      }}
                    >
                      <span className="qb-picker-item-main">
                        <strong>{c.course_code}</strong>
                        <span>{c.course_title}</span>
                      </span>
                      <span className="qb-picker-item-tags">
                        {c.is_optional && <small className="qb-picker-opt">Optional</small>}
                        {c.semester_number && (
                          <small className="qb-picker-term">
                            {formatYearSemesterTag(Number(c.semester_number))}
                          </small>
                        )}
                      </span>
                    </button>
                  );
                })
              )}
            </div>
          )}
        </div>
      )}

      <div className="upcoming-form-row">
        <div className="upcoming-form-group">
          <label>Course code</label>
          <input
            value={courseCode}
            onChange={(e) => setCourseCode(e.target.value.toUpperCase())}
            style={{ textTransform: "uppercase" }}
            placeholder="e.g. CSE2101"
            required
          />
        </div>
        <div className="upcoming-form-group">
          <label>Course title</label>
          <input
            value={courseTitle}
            onChange={(e) => setCourseTitle(toTitleCase(e.target.value))}
            placeholder="e.g. Object Oriented Programming"
          />
        </div>
      </div>

      <div className="upcoming-form-row">
        <div className="upcoming-form-group">
          <label>Question type</label>
          <select
            value={questionType}
            onChange={(e) => setQuestionType(e.target.value as "" | "final" | "ct")}
            required
          >
            <option value="">Select Question Type</option>
            <option value="final">Semester Final</option>
            <option value="ct">Class Test (CT)</option>
          </select>
        </div>
        <div className="upcoming-form-group">
          <label>Exam year</label>
          <input
            value={examYear}
            onChange={(e) => setExamYear(e.target.value)}
            onFocus={() => setExamYearActive(true)}
            onBlur={() => setExamYearActive(false)}
            placeholder="e.g. 2025"
            maxLength={32}
          />
          {(examYearActive || examYear.trim().length > 0) && (
            <small style={{ color: "var(--muted)", fontSize: "0.74rem", marginTop: "4px", display: "block" }}>
              Supports single year, ranges (2021-2025), or multiple years (2022, 2024).
            </small>
          )}
        </div>
      </div>

      <div className="upcoming-form-group">
        <label>Title</label>
        <input
          value={title}
          onChange={(e) => setTitle(e.target.value)}
          placeholder="e.g. CSE2101 Combined Final Questions"
          required
        />
      </div>

      <div className="upcoming-form-group">
        <label>Source</label>
        <div className="library-segmented" style={{ width: "100%" }}>
          <button
            type="button"
            className={`library-segment-btn ${sourceType === "file" ? "active" : ""}`}
            style={{ flex: 1, justifyContent: "center" }}
            onClick={() => setSourceType("file")}
          >
            <Upload size={14} /> Upload file
          </button>
          <button
            type="button"
            className={`library-segment-btn ${sourceType === "link" ? "active" : ""}`}
            style={{ flex: 1, justifyContent: "center" }}
            onClick={() => setSourceType("link")}
          >
            <Link2 size={14} /> Drive / Link
          </button>
        </div>
      </div>

      {sourceType === "file" ? (
        <input type="file" onChange={(e) => setFile(e.target.files?.[0] || null)} required />
      ) : (
        <input
          type="url"
          value={linkUrl}
          onChange={(e) => setLinkUrl(e.target.value)}
          placeholder="https://drive.google.com/..."
          required
        />
      )}

      <button type="submit" className="primary" disabled={busy} style={{ width: "100%" }}>
        {busy ? "Uploading…" : "Save to Question Bank"}
      </button>
    </form>
  );
}
