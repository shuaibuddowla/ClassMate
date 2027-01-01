"use client";

import { useEffect, useMemo, useState } from "react";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import {
  Archive as ArchiveIcon,
  ArrowLeft,
  BookOpen,
  Check,
  ChevronRight,
  Clock,
  Download,
  ExternalLink,
  FileText,
  FolderOpen,
  HelpCircle,
  Link2,
  LoaderCircle,
  Menu,
  MoreVertical,
  Plus,
  RotateCcw,
  Search,
  Share2,
  Sparkles,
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

const COURSE_ACCENTS = [
  { color: "var(--muted)", bg: "var(--soft)" },
];

type ArchiveMode = "courses" | "batches" | "questions";
type ResourceTypeFilter = "all" | "notes" | "ct" | "final";

function toTitleCase(input: string): string {
  return input.replace(/\b([a-zA-Z])/g, (ch) => ch.toUpperCase());
}

function expandExamYears(raw?: string | null): string[] {
  const s = String(raw || "").trim();
  if (!s) return [];
  const years = new Set<string>();
  const rangeRegex = /\b(19\d{2}|20\d{2})\s*(?:-|–|—|to)\s*(19\d{2}|20\d{2})\b/gi;
  let m: RegExpExecArray | null;
  while ((m = rangeRegex.exec(s)) !== null) {
    const a = Number(m[1]);
    const b = Number(m[2]);
    const start = Math.min(a, b);
    const end = Math.max(a, b);
    if (end - start <= 20) {
      for (let y = start; y <= end; y += 1) years.add(String(y));
    }
  }
  const singleRegex = /\b(19\d{2}|20\d{2})\b/g;
  while ((m = singleRegex.exec(s)) !== null) {
    years.add(m[1]);
  }
  if (years.size === 0) return [s];
  return Array.from(years).sort((a, b) => b.localeCompare(a));
}

const STOPWORDS = new Set([
  "and",
  "of",
  "in",
  "the",
  "to",
  "for",
  "with",
  "an",
  "a",
  "on",
  "introduction",
  "intro",
  "fundamentals",
  "principles",
  "concepts",
  "theory",
  "course",
  "part",
  "lab",
  "laboratory",
  "sessional",
  "practical",
  "project",
  "i",
  "ii",
  "iii",
  "iv",
  "1",
  "2",
  "3",
  "4",
]);

const ALIAS_GROUPS: string[][] = [
  ["oop", "object oriented programming"],
  ["dsa", "data structures algorithms", "data structure algorithm"],
  ["ds", "data structures", "data structure"],
  ["algo", "algorithms", "algorithm", "design analysis algorithms"],
  ["coa", "computer organization architecture"],
  ["dbms", "database management system", "database management systems", "database system", "database systems"],
  ["os", "operating system", "operating systems"],
  ["cn", "computer network", "computer networks", "data communication"],
  ["se", "software engineering"],
  ["ai", "artificial intelligence"],
  ["ml", "machine learning"],
  ["dl", "deep learning"],
  ["toc", "theory computation", "automata", "formal languages"],
  ["dld", "digital logic design"],
  ["dm", "discrete math", "discrete mathematics"],
  ["cg", "computer graphics"],
  ["cd", "compiler design", "compilers"],
  ["micro", "microprocessor", "microprocessors", "microcontroller", "interfacing"],
];

function normalizeCourseCode(code?: string | null): string {
  return String(code || "")
    .toUpperCase()
    .replace(/[^A-Z0-9]/g, "");
}

function isLabCourse(code?: string | null, title?: string | null): boolean {
  const t = String(title || "").toLowerCase();
  if (/\b(lab|laboratory|sessional|practical)\b/.test(t)) return true;
  const digits = normalizeCourseCode(code).match(/\d+$/);
  if (digits && digits[0].length >= 3) {
    const n = Number(digits[0]);
    if (Number.isFinite(n) && n % 2 === 0) return true;
  }
  return false;
}

function normalizeTitleWords(title?: string | null): string[] {
  return String(title || "")
    .toLowerCase()
    .replace(/&/g, " ")
    .replace(/[^a-z0-9\s]/g, " ")
    .split(/\s+/)
    .filter((w) => w && !STOPWORDS.has(w));
}

function normalizeTitleKey(title?: string | null): string {
  return normalizeTitleWords(title).join(" ");
}

function getAliasGroupIndex(code?: string | null, title?: string | null): number {
  const titleKey = normalizeTitleKey(title);
  const codeAlpha = String(code || "")
    .toLowerCase()
    .replace(/[^a-z]/g, "");
  const rawLower = String(title || "").toLowerCase().trim();
  for (let i = 0; i < ALIAS_GROUPS.length; i += 1) {
    const group = ALIAS_GROUPS[i];
    if (
      group.some(
        (alias) =>
          titleKey === alias ||
          rawLower === alias ||
          (alias.length <= 5 && codeAlpha === alias) ||
          (alias.length > 5 && titleKey.includes(alias)),
      )
    ) {
      return i;
    }
  }
  return -1;
}

function coursesMatchSmart(
  aCode?: string | null,
  aTitle?: string | null,
  bCode?: string | null,
  bTitle?: string | null,
): boolean {
  const na = normalizeCourseCode(aCode);
  const nb = normalizeCourseCode(bCode);
  if (na && nb && na === nb) return true;

  // Never merge theory with lab/sessional courses by fuzzy title
  if (isLabCourse(aCode, aTitle) !== isLabCourse(bCode, bTitle)) return false;

  const taKey = normalizeTitleKey(aTitle);
  const tbKey = normalizeTitleKey(bTitle);
  if (taKey && tbKey && taKey === tbKey) return true;

  const ga = getAliasGroupIndex(aCode, aTitle);
  const gb = getAliasGroupIndex(bCode, bTitle);
  if (ga !== -1 && ga === gb) return true;

  const ta = new Set(normalizeTitleWords(aTitle));
  const tb = new Set(normalizeTitleWords(bTitle));
  if (ta.size === 0 || tb.size === 0) return false;
  let shared = 0;
  for (const w of ta) {
    if (tb.has(w)) shared += 1;
  }
  const union = ta.size + tb.size - shared;
  const jaccard = union > 0 ? shared / union : 0;
  if (shared >= 2 && jaccard >= 0.6) return true;
  if (ta.size === 1 && tb.size === 1 && shared === 1) {
    const only = Array.from(ta)[0];
    if (only.length >= 4) return true;
  }
  return false;
}

function formatBatchList(batchNums: number[]): string {
  const sorted = Array.from(new Set(batchNums)).sort((a, b) => b - a);
  if (sorted.length === 0) return "";
  const shown = sorted.slice(0, 3).map((n) => `Batch ${n}`).join(" · ");
  return sorted.length > 3 ? `${shown} +${sorted.length - 3}` : shown;
}

function isDriveUrl(url?: string | null, provider?: string | null): boolean {
  return Boolean(
    (url && /drive\.google\.com|docs\.google\.com|google\.com\/drive/i.test(url)) ||
      provider === "drive",
  );
}

function formatFreshness(iso?: string | null): string {
  if (!iso) return "";
  const ms = Date.parse(iso);
  if (!Number.isFinite(ms)) return "";
  const diffDays = Math.floor((Date.now() - ms) / 86_400_000);
  if (diffDays <= 0) return "Updated today";
  if (diffDays === 1) return "Updated 1d ago";
  if (diffDays < 14) return `Updated ${diffDays}d ago`;
  return `Updated ${new Date(ms).toLocaleDateString("en", { month: "short", day: "numeric" })}`;
}

function isCombinedQuestion(f: Row): boolean {
  if (f.category !== "questions") return false;
  if (Number(f.batch_number) === 0 || Number(f.archive_batch_number) === 0) return true;
  const ey = String(f.exam_year || "").trim();
  return /\d{4}\s*[-–,]\s*\d{4}/.test(ey);
}

function fileMatchesType(f: Row, typeFilter: ResourceTypeFilter): boolean {
  if (typeFilter === "all") return true;
  if (typeFilter === "ct") return f.category === "questions" && f.question_type === "ct";
  if (typeFilter === "final") return f.category === "questions" && f.question_type === "final";
  // "notes": all non-question materials, including Google Drive folders & links
  return f.category !== "questions";
}

export default function Archive({ ctx }: { ctx: Context }) {
  const qc = useQueryClient();
  const deptCode = String(
    ctx.batchInfo?.departments?.code || "CSE",
  ).toUpperCase();
  const archiveTitle = `${deptCode} Archive`;

  const [mode, setMode] = useState<ArchiveMode>("batches");
  const [selectedBatch, setSelectedBatch] = useState<Row | null>(null);
  const [selectedSemester, setSelectedSemester] = useState<number | null>(null);
  const [selectedCourse, setSelectedCourse] = useState<Row | null>(null);
  const [courseIsCrossBatch, setCourseIsCrossBatch] = useState(false);
  const [courseSection, setCourseSection] = useState<"materials" | "questions">("materials");

  // Multi-filters
  const [termFilter, setTermFilter] = useState<string>("");
  const [batchFilter, setBatchFilter] = useState<string>("");
  const [typeFilter, setTypeFilter] = useState<ResourceTypeFilter>("all");
  const [yearFilter, setYearFilter] = useState<string>("");
  const [search, setSearch] = useState("");

  // Modals & row state
  const [addOpen, setAddOpen] = useState(false);
  const [editing, setEditing] = useState<Row | null>(null);
  const [deleting, setDeleting] = useState<Row | null>(null);
  const [downloadingId, setDownloadingId] = useState<string | null>(null);
  const [sharedId, setSharedId] = useState<string | null>(null);
  const [folderCopied, setFolderCopied] = useState(false);
  const [actionError, setActionError] = useState<unknown>(null);

  // Restore exact folder deep-link from shared Archive link after sign-in
  useEffect(() => {
    try {
      const targetTerm = sessionStorage.getItem("cm_archive_term");
      const targetCourse = sessionStorage.getItem("cm_archive_course");
      const targetTitle = sessionStorage.getItem("cm_archive_course_title");
      const targetBatch = sessionStorage.getItem("cm_archive_batch");
      if (targetTerm || targetCourse || targetBatch) {
        if (targetTerm) sessionStorage.removeItem("cm_archive_term");
        if (targetCourse) sessionStorage.removeItem("cm_archive_course");
        if (targetTitle) sessionStorage.removeItem("cm_archive_course_title");
        if (targetBatch) sessionStorage.removeItem("cm_archive_batch");

        if (targetCourse) {
          setSelectedCourse({
            course_code: targetCourse,
            course_title: targetTitle || targetCourse,
          });
          setCourseIsCrossBatch(!targetBatch);
        }
        if (targetTerm) {
          const sn = Number(targetTerm);
          if (Number.isFinite(sn) && sn > 0) {
            setSelectedSemester(sn);
            setTermFilter(String(sn));
          }
        }
      }
    } catch {
      // ignore storage errors
    }
  }, []);

  useEffect(() => {
    const onPop = () => {
      const st = history.state?.classmateArchive;
      if (!st) {
        setSelectedBatch(null);
        setSelectedSemester(null);
        setSelectedCourse(null);
        setCourseIsCrossBatch(false);
      } else {
        setMode("batches");
        setSelectedBatch(st.batch || null);
        setSelectedSemester(st.semester ?? null);
        setSelectedCourse(st.course || null);
        setCourseIsCrossBatch(Boolean(st.crossBatch));
      }
    };
    window.addEventListener("popstate", onPop);
    return () => window.removeEventListener("popstate", onPop);
  }, []);

  const pushArchiveState = (next: {
    mode: ArchiveMode;
    batch: Row | null;
    semester: number | null;
    course: Row | null;
    crossBatch?: boolean;
  }) => {
    setMode(next.mode);
    setSelectedBatch(next.batch);
    setSelectedSemester(next.semester);
    setSelectedCourse(next.course);
    setCourseIsCrossBatch(Boolean(next.crossBatch));
    history.pushState(
      { classmateTab: "archive", classmateArchive: next },
      "",
      "/#archive",
    );
  };

  const goBackOneLevel = () => {
    if (history.state?.classmateArchive) {
      history.back();
      return;
    }
    if (selectedCourse) {
      setSelectedCourse(null);
      setCourseIsCrossBatch(false);
    } else if (selectedSemester !== null) {
      setSelectedSemester(null);
    } else if (selectedBatch) {
      setSelectedBatch(null);
    }
  };

  const batchesQuery = useQuery({
    queryKey: [ctx.user, "archive-batches"],
    queryFn: () => rpc<Row[]>("department_archive_batches"),
  });

  // Load up to 200 recent department files for instant By Course grouping,
  // multi-filtering, completeness checks, and upload freshness indicators.
  const allFilesQuery = useQuery({
    queryKey: [ctx.user, "archive-all-files"],
    queryFn: () =>
      rpc<Row[]>("department_archive_files", {
        target_batch: null,
        target_semester_number: null,
        target_course_code: null,
        target_section: "all",
        target_question_type: null,
        target_exam_year: null,
        target_search: null,
        page_limit: 200,
      }),
  });

  const semestersQuery = useQuery({
    queryKey: [ctx.user, "archive-semesters", selectedBatch?.id],
    enabled: Boolean(selectedBatch?.id && !selectedBatch?.is_virtual && !courseIsCrossBatch),
    queryFn: () =>
      rpc<Row[]>("department_archive_semesters", {
        target_batch: selectedBatch!.id,
      }),
  });

  const coursesQuery = useQuery({
    queryKey: [ctx.user, "archive-courses", selectedBatch?.id, selectedSemester],
    enabled: Boolean(selectedBatch?.id && !selectedBatch?.is_virtual && selectedSemester !== null && !courseIsCrossBatch),
    queryFn: () =>
      rpc<Row[]>("department_archive_courses", {
        target_batch: selectedBatch!.id,
        target_semester_number: selectedSemester,
      }),
  });

  const realBatches = batchesQuery.data || [];
  const allFiles = allFilesQuery.data || [];

  // Merge real ClassMate batches with any non-ClassMate archive_batch_number found in files
  const batches = useMemo(() => {
    const knownNums = new Set(realBatches.map((b) => Number(b.batch_number)));
    const virtualMap = new Map<
      number,
      { terms: Set<number>; materials: number; questions: number; deptCode: string }
    >();
    for (const f of allFiles) {
      const bn = Number(f.batch_number);
      if (!bn || knownNums.has(bn)) continue;
      let v = virtualMap.get(bn);
      if (!v) {
        v = {
          terms: new Set<number>(),
          materials: 0,
          questions: 0,
          deptCode: String(f.department_code || deptCode).toUpperCase(),
        };
        virtualMap.set(bn, v);
      }
      if (f.semester_number) v.terms.add(Number(f.semester_number));
      if (f.category === "questions") v.questions += 1;
      else v.materials += 1;
    }
    const virtuals: Row[] = Array.from(virtualMap.entries()).map(([bn, v]) => ({
      id: `virtual:${bn}`,
      is_virtual: true,
      batch_number: bn,
      department_code: v.deptCode,
      semesters_with_data: v.terms.size,
      materials_count: v.materials,
      questions_count: v.questions,
    }));
    return [...realBatches, ...virtuals].sort(
      (a, b) => Number(b.batch_number || 0) - Number(a.batch_number || 0),
    );
  }, [realBatches, allFiles, deptCode]);

  const virtualSemesters = useMemo(() => {
    if (!selectedBatch?.is_virtual) return [] as Row[];
    const map = new Map<number, { courses: Set<string>; materials: number; questions: number }>();
    for (const f of allFiles) {
      if (Number(f.batch_number) !== Number(selectedBatch.batch_number) || !f.semester_number) continue;
      const sn = Number(f.semester_number);
      let s = map.get(sn);
      if (!s) {
        s = { courses: new Set(), materials: 0, questions: 0 };
        map.set(sn, s);
      }
      s.courses.add(String(f.course_code || "GENERAL").toUpperCase());
      if (f.category === "questions") s.questions += 1;
      else s.materials += 1;
    }
    return Array.from(map.entries())
      .sort((a, b) => b[0] - a[0])
      .map(([sn, s]) => ({
        semester_number: sn,
        status: "completed",
        courses_count: s.courses.size,
        materials_count: s.materials,
        questions_count: s.questions,
      }));
  }, [selectedBatch, allFiles]);

  const virtualCourses = useMemo(() => {
    if (!selectedBatch?.is_virtual || selectedSemester === null) return [] as Row[];
    const groups: { code: string; codes: string[]; title: string; materials: number; questions: number }[] = [];
    for (const f of allFiles) {
      if (
        Number(f.batch_number) !== Number(selectedBatch.batch_number) ||
        Number(f.semester_number) !== selectedSemester
      ) {
        continue;
      }
      const code = String(f.course_code || "GENERAL").toUpperCase();
      const title = String(f.course_title || code);
      let c = groups.find((g) => coursesMatchSmart(g.code, g.title, code, title));
      if (!c) {
        c = { code, codes: [code], title, materials: 0, questions: 0 };
        groups.push(c);
      } else if (!c.codes.includes(code)) {
        c.codes.push(code);
      }
      if (f.category === "questions") c.questions += 1;
      else c.materials += 1;
    }
    return groups
      .sort((a, b) => a.code.localeCompare(b.code, undefined, { numeric: true }))
      .map((c) => ({
        course_code: c.codes.length <= 2 ? c.codes.join(" · ") : `${c.codes.slice(0, 2).join(" · ")} +${c.codes.length - 2}`,
        course_title: c.title,
        materials_count: c.materials,
        questions_count: c.questions,
      }));
  }, [selectedBatch, selectedSemester, allFiles]);
  const totalQuestions = useMemo(
    () => batches.reduce((acc, b) => acc + (Number(b.questions_count) || 0), 0),
    [batches],
  );
  const totalMaterials = useMemo(
    () => batches.reduce((acc, b) => acc + (Number(b.materials_count) || 0), 0),
    [batches],
  );

  const currentTermNumber = Number(ctx.batchInfo?.active_semester_number) || 0;
  const currentTermCourses = ctx.courses || [];

  // Smartly aggregate files across all batches & renamed/recoded courses
  const crossBatchCourses = useMemo(() => {
    const groups: {
      key: string;
      course_code: string;
      course_title: string;
      semester_number: number | null;
      materials_count: number;
      questions_count: number;
      ct_count: number;
      final_count: number;
      batches: Set<number>;
      terms: Set<number>;
      aliasCodes: Set<string>;
      aliasTitles: Set<string>;
      latest_at: string | null;
      isCurrentTerm: boolean;
    }[] = [];

    const findOrCreateGroup = (
      rawCode: string,
      rawTitle: string,
      semesterNum: number | null,
      isCurrentTerm: boolean,
    ) => {
      const code = String(rawCode || "GENERAL").toUpperCase();
      const title = String(rawTitle || code);
      let entry = groups.find((g) => {
        if (coursesMatchSmart(g.course_code, g.course_title, code, title)) return true;
        for (const ac of g.aliasCodes) {
          if (coursesMatchSmart(ac, g.course_title, code, title)) return true;
        }
        return false;
      });
      if (!entry) {
        entry = {
          key: normalizeCourseCode(code) || normalizeTitleKey(title) || code,
          course_code: code,
          course_title: title,
          semester_number: semesterNum,
          materials_count: 0,
          questions_count: 0,
          ct_count: 0,
          final_count: 0,
          batches: new Set<number>(),
          terms: new Set<number>(),
          aliasCodes: new Set<string>([code]),
          aliasTitles: new Set<string>([title]),
          latest_at: null,
          isCurrentTerm,
        };
        groups.push(entry);
      } else {
        entry.aliasCodes.add(code);
        entry.aliasTitles.add(title);
        if (isCurrentTerm && !entry.isCurrentTerm) {
          // Prefer current term's official course code & title as primary label
          entry.course_code = code;
          entry.course_title = title;
          entry.isCurrentTerm = true;
        }
        if (!entry.semester_number && semesterNum) {
          entry.semester_number = semesterNum;
        }
      }
      return entry;
    };

    // Seed current term courses first so every subject of the user's term always appears
    for (const c of currentTermCourses) {
      const g = findOrCreateGroup(
        String(c.course_code || ""),
        String(c.course_title || c.course_code || ""),
        currentTermNumber || null,
        true,
      );
      if (currentTermNumber) g.terms.add(currentTermNumber);
    }

    for (const f of allFiles) {
      const semNum = f.semester_number ? Number(f.semester_number) : null;
      const entry = findOrCreateGroup(
        String(f.course_code || "GENERAL"),
        String(f.course_title || f.course_code || "General"),
        semNum,
        false,
      );
      if (f.category === "questions") {
        entry.questions_count += 1;
        if (f.question_type === "ct") entry.ct_count += 1;
        if (f.question_type === "final") entry.final_count += 1;
      } else {
        entry.materials_count += 1;
      }
      if (f.batch_number) entry.batches.add(Number(f.batch_number));
      if (semNum) entry.terms.add(semNum);
      if (f.created_at && (!entry.latest_at || String(f.created_at) > entry.latest_at)) {
        entry.latest_at = String(f.created_at);
      }
    }

    return groups.sort((a, b) => {
      if (a.isCurrentTerm !== b.isCurrentTerm) return a.isCurrentTerm ? -1 : 1;
      return a.course_code.localeCompare(b.course_code, undefined, { numeric: true });
    });
  }, [allFiles, currentTermCourses, currentTermNumber]);

  const filteredCrossBatchCourses = useMemo(() => {
    const q = search.trim().toLowerCase();
    return crossBatchCourses.filter((c) => {
      if (termFilter && !c.terms.has(Number(termFilter))) return false;
      if (batchFilter) {
        const bRow = batches.find((b) => b.id === batchFilter);
        if (bRow && !c.batches.has(Number(bRow.batch_number))) return false;
      }
      if (q) {
        const codeMatches = Array.from(c.aliasCodes).some((ac) =>
          ac.toLowerCase().includes(q),
        );
        const titleMatches = Array.from(c.aliasTitles).some((at) =>
          at.toLowerCase().includes(q),
        );
        if (!codeMatches && !titleMatches) return false;
      }
      return true;
    });
  }, [crossBatchCourses, termFilter, batchFilter, batches, search]);

  const hasActiveFilters = Boolean(
    termFilter || batchFilter || typeFilter !== "all" || yearFilter || search.trim(),
  );

  const resetFilters = () => {
    setTermFilter("");
    setBatchFilter("");
    setTypeFilter("all");
    setYearFilter("");
    setSearch("");
  };

  const availableTerms = useMemo(() => {
    const set = new Set<number>();
    for (const f of allFiles) {
      if (f.semester_number) set.add(Number(f.semester_number));
    }
    return Array.from(set).sort((a, b) => a - b);
  }, [allFiles]);

  const availableYears = useMemo(() => {
    const set = new Set<string>();
    for (const f of allFiles) {
      for (const y of expandExamYears(f.exam_year)) set.add(y);
    }
    return Array.from(set).sort((a, b) => b.localeCompare(a));
  }, [allFiles]);

  // Filtered files for Question Bank, global search, and Course Detail (smart matching)
  const displayedFiles = useMemo(() => {
    const q = search.trim().toLowerCase();
    return allFiles.filter((f) => {
      if (selectedCourse) {
        const smartMatch = courseIsCrossBatch
          ? coursesMatchSmart(
              selectedCourse.course_code,
              selectedCourse.course_title,
              f.course_code,
              f.course_title,
            )
          : normalizeCourseCode(f.course_code || "GENERAL") ===
            normalizeCourseCode(selectedCourse.course_code || "");
        if (!smartMatch) return false;
        if (!courseIsCrossBatch) {
          // Combined multi-year Question Bank papers belong in Question Bank, not a single batch folder
          if (isCombinedQuestion(f)) return false;
          if (selectedBatch) {
            if (selectedBatch.is_virtual) {
              if (Number(f.batch_number) !== Number(selectedBatch.batch_number)) return false;
            } else if (Number(f.batch_number) !== Number(selectedBatch.batch_number)) {
              return false;
            }
          }
          if (selectedSemester !== null && Number(f.semester_number) !== selectedSemester) {
            return false;
          }
        }
        // Show all files (notes, CT questions, semester final questions) inside the course view.
        // Type pill filters below handle switching between All / Notes & PDFs / CT / Semester Final.
      } else if (mode === "questions") {
        if (f.category !== "questions") return false;
      }

      if (termFilter && Number(f.semester_number) !== Number(termFilter)) return false;
      if (batchFilter) {
        const bObj = batches.find((b) => b.id === batchFilter);
        if (bObj && Number(f.batch_number) !== Number(bObj.batch_number)) return false;
      }
      if (!fileMatchesType(f, typeFilter)) return false;
      if (yearFilter && !expandExamYears(f.exam_year).includes(yearFilter)) return false;

      if (q) {
        const hay = [
          f.title,
          f.course_code,
          f.course_title,
          f.exam_year,
          f.uploader_name,
          f.batch_number ? `batch ${f.batch_number}` : "",
          f.semester_number ? formatYearSemester(Number(f.semester_number)) : "",
        ]
          .filter(Boolean)
          .join(" ")
          .toLowerCase();
        if (!hay.includes(q)) return false;
      }
      return true;
    });
  }, [
    allFiles,
    selectedCourse,
    courseIsCrossBatch,
    selectedBatch,
    selectedSemester,
    courseSection,
    mode,
    termFilter,
    batchFilter,
    typeFilter,
    yearFilter,
    search,
  ]);

  const activeCourseCounts = useMemo(() => {
    if (!selectedCourse) {
      return {
        all: 0,
        materials: 0,
        questions: 0,
        ct: 0,
        final: 0,
        aliasCodes: [] as string[],
      };
    }
    let materials = 0;
    let questions = 0;
    let ct = 0;
    let final = 0;
    const codes = new Set<string>();
    const primaryNorm = normalizeCourseCode(selectedCourse.course_code);
    for (const f of allFiles) {
      const smartMatch = courseIsCrossBatch
        ? coursesMatchSmart(
            selectedCourse.course_code,
            selectedCourse.course_title,
            f.course_code,
            f.course_title,
          )
        : normalizeCourseCode(f.course_code || "GENERAL") === primaryNorm;
      if (!smartMatch) continue;
      if (!courseIsCrossBatch) {
        if (isCombinedQuestion(f)) continue;
        if (selectedBatch && Number(f.batch_number) !== Number(selectedBatch.batch_number)) continue;
        if (selectedSemester !== null && Number(f.semester_number) !== selectedSemester) {
          continue;
        }
      }
      if (f.category === "questions") {
        questions += 1;
        if (f.question_type === "ct") ct += 1;
        if (f.question_type === "final") final += 1;
      } else {
        materials += 1;
      }
      if (f.course_code && normalizeCourseCode(f.course_code) !== primaryNorm) {
        codes.add(String(f.course_code).toUpperCase());
      }
    }
    return {
      all: materials + questions,
      materials,
      questions,
      ct,
      final,
      aliasCodes: Array.from(codes),
    };
  }, [allFiles, selectedCourse, courseIsCrossBatch, selectedBatch, selectedSemester]);

  const refreshArchive = () => {
    qc.invalidateQueries({ queryKey: [ctx.user, "archive-batches"] });
    qc.invalidateQueries({ queryKey: [ctx.user, "archive-all-files"] });
    qc.invalidateQueries({ queryKey: [ctx.user, "archive-semesters"] });
    qc.invalidateQueries({ queryKey: [ctx.user, "archive-courses"] });
    qc.invalidateQueries({ queryKey: [ctx.user, ctx.batch] });
  };

  const canContribute = Boolean(
    ctx.owner ||
      ctx.profile.role === "admin" ||
      ctx.profile.role === "teacher" ||
      ctx.profile.is_cr,
  );

  const canModifyFile = (f: Row) =>
    Boolean(
      canContribute &&
        (ctx.owner ||
          ctx.profile.role === "admin" ||
          f.uploaded_by === ctx.user ||
          (ctx.profile.is_cr &&
            (ctx.profile.cr_batch_id === f.batch_id ||
              ctx.profile.batch_id === f.batch_id))),
    );

  const handleOpen = (f: Row) => {
    setActionError(null);
    trackEvent("resource_open", {
      resource_id: f.id,
      title: f.title,
      type: f.link_url ? (isDriveUrl(f.link_url, f.provider) ? "gdrive" : "external_link") : "file",
      source: "archive",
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
      trackEvent("resource_download", {
        resource_id: f.id,
        title: f.title,
        type: f.link_url ? (isDriveUrl(f.link_url, f.provider) ? "gdrive" : "external_link") : "file",
        source: "archive",
      });
      await downloadFile(f);
    } catch (err) {
      setActionError(err);
    } finally {
      setDownloadingId((curr) => (curr === f.id ? null : curr));
    }
  };

  const openCourseCrossBatch = (code: string, title?: string) => {
    const existing = crossBatchCourses.find((c) =>
      coursesMatchSmart(c.course_code, c.course_title, code, title),
    );
    setCourseSection("materials");
    setTypeFilter("all");
    setYearFilter("");
    pushArchiveState({
      mode: "courses",
      batch: null,
      semester: null,
      course: existing || {
        course_code: code.toUpperCase(),
        course_title: title || code.toUpperCase(),
        materials_count: 0,
        questions_count: 0,
        batches: new Set<number>(),
      },
      crossBatch: true,
    });
  };

  const renderFileRows = (items: Row[], showOriginBadges: boolean) => (
    <div className="file-list">
      {items.map((f) => {
        const external = Boolean(f.link_url || f.file_type === "link");
        const isDrive = isDriveUrl(f.link_url, f.provider);
        const isFolder = isDrive && isGoogleDriveFolderUrl(f.link_url);
        const isQuestion = f.category === "questions";
        const modifiable = canModifyFile(f);
        const ext = String(f.file_type || "").toLowerCase();
        const tileClass = isFolder
          ? "archive-tile-folder"
          : isDrive
            ? "file-icon-drive"
            : isQuestion
              ? "archive-tile-question"
              : ext === "pdf"
                ? "archive-tile-pdf"
                : ext === "ppt" || ext === "pptx"
                  ? "archive-tile-slide"
                  : external
                    ? "file-icon-link"
                    : "";

        return (
          <div
            className={`card file-row ${external ? "file-row-link" : ""}`}
            key={f.id}
          >
            <button type="button" className="file-open" onClick={() => handleOpen(f)}>
              <span className={`file-icon ${tileClass}`}>
                {isFolder ? (
                  <FolderOpen size={20} />
                ) : isQuestion ? (
                  <HelpCircle size={20} />
                ) : external ? (
                  <ExternalLink size={20} />
                ) : (
                  <FileText size={20} />
                )}
              </span>
              <span className="archive-file-body">
                <strong className="archive-file-title">{f.title}</strong>
                <span className="archive-meta-tags">
                  {isQuestion && (
                    <span className="archive-pill question">
                      {f.question_type === "ct"
                        ? "CT"
                        : f.question_type === "final"
                          ? "Final"
                          : "Question"}
                    </span>
                  )}
                  {f.exam_year && (
                    <span className="archive-pill year">{f.exam_year}</span>
                  )}
                  {isDrive && (
                    <span className="drive-badge">
                      {isFolder ? "Drive Folder" : "Drive"}
                    </span>
                  )}
                  {external && !isDrive && (
                    <span className="drive-badge external-badge">Link</span>
                  )}
                  {showOriginBadges && (
                    <span className="archive-pill neutral">
                      {isQuestion && expandExamYears(f.exam_year).length > 1
                        ? "Combined"
                        : f.batch_number
                          ? `Batch ${f.batch_number}`
                          : String(f.department_code || deptCode).toUpperCase()}
                      {f.semester_number ? ` · ${formatYearSemesterTag(Number(f.semester_number))}` : ""}
                      {f.course_code ? ` · ${f.course_code}` : ""}
                    </span>
                  )}
                </span>
                {f.uploader_name && (
                  <small className="archive-file-uploader">
                    {f.uploader_name}
                  </small>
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
              {modifiable && (
                <>
                  <button
                    type="button"
                    className="icon"
                    aria-label="Edit archive file"
                    onClick={() => setEditing(f)}
                  >
                    <MoreVertical size={18} />
                  </button>
                  <button
                    type="button"
                    className="icon danger"
                    aria-label="Delete archive file"
                    onClick={() => setDeleting(f)}
                  >
                    <Trash2 size={17} />
                  </button>
                </>
              )}
            </div>
          </div>
        );
      })}
    </div>
  );

  const isFilteringRoot =
    !selectedCourse &&
    !selectedBatch &&
    (mode === "questions" || search.trim().length > 0 || termFilter || batchFilter || typeFilter !== "all" || yearFilter);

  return (
    <div className="archive-screen">
      <header className="library-header">
        <div className="library-header-left">
          {ctx.openDrawer && !selectedBatch && !selectedCourse && (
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
            {(selectedBatch || selectedSemester !== null || selectedCourse) && (
              <button
                type="button"
                className="library-back-pill"
                onClick={goBackOneLevel}
              >
                <ArrowLeft size={14} />{" "}
                {selectedCourse && courseIsCrossBatch
                  ? `Back to ${archiveTitle}`
                  : selectedCourse
                    ? formatYearSemesterShort(selectedSemester)
                    : selectedSemester !== null
                      ? `${deptCode} Batch ${selectedBatch?.batch_number}`
                      : `Back to ${archiveTitle}`}
              </button>
            )}
            <h1>
              {selectedCourse
                ? selectedCourse.course_title
                : selectedSemester !== null
                  ? formatYearSemester(selectedSemester)
                  : selectedBatch
                    ? `${deptCode} Batch ${selectedBatch.batch_number}`
                    : archiveTitle}
            </h1>
            <p>
              {selectedCourse && courseIsCrossBatch
                ? `${selectedCourse.course_code} · Across all batches${
                    activeCourseCounts.aliasCodes.length > 0
                      ? ` · Also matching ${activeCourseCounts.aliasCodes.join(", ")}`
                      : ""
                  }`
                : selectedCourse
                  ? `${selectedCourse.course_code} · ${deptCode} Batch ${selectedBatch?.batch_number} · ${formatYearSemesterShort(selectedSemester)}`
                  : selectedSemester !== null
                    ? `${deptCode} Batch ${selectedBatch?.batch_number} · Courses with shared files`
                    : selectedBatch
                      ? "Semesters with saved materials & questions"
                      : `${batches.length} batches · ${totalMaterials} materials · ${totalQuestions} questions`}
            </p>
          </div>
        </div>
        <div className="library-heading-actions">
          {(selectedBatch || selectedSemester !== null || selectedCourse) && (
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
                const label = selectedCourse
                  ? `${selectedCourse.course_title} (${selectedCourse.course_code})`
                  : selectedSemester !== null
                    ? `${formatYearSemester(selectedSemester)} · ${archiveTitle}`
                    : `${deptCode} Batch ${selectedBatch?.batch_number} · ${archiveTitle}`;
                const res = await shareProtectedFolder(
                  {
                    tab: "archive",
                    term: selectedSemester,
                    course: selectedCourse?.course_code || null,
                    courseTitle: selectedCourse?.course_title || null,
                    batch: selectedBatch?.batch_number ? String(selectedBatch.batch_number) : null,
                  },
                  label,
                );
                if (res === "copied") {
                  setFolderCopied(true);
                  setTimeout(() => setFolderCopied(false), 1800);
                }
              }}
              aria-label="Share this folder"
              title="Share link to this Archive folder (sign-in required)"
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

      {/* Global Search */}
      <label className="search library-search-bar open">
        <Search size={16} />
        <input
          value={search}
          maxLength={100}
          aria-label="Search archive"
          placeholder="Search courses, notes, Drive folders, batches, or exam years…"
          onChange={(e) => setSearch(e.target.value)}
        />
      </label>

      {/* Filter Bar — shown only inside a course view */}
      {selectedCourse && (
        <div className="archive-smart-filters">
          {batches.length > 1 && courseIsCrossBatch && (
            <select
              className="archive-year-select"
              aria-label="Filter by batch"
              value={batchFilter}
              onChange={(e) => setBatchFilter(e.target.value)}
            >
              <option value="">All batches</option>
              {batches.map((b) => (
                <option key={b.id} value={b.id}>
                  Batch {b.batch_number}
                </option>
              ))}
            </select>
          )}
          <div className="qb-type-pills" role="tablist" aria-label="Filter by resource type">
            {(
              [
                ["all", "All", activeCourseCounts.all],
                ["notes", "Notes & PDFs", activeCourseCounts.materials],
                ["ct", "CT Questions", activeCourseCounts.ct],
                ["final", "Semester Final Questions", activeCourseCounts.final],
              ] as const
            ).map(([key, label, count]) => (
              <button
                key={key}
                type="button"
                role="tab"
                aria-selected={typeFilter === key}
                className={`qb-pill ${typeFilter === key ? "active" : ""}`}
                onClick={() => setTypeFilter(key)}
              >
                <span>{label}</span>
                <small>{count}</small>
              </button>
            ))}
          </div>
          {(typeFilter === "ct" || typeFilter === "final" || activeCourseCounts.questions > 0) &&
            availableYears.length > 0 && (
              <select
                className="archive-year-select"
                aria-label="Filter by exam year"
                value={yearFilter}
                onChange={(e) => setYearFilter(e.target.value)}
              >
                <option value="">All years</option>
                {availableYears.map((y) => (
                  <option key={y} value={y}>
                    {y}
                  </option>
                ))}
              </select>
            )}
          {hasActiveFilters && (
            <button
              type="button"
              className="archive-reset-btn"
              onClick={resetFilters}
            >
              <RotateCcw size={12} />
              <span>Reset</span>
            </button>
          )}
        </div>
      )}

      <ErrorBox
        error={
          actionError ||
          batchesQuery.error ||
          allFilesQuery.error ||
          semestersQuery.error ||
          coursesQuery.error
        }
        retry={refreshArchive}
      />

      {/* Active multi-filter / search / Question Bank file feed */}
      {isFilteringRoot && (mode === "questions" || typeFilter !== "all" || yearFilter || search.trim()) ? (
        <section>
          <div className="library-files-header">
            <span className="library-section-eyebrow">
              {mode === "questions" ? "Question Bank" : "Matching files"} · {displayedFiles.length}
            </span>
          </div>
          {allFilesQuery.isPending ? (
            <Skeleton />
          ) : displayedFiles.length === 0 ? (
            <Empty
              illustration={<HelpCircle size={32} />}
              title={mode === "questions" ? "No matching questions" : "No matching files"}
              body="Try resetting your filters or add the first resource for this course."
            />
          ) : (
            renderFileRows(displayedFiles, true)
          )}
        </section>
      ) : !selectedBatch && !selectedCourse && mode === "courses" ? (
        /* #1: By Course (Cross-Batch) View */
        <section>
          {allFilesQuery.isPending ? (
            <Skeleton />
          ) : filteredCrossBatchCourses.length === 0 ? (
            <Empty
              illustration={<BookOpen size={32} />}
              title="No courses found"
              body="Upload materials or questions to start building the department archive."
            />
          ) : (
            <div className="library-course-grid">
              {filteredCrossBatchCourses.map((c, idx) => {
                const accent = COURSE_ACCENTS[idx % COURSE_ACCENTS.length];
                const batchList = Array.from(c.batches).sort((a, b) => b - a);
                const needsQuestions = c.questions_count === 0;
                const freshness = formatFreshness(c.latest_at);
                return (
                  <button
                    key={c.key}
                    type="button"
                    className="library-course-card archive-course-card-v2"
                    onClick={() => openCourseCrossBatch(c.course_code, c.course_title)}
                  >
                    <div className="library-course-card-top">
                      <span
                        className="library-course-icon"
                        style={{ background: accent.bg, color: accent.color }}
                      >
                        <BookOpen size={17} strokeWidth={2.1} />
                      </span>
                      <span
                        className="library-course-code"
                        style={{ color: accent.color, background: accent.bg }}
                      >
                        {c.course_code}
                      </span>
                      <ChevronRight size={16} className="library-course-chevron" />
                    </div>
                    <strong className="library-course-title">{c.course_title}</strong>
                    <div className="archive-card-badges">
                      {batchList.length > 0 && (
                        <span className="archive-pill neutral">
                          {formatBatchList(batchList)}
                        </span>
                      )}
                      {needsQuestions && (
                        <span className="archive-completeness-pill warn">
                          No Q-Bank
                        </span>
                      )}
                    </div>
                    <div className="library-course-meta archive-card-footer">
                      <span>
                        {c.materials_count} materials · {c.questions_count} Q
                      </span>
                      {freshness && (
                        <span className="archive-freshness">
                          <Clock size={11} /> {freshness}
                        </span>
                      )}
                    </div>
                  </button>
                );
              })}
            </div>
          )}
        </section>
      ) : !selectedBatch && !selectedCourse && mode === "batches" ? (
        /* By Batch Level 1 */
        <section>
          {batchesQuery.isPending ? (
            <Skeleton />
          ) : batches.length === 0 ? (
            <Empty
              illustration={<ArchiveIcon size={32} />}
              title="No archive batches yet"
              body="Active batches in your department will appear here automatically."
            />
          ) : (
            <div className="library-course-grid">
              {batches.map((b, idx) => {
                const accent = COURSE_ACCENTS[idx % COURSE_ACCENTS.length];
                return (
                  <button
                    key={b.id}
                    type="button"
                    className="library-course-card"
                    onClick={() =>
                      pushArchiveState({
                        mode: "batches",
                        batch: b,
                        semester: null,
                        course: null,
                      })
                    }
                  >
                    <div className="library-course-card-top">
                      <span
                        className="library-course-icon"
                        style={{ background: accent.bg, color: accent.color }}
                      >
                        <ArchiveIcon size={17} strokeWidth={2.1} />
                      </span>
                      <span
                        className="library-course-code"
                        style={{ color: accent.color, background: accent.bg }}
                      >
                        {String(b.department_code || deptCode).toUpperCase()} {b.batch_number}
                      </span>
                      <ChevronRight size={16} className="library-course-chevron" />
                    </div>
                    <strong className="library-course-title">
                      {String(b.department_code || deptCode).toUpperCase()} Batch {b.batch_number}
                    </strong>
                    <div className="library-course-meta">
                      <span>
                        {b.semesters_with_data || 0} terms · {b.materials_count || 0} files · {b.questions_count || 0} Q
                      </span>
                    </div>
                  </button>
                );
              })}
            </div>
          )}
        </section>
      ) : selectedBatch && selectedSemester === null && !selectedCourse ? (
        /* By Batch Level 2: Semesters with data only */
        <section>
          {!selectedBatch.is_virtual && semestersQuery.isPending ? (
            <Skeleton />
          ) : (selectedBatch.is_virtual ? virtualSemesters : semestersQuery.data || []).length === 0 ? (
            <Empty
              illustration={<FolderOpen size={32} />}
              title="No archived terms yet"
              body={
                canContribute
                  ? "Only semesters with uploaded files appear here. Click + Add to contribute study materials or Question Bank files."
                  : "Only semesters with uploaded files appear here. CRs, admins, and teachers can add materials."
              }
            />
          ) : (
            <SemesterFinderPanel
              subtitle={`Choose an available semester in ${deptCode} Batch ${selectedBatch.batch_number} to browse its courses.`}
              buttonLabel="Find All Files"
              accentColor="#2563EB"
              options={(selectedBatch.is_virtual ? virtualSemesters : semestersQuery.data || []).map(
                (s) => ({
                  semesterNumber: Number(s.semester_number),
                  coursesCount: Number(s.courses_count || 0),
                  filesCount: Number(s.materials_count || 0) + Number(s.questions_count || 0),
                }),
              )}
              onFind={(semesterNumber) =>
                pushArchiveState({
                  mode: "batches",
                  batch: selectedBatch,
                  semester: semesterNumber,
                  course: null,
                })
              }
            />
          )}
        </section>
      ) : selectedBatch && selectedSemester !== null && !selectedCourse ? (
        /* By Batch Level 3: Courses inside semester */
        <section>
          {!selectedBatch.is_virtual && coursesQuery.isPending ? (
            <Skeleton />
          ) : (selectedBatch.is_virtual ? virtualCourses : coursesQuery.data || []).length === 0 ? (
            <Empty
              title="No courses here yet"
              body={
                canContribute
                  ? "Click + Add to upload materials or questions for this term."
                  : "Materials and questions added by CRs, admins, and teachers will appear here."
              }
            />
          ) : (
            <div className="library-course-grid">
              {(selectedBatch.is_virtual ? virtualCourses : coursesQuery.data || []).map((c, idx) => {
                const accent = COURSE_ACCENTS[idx % COURSE_ACCENTS.length];
                return (
                  <button
                    key={c.course_code}
                    type="button"
                    className="library-course-card"
                    onClick={() => {
                      setCourseSection("materials");
                      setTypeFilter("all");
                      setYearFilter("");
                      pushArchiveState({
                        mode: "batches",
                        batch: selectedBatch,
                        semester: selectedSemester,
                        course: c,
                        crossBatch: false,
                      });
                    }}
                  >
                    <div className="library-course-card-top">
                      <span
                        className="library-course-icon"
                        style={{ background: accent.bg, color: accent.color }}
                      >
                        <BookOpen size={17} strokeWidth={2.1} />
                      </span>
                      <span
                        className="library-course-code"
                        style={{ color: accent.color, background: accent.bg }}
                      >
                        {c.course_code}
                      </span>
                      <ChevronRight size={16} className="library-course-chevron" />
                    </div>
                    <strong className="library-course-title">{c.course_title}</strong>
                    <div className="archive-card-badges">
                      {Number(c.questions_count) === 0 ? (
                        <span className="archive-completeness-pill warn">
                          Needs Question Bank
                        </span>
                      ) : (
                        <span className="archive-completeness-pill ok">
                          {c.questions_count} Q-Bank
                        </span>
                      )}
                    </div>
                    <div className="library-course-meta">
                      <span>
                        {c.materials_count} materials · {c.questions_count} questions
                      </span>
                    </div>
                  </button>
                );
              })}
            </div>
          )}
        </section>
      ) : (
        /* Course Detail */
        <section>
          {allFilesQuery.isPending ? (
            <Skeleton />
          ) : displayedFiles.length === 0 ? (
            <Empty
              title={
                typeFilter === "ct"
                  ? "No CT questions uploaded yet"
                  : typeFilter === "final"
                  ? "No semester final questions uploaded yet"
                  : typeFilter === "notes"
                  ? "No notes or PDFs yet"
                  : "No files uploaded yet"
              }
              body={
                typeFilter === "ct" || typeFilter === "final"
                  ? "Add Class Test or Semester Final questions for this course."
                  : "Lecture notes, slides, PDFs, reference books, and questions will appear here."
              }
            />
          ) : (
            renderFileRows(displayedFiles, courseIsCrossBatch)
          )}
        </section>
      )}

      {/* Upload / Add to Archive Modal */}
      {canContribute && addOpen && (
        <Modal title={`Add to ${archiveTitle}`} close={() => setAddOpen(false)}>
          <ArchiveUploadForm
            ctx={ctx}
            batches={batches}
            defaultBatchId={selectedBatch?.id || ctx.batch || batches[0]?.id || ""}
            defaultSemester={
              selectedSemester || Number(ctx.batchInfo?.active_semester_number) || 1
            }
            defaultCourseCode={selectedCourse?.course_code || ""}
            defaultCourseTitle={selectedCourse?.course_title || ""}
            defaultSemesterCourseId={selectedCourse?.semester_course_id || null}
            defaultCategory={
              mode === "questions" || courseSection === "questions" ? "questions" : "notes"
            }
            done={() => {
              setAddOpen(false);
              refreshArchive();
            }}
          />
        </Modal>
      )}

      {/* Edit Modal */}
      {editing && (
        <Modal title="Edit Archive Resource" close={() => setEditing(null)}>
          <ArchiveEditForm
            file={editing}
            done={() => {
              setEditing(null);
              refreshArchive();
            }}
          />
        </Modal>
      )}

      {/* Delete Confirm */}
      {deleting && (
        <Confirm
          title="Remove from archive?"
          body={`Remove "${deleting.title}" from the archive?`}
          close={() => setDeleting(null)}
          action={async () => {
            await rpc("delete_archive_file", { target_file: deleting.id });
            refreshArchive();
          }}
        />
      )}
    </div>
  );
}

function ArchiveUploadForm({
  ctx,
  batches,
  defaultBatchId,
  defaultSemester,
  defaultCourseCode,
  defaultCourseTitle,
  defaultSemesterCourseId,
  defaultCategory,
  done,
}: {
  ctx: Context;
  batches: Row[];
  defaultBatchId: string;
  defaultSemester: number;
  defaultCourseCode: string;
  defaultCourseTitle: string;
  defaultSemesterCourseId: string | null;
  defaultCategory: "notes" | "questions";
  done: () => void;
}) {
  const realBatchList = batches.filter((b) => !b.is_virtual);
  const initialChoice = batches.some((b) => b.id === defaultBatchId)
    ? defaultBatchId
    : ctx.batch || realBatchList[0]?.id || "";
  const [batchChoice, setBatchChoice] = useState(initialChoice);
  const [customBatchNum, setCustomBatchNum] = useState("");
  const [customBatchWarn, setCustomBatchWarn] = useState<string | null>(null);
  const selectedBatchObj = batches.find((b) => b.id === batchChoice);
  const isCombinedBatch = batchChoice === "combined";
  const isOtherBatch = batchChoice === "__other__";
  const isVirtualBatch = Boolean(selectedBatchObj?.is_virtual);
  const batchId =
    isCombinedBatch || isOtherBatch || isVirtualBatch
      ? ctx.batch || realBatchList[0]?.id || ""
      : batchChoice;
  const archiveBatchNumber = isOtherBatch
    ? Number(customBatchNum.trim()) || null
    : isVirtualBatch
      ? Number(selectedBatchObj?.batch_number) || null
      : null;
  const [semesterNumber, setSemesterNumber] = useState(defaultSemester);
  const [courseCode, setCourseCode] = useState(defaultCourseCode.toUpperCase());
  const [courseTitle, setCourseTitle] = useState(toTitleCase(defaultCourseTitle));
  const [semesterCourseId, setSemesterCourseId] = useState<string | null>(
    defaultSemesterCourseId,
  );
  const [category, setCategory] = useState<"notes" | "questions">(defaultCategory);
  const [questionType, setQuestionType] = useState<"" | "ct" | "final">("");
  const [examYear, setExamYear] = useState("");
  const [examYearActive, setExamYearActive] = useState(false);
  const [title, setTitle] = useState("");
  const [sourceType, setSourceType] = useState<"file" | "link">("file");
  const [file, setFile] = useState<File | null>(null);
  const [linkUrl, setLinkUrl] = useState("");
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);

  const courseOptionsQuery = useQuery({
    queryKey: [ctx.user, "archive-course-options", batchId, semesterNumber],
    enabled: Boolean(batchId && !isCombinedBatch && !isOtherBatch && !isVirtualBatch && semesterNumber),
    queryFn: () =>
      rpc<Row[]>("department_archive_course_options", {
        target_batch: batchId,
        target_semester_number: semesterNumber,
      }),
  });

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!batchId) return setErr("Please select a batch.");
    if (isOtherBatch && (!archiveBatchNumber || archiveBatchNumber < 1 || archiveBatchNumber > 99)) {
      return setErr("Please enter a valid batch number (1–99), e.g. 20 or 21.");
    }
    if (!courseCode.trim()) return setErr("Please enter a course code.");
    if (!title.trim()) return setErr("Please enter a resource title.");
    if (category === "questions" && !questionType) {
      return setErr("Please select a question type.");
    }
    if (sourceType === "file" && file && file.size < 1) {
      return setErr("Selected file is empty (0 bytes). Please choose a valid file.");
    }

    setBusy(true);
    setErr(null);
    try {
      if (sourceType === "link") {
        if (!/^https?:\/\//i.test(linkUrl.trim())) {
          throw new Error("Please enter a valid http:// or https:// link.");
        }
        await rpc("add_archive_link", {
          target_batch: batchId,
          target_semester_number: semesterNumber,
          target_course_code: courseCode.trim().toUpperCase(),
          target_course_title: courseTitle.trim() || courseCode.trim().toUpperCase(),
          target_title: title.trim(),
          target_link_url: linkUrl.trim(),
          target_category: category,
          target_question_type: category === "questions" ? questionType : null,
          target_exam_year: examYear.trim() || null,
          target_semester_course: isCombinedBatch || isOtherBatch || isVirtualBatch ? null : semesterCourseId,
          target_archive_batch_number: archiveBatchNumber,
        });
      } else {
        if (!file) throw new Error("Please choose a file to upload.");
        const start = await edge("upload-classmate-resource", {
          action: "start",
          is_archive: true,
          batch_id: batchId,
          semester_number: semesterNumber,
          archive_batch_number: archiveBatchNumber,
          semester_course_id: isCombinedBatch || isOtherBatch || isVirtualBatch ? null : semesterCourseId,
          archive_course_code: courseCode.trim().toUpperCase(),
          archive_course_title: courseTitle.trim() || courseCode.trim().toUpperCase(),
          title: title.trim(),
          category,
          question_type: category === "questions" ? questionType : null,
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
      setErr(error instanceof Error ? error.message : "Could not save resource.");
    } finally {
      setBusy(false);
    }
  };

  return (
    <form className="upcoming-form" onSubmit={handleSubmit}>
      {err && (
        <div
          style={{
            padding: "10px 12px",
            borderRadius: "10px",
            background: "rgba(239, 68, 68, 0.1)",
            color: "#dc2626",
            fontSize: "0.84rem",
          }}
        >
          {err}
        </div>
      )}

      <div className="upcoming-form-row">
        <div className="upcoming-form-group">
          <label>Batch</label>
          <select
            value={batchChoice}
            onChange={(e) => {
              const nextVal = e.target.value;
              setBatchChoice(nextVal);
              if (nextVal === "combined" || nextVal === "__other__" || nextVal.startsWith("virtual:")) {
                setSemesterCourseId(null);
              }
            }}
            required
          >
            <option value="combined">All batches (Combined)</option>
            {batches.map((b) => (
              <option key={b.id} value={b.id}>
                {String(b.department_code || "").toUpperCase()} Batch {b.batch_number}
              </option>
            ))}
            <option value="__other__">Other batch</option>
          </select>
          {isOtherBatch && (
            <>
              <input
                type="text"
                inputMode="numeric"
                value={customBatchNum}
                onChange={(e) => {
                  const raw = e.target.value;
                  const digitsOnly = raw.replace(/\D/g, "").slice(0, 2);
                  if (raw !== digitsOnly && /\D/.test(raw)) {
                    setCustomBatchWarn("Use only the batch number (e.g. 21 — not CSE-21 or Batch 21).");
                  } else {
                    setCustomBatchWarn(null);
                  }
                  setCustomBatchNum(digitsOnly);
                }}
                placeholder="Enter batch number (e.g. 20, 21)"
                style={{ marginTop: "8px" }}
                required
              />
              {customBatchWarn && (
                <small style={{ color: "#d97706", fontSize: "0.75rem", marginTop: "4px", display: "block" }}>
                  {customBatchWarn}
                </small>
              )}
            </>
          )}
        </div>
        <div className="upcoming-form-group">
          <label>Year</label>
          <select
            value={toYearSemester(semesterNumber).year}
            onChange={(e) => {
              const cur = toYearSemester(semesterNumber);
              setSemesterNumber(toSemesterNumber(Number(e.target.value), cur.semester));
              setSemesterCourseId(null);
            }}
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
            const active = cur.semester === s;
            return (
              <button
                key={s}
                type="button"
                className={`library-segment-btn ${active ? "active" : ""}`}
                style={{ flex: 1, justifyContent: "center" }}
                onClick={() => {
                  setSemesterNumber(toSemesterNumber(cur.year, s));
                  setSemesterCourseId(null);
                }}
              >
                {s === 1 ? "1st Semester" : "2nd Semester"}
              </button>
            );
          })}
        </div>
      </div>

      {!isCombinedBatch && !isOtherBatch && !isVirtualBatch && (courseOptionsQuery.data || []).length > 0 && (
        <div className="upcoming-form-group">
          <label>Pick existing course (optional)</label>
          <select
            value={
              (courseOptionsQuery.data || [])
                .map((o) => `${o.semester_course_id || ""}|${o.course_code || ""}|${o.course_title || ""}`)
                .find((k) => {
                  const [id, code, title] = k.split("|");
                  if (semesterCourseId && id === String(semesterCourseId)) return true;
                  return (
                    !semesterCourseId &&
                    code.toUpperCase() === courseCode.trim().toUpperCase() &&
                    title.toLowerCase() === courseTitle.trim().toLowerCase()
                  );
                }) || ""
            }
            onChange={(e) => {
              const found = (courseOptionsQuery.data || []).find(
                (o) =>
                  `${o.semester_course_id || ""}|${o.course_code || ""}|${o.course_title || ""}` ===
                  e.target.value,
              );
              if (found) {
                setSemesterCourseId(found.semester_course_id || null);
                setCourseCode(found.course_code || "");
                setCourseTitle(found.course_title || "");
              } else {
                setSemesterCourseId(null);
              }
            }}
          >
            <option value="">-- Type custom course below --</option>
            {(courseOptionsQuery.data || []).map((o) => {
              const optKey = `${o.semester_course_id || ""}|${o.course_code || ""}|${o.course_title || ""}`;
              return (
                <option key={optKey} value={optKey}>
                  {o.course_code} · {o.course_title}
                  {o.is_optional ? " (Optional)" : ""}
                </option>
              );
            })}
          </select>
        </div>
      )}

      <div className="upcoming-form-row">
        <div className="upcoming-form-group">
          <label>Course code</label>
          <input
            value={courseCode}
            onChange={(e) => {
              setCourseCode(e.target.value.toUpperCase());
              setSemesterCourseId(null);
            }}
            placeholder="e.g. CSE2101"
            style={{ textTransform: "uppercase" }}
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

      <div className="upcoming-form-group">
        <label>Section</label>
        <div className="library-segmented" style={{ width: "100%" }}>
          <button
            type="button"
            className={`library-segment-btn ${category === "notes" ? "active" : ""}`}
            style={{ flex: 1, justifyContent: "center" }}
            onClick={() => setCategory("notes")}
          >
            Study Material
          </button>
          <button
            type="button"
            className={`library-segment-btn ${category === "questions" ? "active" : ""}`}
            style={{ flex: 1, justifyContent: "center" }}
            onClick={() => setCategory("questions")}
          >
            Question Bank
          </button>
        </div>
      </div>

      {category === "questions" && (
        <div className="upcoming-form-row">
          <div className="upcoming-form-group">
            <label>Question type</label>
            <select
              value={questionType}
              onChange={(e) => setQuestionType(e.target.value as "" | "ct" | "final")}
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
      )}

      <div className="upcoming-form-group">
        <label>Title</label>
        <input
          value={title}
          onChange={(e) => setTitle(e.target.value)}
          placeholder={
            category === "questions"
              ? "e.g. CSE2101 Semester Final 2025"
              : "e.g. Lecture 3 Slides / Reference Book"
          }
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
            <Link2 size={14} /> Google Drive / Link
          </button>
        </div>
      </div>

      {sourceType === "file" ? (
        <div className="upcoming-form-group">
          <input
            type="file"
            onChange={(e) => setFile(e.target.files?.[0] || null)}
            required
          />
        </div>
      ) : (
        <div className="upcoming-form-group">
          <input
            type="url"
            value={linkUrl}
            onChange={(e) => setLinkUrl(e.target.value)}
            placeholder="https://drive.google.com/..."
            required
          />
        </div>
      )}

      <button type="submit" className="primary" disabled={busy} style={{ width: "100%" }}>
        {busy ? "Uploading…" : "Save to Archive"}
      </button>
    </form>
  );
}

function ArchiveEditForm({ file, done }: { file: Row; done: () => void }) {
  const [title, setTitle] = useState(String(file.title || ""));
  const [category, setCategory] = useState<"notes" | "questions">(
    file.category === "questions" ? "questions" : "notes",
  );
  const [questionType, setQuestionType] = useState<"" | "ct" | "final">(
    file.question_type === "ct" ? "ct" : file.question_type === "final" ? "final" : "",
  );
  const [examYear, setExamYear] = useState(String(file.exam_year || ""));
  const [examYearActive, setExamYearActive] = useState(false);
  const [linkUrl, setLinkUrl] = useState(String(file.link_url || ""));
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);

  const handleSave = async (e: React.FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setErr(null);
    try {
      await rpc("update_archive_file", {
        target_file: file.id,
        target_title: title.trim(),
        target_category: category,
        target_question_type: category === "questions" ? questionType : null,
        target_exam_year: examYear.trim() || null,
        target_link_url: file.link_url ? linkUrl.trim() : null,
      });
      done();
    } catch (error) {
      setErr(error instanceof Error ? error.message : "Could not update file.");
    } finally {
      setBusy(false);
    }
  };

  return (
    <form className="upcoming-form" onSubmit={handleSave}>
      {err && <div style={{ color: "#dc2626", fontSize: "0.84rem" }}>{err}</div>}
      <div className="upcoming-form-group">
        <label>Title</label>
        <input value={title} onChange={(e) => setTitle(e.target.value)} required />
      </div>
      <div className="upcoming-form-row">
        <div className="upcoming-form-group">
          <label>Section</label>
          <select
            value={category}
            onChange={(e) => setCategory(e.target.value as "notes" | "questions")}
          >
            <option value="notes">Study Material</option>
            <option value="questions">Question Bank</option>
          </select>
        </div>
        {category === "questions" && (
          <div className="upcoming-form-group">
            <label>Question type</label>
            <select
              value={questionType}
              onChange={(e) => setQuestionType(e.target.value as "" | "ct" | "final")}
              required
            >
              <option value="">Select Question Type</option>
              <option value="final">Semester Final</option>
              <option value="ct">Class Test (CT)</option>
            </select>
          </div>
        )}
      </div>
      {category === "questions" && (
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
      )}
      {file.link_url && (
        <div className="upcoming-form-group">
          <label>Link URL</label>
          <input
            type="url"
            value={linkUrl}
            onChange={(e) => setLinkUrl(e.target.value)}
            required
          />
        </div>
      )}
      <button type="submit" className="primary" disabled={busy} style={{ width: "100%" }}>
        {busy ? "Saving…" : "Save changes"}
      </button>
    </form>
  );
}
