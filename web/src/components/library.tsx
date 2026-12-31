"use client";
import { useState, useEffect } from "react";
import {
  useInfiniteQuery,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";
import {
  Search,
  Plus,
  FileText,
  ChevronRight,
  Upload,
  MoreVertical,
  Trash2,
  BookOpen,
  ArrowLeft,
  Presentation,
  HelpCircle,
  GraduationCap,
  ExternalLink,
  Link2,
  Radio,
  CheckCircle2,
  XCircle,
  Clock,
  X,
  AlertCircle,
  AlertTriangle,
  Menu,
  Download,
  LoaderCircle,
} from "lucide-react";
import {
  rpc,
  supabase,
  edge,
  openFile,
  downloadFile,
  isGoogleDriveFolderUrl,
  uploadFile,
  type Row,
} from "@/lib/api";
import { trackEvent } from "@/lib/analytics";
import { type R2StorageStats, formatBytes } from "./r2-storage-modal";
import type { Context } from "./app";
import { Confirm, Empty, ErrorBox, Form, Modal, Skeleton } from "./ui";

function GoogleDriveIcon({ size = 18 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 87.3 78" fill="none" style={{ display: "inline-block", verticalAlign: "middle" }}>
      <path d="m6.6 66.85 3.85 6.65c.8 1.4 1.95 2.5 3.3 3.3l13.75-23.8H0c0 1.55.4 3.1 1.2 4.5z" fill="#0066DA" />
      <path d="m43.65 25-13.75-23.8c-1.35.8-2.5 1.9-3.3 3.3l-25.4 44c-.8 1.4-1.2 2.95-1.2 4.5h27.5z" fill="#00AC47" />
      <path d="m73.55 76.8c1.35-.8 2.5-1.9 3.3-3.3l1.6-2.75 7.65-13.25c.8-1.4 1.2-2.95 1.2-4.5H59.8l6.1 10.55z" fill="#EA4335" />
      <path d="m43.65 25 13.75-23.8c-1.35-.8-2.9-1.2-4.5-1.2h-18.5c-1.6 0-3.15.45-4.5 1.2z" fill="#00832D" />
      <path d="m59.8 53H27.5L13.75 76.8c1.35.8 2.9 1.2 4.5 1.2h50.8c1.6 0 3.15-.4 4.5-1.2z" fill="#2684FC" />
      <path d="m73.4 26.5-12.7-22c-.8-1.4-1.95-2.5-3.3-3.3L43.65 25l16.15 28h27.5c0-1.55-.4-3.1-1.2-4.5z" fill="#FFBA00" />
    </svg>
  );
}

export function Library({ ctx }: { ctx: Context }) {
  const [type, setType] = useState("theory"),
    [search, setSearch] = useState(""),
    [searchOpen, setSearchOpen] = useState(false),
    [course, setCourse] = useState(""),
    [upload, setUpload] = useState(false),
    [allFiles, setAllFiles] = useState(false),
    [editing, setEditing] = useState<Row | null>(null),
    [deleting, setDeleting] = useState<Row | null>(null),
    [downloadingId, setDownloadingId] = useState<string | null>(null),
    [error, setError] = useState<unknown>(null);
  const qc = useQueryClient();

  const lockedTeacherCourseId =
    ctx.profile.role === "teacher" ? ctx.selectedCourse?.offering_id || "" : "";

  useEffect(() => {
    if (lockedTeacherCourseId) {
      setCourse(lockedTeacherCourseId);
      return;
    }
    const restore = () => {
      const match = location.hash.match(/^#(?:courses|library)\/course\/([0-9a-f-]{36})$/i);
      setCourse(match && ctx.courses.some(c => c.offering_id === match[1]) ? match[1] : "");
    };
    restore();
    window.addEventListener("hashchange", restore);
    window.addEventListener("popstate", restore);
    return () => { window.removeEventListener("hashchange", restore); window.removeEventListener("popstate", restore); };
  }, [ctx.batch, ctx.courses, lockedTeacherCourseId]);
  const selectedCourse = ctx.courses.find(c => c.offering_id === course);
  function openCourse(id: string) {
    setSearch(""); setCourse(id);
    history.pushState({classmateCourse:true}, "", `#courses/course/${id}`);
  }
  function closeCourse() {
    if (lockedTeacherCourseId) return;
    if (history.state?.classmateCourse) history.back();
    else { history.replaceState(null, "", "#courses"); setCourse(""); }
  }
  const permissions = useQuery({
    queryKey: [
      ctx.user,
      ctx.batch,
      "file-permissions",
      ctx.courses.map((c) => c.offering_id).join(","),
    ],
    queryFn: async () => {
      const general = await rpc<boolean>("can_post", {
        target_batch: ctx.batch,
        target_course: null,
      });
      return {
        general,
        courses: Object.fromEntries(
          await Promise.all(
            ctx.courses.map(
              async (c) =>
                [
                  c.offering_id,
                  await rpc<boolean>("can_post", {
                    target_batch: ctx.batch,
                    target_course: c.offering_id,
                  }),
                ] as const,
            ),
          ),
        ),
      };
    },
  });
  const activeSemesterNumber = Number(ctx.batchInfo?.active_semester_number) || 0;
  const activeCourseIds = new Set(
    (ctx.courses || []).map((c) => String(c.offering_id || "")).filter(Boolean),
  );
  const files = useInfiniteQuery({
    queryKey: [ctx.user, ctx.batch, "files", course, search, activeSemesterNumber],
    initialPageParam: 0,
    queryFn: async ({ pageParam }) => {
      let q = supabase()
        .schema("classmate")
        .from("file_metadata")
        .select(
          "id,title,category,semester_course_id,semester_number,archive_batch_number,size_bytes,mime_type,uploaded_by,created_at,link_url,file_type",
        )
        .eq("batch_id", ctx.batch)
        .eq("status", "active")
        .order("created_at", { ascending: false })
        .order("id")
        .range(pageParam, pageParam + 49);
      if (course) q = q.eq("semester_course_id", course);
      if (search.trim())
        q = q.ilike("title", `%${search.replace(/[%_]/g, "")}%`);
      const { data, error } = await q;
      if (error) throw error;
      return data || [];
    },
    getNextPageParam: (last, pages) =>
      last.length === 50 ? pages.length * 50 : undefined,
  });
  const entries = (files.data?.pages.flat() || []).filter((f: Row) => {
    // Exclude non-ClassMate external-batch archive uploads
    if (f.archive_batch_number != null) return false;
    // Keep Question Bank items strictly in Question Bank (and CSE Archive)
    if (f.category === "questions") return false;
    // If linked to a course offering, it must belong to the active semester's courses
    if (f.semester_course_id) {
      if (activeCourseIds.size > 0 && !activeCourseIds.has(String(f.semester_course_id))) {
        return false;
      }
      return true;
    }
    // Otherwise, if tagged with a semester number, require it to match the active semester
    if (f.semester_number != null && activeSemesterNumber > 0) {
      return Number(f.semester_number) === activeSemesterNumber;
    }
    return true;
  });
  const refresh = () =>
    qc.invalidateQueries({ queryKey: [ctx.user, ctx.batch] });

  const isDriveLink = (url?: string, f?: Row) =>
    Boolean(
      (url && (/drive\.google\.com/i.test(url) || /docs\.google\.com/i.test(url) || /google\.com\/drive/i.test(url) || /drive\.link/i.test(url))) ||
      f?.provider === "drive"
    );

  const isExternal = (f: Row) =>
    Boolean(f.link_url || f.file_type === "link");

  const renderFiles = (items: Row[]) =>
    items.map((f) => {
      const external = isExternal(f);
      const isDrive = isDriveLink(f.link_url, f);
      const isDriveFolder = isDrive && isGoogleDriveFolderUrl(f.link_url);
      const fileIconClass = isDrive
        ? "file-icon-drive"
        : external
        ? "file-icon-link"
        : "";

      const fileIconNode = isDrive ? (
        <GoogleDriveIcon size={20} />
      ) : external ? (
        <ExternalLink size={20} />
      ) : (
        <FileText size={20} />
      );

      const handleOpen = () => {
        trackEvent("resource_open", {
          resource_id: f.id,
          title: f.title,
          type: external ? (isDrive ? "gdrive" : "external_link") : "file",
          course_id: f.course_id,
        });
        openFile(f).catch(setError);
      };

      const handleDownload = async () => {
        if (isDriveFolder) {
          handleOpen();
          return;
        }
        setDownloadingId(f.id);
        setError(null);
        try {
          trackEvent("resource_download", {
            resource_id: f.id,
            title: f.title,
            type: external ? (isDrive ? "gdrive" : "external_link") : "file",
            course_id: f.course_id,
          });
          await downloadFile(f);
        } catch (err) {
          setError(err);
        } finally {
          setDownloadingId((curr) => (curr === f.id ? null : curr));
        }
      };

      const canEdit =
        ctx.owner || (ctx.profile.is_cr && ctx.profile.cr_batch_id === ctx.batch);
      const canDelete =
        !ctx.owner &&
        !ctx.profile.is_cr &&
        (permissions.data?.courses[f.semester_course_id] ||
          (!f.semester_course_id && permissions.data?.general));

      return (
        <div className={`card file-row ${external ? "file-row-link" : ""}`} key={f.id}>
          <button
            type="button"
            className="file-open"
            onClick={handleOpen}
          >
            <span className={`file-icon ${fileIconClass}`}>
              {fileIconNode}
            </span>
            <span>
              <strong className="file-title-row">
                {f.title}
                {isDrive && (
                  <span className="drive-badge">
                    {isDriveFolder ? "Drive Folder" : "Drive"}
                  </span>
                )}
                {external && !isDrive && (
                  <span className="drive-badge external-badge">Link</span>
                )}
              </strong>
              <small>
                {external
                  ? isDrive
                    ? isDriveFolder
                      ? "Google Drive folder"
                      : "Google Drive file"
                    : "External link"
                  : `${Math.ceil(f.size_bytes / 1024)} KB`}
              </small>
            </span>
          </button>
          <div className="file-row-actions">
            <button
              type="button"
              className="file-action-btn open"
              onClick={handleOpen}
              aria-label={`Open ${f.title}`}
            >
              <ExternalLink size={15} strokeWidth={2.2} />
              <span>Open</span>
            </button>
            {!isDriveFolder && (
              <button
                type="button"
                className="file-action-btn download"
                onClick={handleDownload}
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
            {canEdit && (
              <button
                type="button"
                className="icon"
                aria-label="Edit file"
                onClick={() => setEditing(f)}
              >
                <MoreVertical size={19} />
              </button>
            )}
            {canDelete && (
              <button
                type="button"
                className="icon danger"
                aria-label="Delete file"
                onClick={() => setDeleting(f)}
              >
                <Trash2 size={18} />
              </button>
            )}
          </div>
        </div>
      );
    });
  const courseFileCounts = new Map<string, number>();
  if (!course) {
    for (const f of entries) {
      if (f.semester_course_id) {
        courseFileCounts.set(
          f.semester_course_id,
          (courseFileCounts.get(f.semester_course_id) || 0) + 1,
        );
      }
    }
  }
  const theoryCount = ctx.courses.filter(
    (c) => c.course_type !== "lab" && c.course_type !== "practical",
  ).length;
  const labCount = ctx.courses.length - theoryCount;
  const filteredCourses = ctx.courses
    .filter((c) => {
      const isLabOrPractical =
        c.course_type === "lab" || c.course_type === "practical";
      const matchesType = type === "lab" ? isLabOrPractical : !isLabOrPractical;
      const q = search.trim().toLowerCase();
      const matchesSearch =
        !q ||
        (c.course_title && c.course_title.toLowerCase().includes(q)) ||
        (c.course_code && c.course_code.toLowerCase().includes(q));
      return matchesType && matchesSearch;
    })
    .sort((a, b) => {
      const ca = String(a.course_code || "").trim().toUpperCase();
      const cb = String(b.course_code || "").trim().toUpperCase();
      const aCse = ca.startsWith("CSE") ? 0 : 1;
      const bCse = cb.startsWith("CSE") ? 0 : 1;
      if (aCse !== bCse) return aCse - bCse;
      return ca.localeCompare(cb, undefined, { numeric: true, sensitivity: "base" });
    });
  const COURSE_ACCENTS = [
    { color: "var(--muted)", bg: "var(--soft)" },
  ];

  return (
    <div
      className={`library-screen ${selectedCourse ? "course-files-page" : ""}`}
    >
      <header className="library-header">
        <div className="library-header-left">
          {ctx.openDrawer && !selectedCourse && (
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
            {selectedCourse && !lockedTeacherCourseId ? (
              <button className="library-back-pill" onClick={closeCourse}>
                <ArrowLeft size={14} /> Back to Course Materials
              </button>
            ) : lockedTeacherCourseId && ctx.selectedCourse ? (
              <span className="library-course-eyebrow">
                {ctx.selectedCourse.course_code} · {ctx.selectedCourse.batch_label}
              </span>
            ) : null}
            <h1>
              {lockedTeacherCourseId ? (
                "Materials"
              ) : selectedCourse?.course_title ? (
                selectedCourse.course_title
              ) : ctx.profile.role === "teacher" ? (
                "Materials"
              ) : (
                <>
                  <span className="lib-title-desktop">Course Materials</span>
                  <span className="lib-title-mobile">Materials</span>
                </>
              )}
            </h1>
            <p>
              {lockedTeacherCourseId && ctx.selectedCourse ? (
                <span>{ctx.selectedCourse.course_title} · </span>
              ) : selectedCourse ? (
                <span>{selectedCourse.course_code} · </span>
              ) : (
                <span>
                  {ctx.courses.length}{" "}
                  {ctx.courses.length === 1 ? "course" : "courses"} ·{" "}
                </span>
              )}
              {entries.length}
              {files.hasNextPage ? "+" : ""}{" "}
              {entries.length === 1 ? "file" : "files"}
            </p>
          </div>
        </div>
        <div className="library-heading-actions">
          <button
            type="button"
            className="icon library-search-toggle"
            aria-label="Search courses and files"
            aria-expanded={searchOpen}
            onClick={() => setSearchOpen(!searchOpen)}
          >
            <Search size={19} />
          </button>
          {(permissions.data?.general ||
            Object.values(permissions.data?.courses || {}).some(Boolean)) && (
            <button
              className="library-add-btn"
              onClick={() => setUpload(true)}
            >
              <Plus size={16} strokeWidth={2.5} />
              <span>Add file</span>
            </button>
          )}
        </div>
      </header>
      <label className={`search library-search-bar ${searchOpen || search ? "open" : ""}`}>
        <Search size={16} />
        <input
          value={search}
          maxLength={100}
          aria-label="Search courses and files"
          placeholder="Search courses or files…"
          onChange={(e) => setSearch(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === "Escape") {
              setSearch("");
              setSearchOpen(false);
            }
          }}
        />
        {search ? (
          <button
            type="button"
            className="cm-search-clear-chip"
            aria-label="Clear search"
            onClick={(e) => {
              e.preventDefault();
              setSearch("");
            }}
          >
            <X size={14} />
          </button>
        ) : null}
      </label>

      {!selectedCourse && (
        <section className="library-courses">
          {/* Mobile-only 2-column quick access cards (exact Android parity) */}
          <div className="cm-mobile-only cm-mobile-quick-row">
            <button
              type="button"
              className="cm-quick-card qb"
              onClick={() => {
                location.hash = "#question-bank";
              }}
            >
              <span className="cm-quick-icon qb">
                <HelpCircle size={17} />
              </span>
              <span className="cm-quick-text">
                <strong>Question Bank</strong>
                <small>CT &amp; Final papers</small>
              </span>
            </button>
            <button
              type="button"
              className="cm-quick-card archive"
              onClick={() => {
                location.hash = "#archive";
              }}
            >
              <span className="cm-quick-icon archive">
                <GraduationCap size={17} />
              </span>
              <span className="cm-quick-text">
                <strong>CSE Archive</strong>
                <small>By batch &amp; notes</small>
              </span>
            </button>
          </div>

          <div className="library-courses-toolbar">
            <span className="library-section-eyebrow">Courses</span>
            <div className="library-segmented" role="tablist" aria-label="Course type">
              <button
                type="button"
                role="tab"
                aria-selected={type === "theory"}
                className={`library-segment-btn ${type === "theory" ? "active" : ""}`}
                onClick={() => {
                  setType("theory");
                  setCourse("");
                }}
              >
                <span>Theory</span>
                <span className="library-segment-count">{theoryCount}</span>
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={type === "lab"}
                className={`library-segment-btn ${type === "lab" ? "active" : ""}`}
                onClick={() => {
                  setType("lab");
                  setCourse("");
                }}
              >
                <span>Lab</span>
                <span className="library-segment-count">{labCount}</span>
              </button>
            </div>
          </div>
          {filteredCourses.length === 0 ? (
            <div className="card" style={{ padding: "20px", textAlign: "center", color: "var(--muted)", fontSize: "13.5px" }}>
              No {type === "lab" ? "lab" : "theory"} courses match your search.
            </div>
          ) : (
            <div className="library-course-grid">
              {filteredCourses.map((c, idx) => {
                const accent = COURSE_ACCENTS[idx % COURSE_ACCENTS.length];
                const fileCount = courseFileCounts.get(c.offering_id) || 0;
                return (
                  <button
                    className={`library-course-card ${course === c.offering_id ? "active" : ""}`}
                    data-course-type={type}
                    key={c.offering_id}
                    onClick={() => openCourse(c.offering_id)}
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
                    <strong className="library-course-title">
                      {c.course_title}
                    </strong>
                    <div className="library-course-meta">
                      <span>
                        {fileCount > 0
                          ? `${fileCount} ${fileCount === 1 ? "file" : "files"}`
                          : "Open folder"}
                      </span>
                    </div>
                  </button>
                );
              })}
            </div>
          )}
        </section>
      )}
      <section className="library-files">
        <div className="library-files-header">
          <span className="library-section-eyebrow">
            {course ? "Course files" : "Recently shared"}
          </span>
          {!course && (
            <button className="library-all-files-btn" onClick={() => setAllFiles(true)}>
              All files <ChevronRight size={14} />
            </button>
          )}
        </div>
        <ErrorBox error={error || files.error} retry={() => files.refetch()} />
        {files.isPending ? (
          <Skeleton />
        ) : !entries.length ? (
          <Empty
            title="No files here yet"
            body="Shared resources will appear as they are uploaded."
          />
        ) : (
          <div className="file-list">
            {renderFiles(
              course ? entries : entries.slice(0, 3),
            )}
          </div>
        )}
        {files.hasNextPage && (
          <button
            disabled={files.isFetching}
            onClick={() => files.fetchNextPage()}
          >
            Load more files
          </button>
        )}
        {selectedCourse && !lockedTeacherCourseId && ctx.profile.role !== "teacher" && (
          <button
            type="button"
            className="qb-shortcut-card"
            onClick={() => {
              try {
                sessionStorage.setItem("cm_qb_course", String(selectedCourse.course_code || ""));
              } catch {
                // ignore storage errors
              }
              ctx.onNavigateTab?.("question-bank");
            }}
          >
            <span className="qb-shortcut-icon">
              <HelpCircle size={18} strokeWidth={2} />
            </span>
            <span className="qb-shortcut-body">
              <strong>Need previous-year questions for {selectedCourse.course_code}?</strong>
              <small>Open Class Test &amp; Semester Final questions in Question Bank</small>
            </span>
            <ChevronRight size={16} className="qb-shortcut-chevron" />
          </button>
        )}
      </section>
      {allFiles && (
        <Modal title="Shared files" close={() => setAllFiles(false)}>
          <div className="file-list">{renderFiles(entries)}</div>
          {files.hasNextPage && (
            <button
              onClick={() => files.fetchNextPage()}
              disabled={files.isFetching}
            >
              Load more files
            </button>
          )}
        </Modal>
      )}
      {upload && (
        <Modal title="Course File" close={() => setUpload(false)}>
          <UploadForm
            ctx={ctx}
            permissions={permissions.data}
            defaultCourse={course || undefined}
            done={async () => {
              await refresh();
              setUpload(false);
            }}
          />
        </Modal>
      )}
      {editing && (
        <Modal title="Edit Course File" close={() => setEditing(null)}>
          <Form
            fields={[
              {
                name: "target_title",
                label: "Resource title",
                required: true,
                value: editing.title,
              },
              ...(editing.link_url || editing.file_type === "link"
                ? [
                    {
                      name: "target_link_url",
                      label: "Google Drive or Resource link",
                      required: true,
                      value: editing.link_url || "",
                    },
                  ]
                : []),
              {
                name: "target_course",
                label: "Subject",
                value:
                  editing.semester_course_id || ctx.courses[0]?.offering_id,
                required: true,
                options: ctx.courses.map((c) => ({
                  value: c.offering_id,
                  label: c.course_title,
                })),
              },
            ]}
            submit={async (d) => {
              let cleanUrl = d.target_link_url?.trim() || null;
              if (cleanUrl && !/^https?:\/\//i.test(cleanUrl)) {
                cleanUrl = `https://${cleanUrl}`;
              }
              await rpc("edit_resource_metadata", {
                target_resource: editing.id,
                target_title: d.target_title,
                target_category: editing.category || "notes",
                target_course: d.target_course || null,
                target_link_url: cleanUrl,
              });
              await refresh();
              setEditing(null);
            }}
          />
          <button
            className="text-button danger"
            onClick={() => {
              setDeleting(editing);
              setEditing(null);
            }}
          >
            Delete permanently
          </button>
        </Modal>
      )}
      {deleting && (
        <Confirm
          title="Permanently delete file?"
          body="The file and its academic entry will no longer be available."
          close={() => setDeleting(null)}
          action={async () => {
            if (deleting.link_url || deleting.file_type === "link") {
              await rpc("delete_library_resource", {
                target_resource: deleting.id,
              });
            } else {
              try {
                await edge("upload-classmate-resource", {
                  action: "delete",
                  resource_id: deleting.id,
                });
              } catch {
                await rpc("delete_library_resource", {
                  target_resource: deleting.id,
                });
              }
            }
            await refresh();
          }}
        />
      )}
    </div>
  );
}

interface UploadDraftFile {
  id: string;
  file: File;
  title: string;
}

function UploadForm({
  ctx,
  permissions,
  defaultCourse,
  done,
}: {
  ctx: Context;
  permissions?: Row;
  defaultCourse?: string;
  done: () => Promise<void>;
}) {
  const [tab, setTab] = useState<"file" | "link">("file");
  const [files, setFiles] = useState<UploadDraftFile[]>([]);
  const [selectedCourse, setSelectedCourse] = useState<string>(
    defaultCourse ||
      ctx.courses.find((c) => permissions?.courses[c.offering_id])?.offering_id ||
      ""
  );
  const [uploadProgress, setUploadProgress] = useState<{ current: number; total: number; title: string } | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const storageQuery = useQuery({
    queryKey: ["r2-storage-stats"],
    queryFn: () => rpc<R2StorageStats>("get_r2_storage_stats"),
    staleTime: 30_000,
  });
  const isStorageExceeded = storageQuery.data?.status === "exceeded";
  const isStorageWarning = storageQuery.data?.status === "warning";

  const totalBytes = files.reduce((acc, f) => acc + f.file.size, 0);

  const handleFilesAdded = (fileList: FileList | null) => {
    if (!fileList || fileList.length === 0) return;
    setErrorMsg(null);
    const added: UploadDraftFile[] = Array.from(fileList).map((f) => {
      const clean = f.name.replace(/\.[^/.]+$/, "").replace(/[_-]/g, " ").trim();
      return {
        id: `${f.name}-${f.size}-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
        file: f,
        title: clean || f.name,
      };
    });
    setFiles((prev) => [...prev, ...added]);
  };

  const removeFile = (id: string) => {
    setFiles((prev) => prev.filter((item) => item.id !== id));
  };

  const updateTitle = (id: string, newTitle: string) => {
    setFiles((prev) =>
      prev.map((item) => (item.id === id ? { ...item, title: newTitle } : item))
    );
  };

  const handleMultiUpload = async (e: React.FormEvent) => {
    e.preventDefault();
    if (isSubmitting) return;
    if (files.length === 0) {
      setErrorMsg("Please select at least one file to upload.");
      return;
    }
    if (!permissions?.general && !selectedCourse) {
      setErrorMsg("Please select a subject.");
      return;
    }
    for (const f of files) {
      if (!f.title.trim()) {
        setErrorMsg(`Please provide a title for "${f.file.name}".`);
        return;
      }
      if (f.file.size < 1 || f.file.size > 500_000_000) {
        setErrorMsg(`File "${f.file.name}" exceeds the 500 MB limit.`);
        return;
      }
    }
    if (isStorageExceeded) {
      setErrorMsg("Storage quota exceeded (9.9 GB limit). Please share via Drive Link.");
      return;
    }
    if (storageQuery.data && (storageQuery.data.total_bytes + totalBytes > 10_630_044_057)) {
      setErrorMsg(`These files (${formatBytes(totalBytes)}) exceed the remaining 9.9 GB storage quota.`);
      return;
    }

    setIsSubmitting(true);
    setErrorMsg(null);
    try {
      for (let i = 0; i < files.length; i++) {
        const item = files[i];
        setUploadProgress({ current: i + 1, total: files.length, title: item.title });
        await uploadFile(item.file, {
          batch_id: ctx.batch,
          semester_course_id: selectedCourse || null,
          title: item.title.trim(),
          category: "notes",
        });
      }
      await done();
    } catch (err: any) {
      setErrorMsg(err?.message || "Failed to upload files.");
    } finally {
      setIsSubmitting(false);
      setUploadProgress(null);
    }
  };

  return (
    <div className="upload-form-wrapper">
      <div className="segment upload-mode-toggle" style={{ marginBottom: "1rem" }}>
        <button
          type="button"
          className={tab === "file" ? "selected" : ""}
          onClick={() => setTab("file")}
        >
          <Upload size={14} style={{ marginRight: "6px" }} />
          Upload Files
        </button>
        <button
          type="button"
          className={tab === "link" ? "selected" : ""}
          onClick={() => setTab("link")}
        >
          <ExternalLink size={14} style={{ marginRight: "6px" }} />
          Drive Link
        </button>
      </div>

      {tab === "file" && isStorageExceeded ? (
        <div style={{ padding: "1.25rem", background: "rgba(239, 68, 68, 0.1)", border: "1px solid #ef4444", borderRadius: "12px", textAlign: "center", marginBottom: "1rem" }}>
          <AlertCircle size={28} style={{ color: "#ef4444", margin: "0 auto 8px" }} />
          <div style={{ fontWeight: 700, color: "var(--text)", marginBottom: "4px" }}>
            Storage Quota Exceeded (9.9 GB Limit)
          </div>
          <div style={{ fontSize: "12.5px", color: "var(--muted)", lineHeight: 1.5 }}>
            Cloudflare R2 free tier storage is at capacity. Direct file uploads are paused.
            You can still share resources without limits using <strong>Drive Link</strong>!
          </div>
          <button
            type="button"
            className="primary"
            style={{ marginTop: "12px", width: "100%" }}
            onClick={() => setTab("link")}
          >
            Switch to Drive Link
          </button>
        </div>
      ) : tab === "file" ? (
        <div>
          {isStorageWarning && storageQuery.data && (
            <div style={{ padding: "0.6rem 0.85rem", background: "rgba(245, 158, 11, 0.1)", border: "1px solid #f59e0b", borderRadius: "8px", fontSize: "11.5px", color: "var(--text)", marginBottom: "0.75rem", display: "flex", alignItems: "center", gap: "6px" }}>
              <AlertTriangle size={14} style={{ color: "#f59e0b", flexShrink: 0 }} />
              <span>Storage notice: Cloudflare R2 is at <strong>{(storageQuery.data.total_bytes / (1024**3)).toFixed(2)} GB</strong> (approaching 9.9 GB limit).</span>
            </div>
          )}

          <form onSubmit={handleMultiUpload}>
            <div className="fields">
              <label>
                Subject
                <select
                  value={selectedCourse}
                  onChange={(e) => setSelectedCourse(e.target.value)}
                  required={!permissions?.general}
                  disabled={isSubmitting}
                >
                  {permissions?.general && <option value="">General (No specific subject)</option>}
                  {ctx.courses
                    .filter((c) => permissions?.courses[c.offering_id])
                    .sort((a, b) =>
                      String(a.course_code || "").localeCompare(String(b.course_code || ""), undefined, { numeric: true, sensitivity: "base" })
                    )
                    .map((c) => (
                      <option key={c.offering_id} value={c.offering_id}>
                        {c.course_code ? `${c.course_code} • ${c.course_title}` : c.course_title}
                      </option>
                    ))}
                </select>
              </label>
            </div>

            <label
              className="upload-area"
              style={{
                cursor: isSubmitting ? "not-allowed" : "pointer",
                opacity: isSubmitting ? 0.6 : 1,
                marginTop: "0.75rem",
                marginBottom: "0.75rem",
              }}
            >
              <Upload size={22} />
              <strong>{files.length > 0 ? "+ Add More Files" : "Choose Files to Upload"}</strong>
              <small>Select one or multiple documents, slides (up to 500 MB each)</small>
              <input
                type="file"
                multiple
                disabled={isSubmitting}
                style={{ display: "none" }}
                onChange={(e) => {
                  handleFilesAdded(e.target.files);
                  e.target.value = "";
                }}
              />
            </label>

            {files.length > 0 && (
              <div style={{ marginTop: "0.75rem", marginBottom: "1rem" }}>
                <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", marginBottom: "0.5rem" }}>
                  <span style={{ fontSize: "12.5px", fontWeight: 700, color: "var(--text)" }}>
                    Selected Files ({files.length}) · {formatBytes(totalBytes)}
                  </span>
                  {!isSubmitting && (
                    <button
                      type="button"
                      onClick={() => setFiles([])}
                      style={{ background: "transparent", border: "none", color: "var(--muted)", fontSize: "11.5px", cursor: "pointer", textDecoration: "underline" }}
                    >
                      Clear all
                    </button>
                  )}
                </div>
                <div style={{ display: "flex", flexDirection: "column", gap: "8px", maxHeight: "280px", overflowY: "auto", paddingRight: "4px" }}>
                  {files.map((item) => (
                    <div
                      key={item.id}
                      style={{
                        border: "1px solid var(--border)",
                        borderRadius: "10px",
                        padding: "10px 12px",
                        background: "var(--surface)",
                        display: "flex",
                        flexDirection: "column",
                        gap: "6px",
                      }}
                    >
                      <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", gap: "8px" }}>
                        <div style={{ display: "flex", alignItems: "center", gap: "8px", minWidth: 0 }}>
                          <FileText size={16} style={{ color: "var(--primary)", flexShrink: 0 }} />
                          <div style={{ minWidth: 0 }}>
                            <div style={{ fontSize: "12.5px", fontWeight: 600, color: "var(--text)", whiteSpace: "nowrap", overflow: "hidden", textOverflow: "ellipsis" }}>
                              {item.file.name}
                            </div>
                            <div style={{ fontSize: "11px", color: "var(--muted)" }}>
                              {formatBytes(item.file.size)} · {item.file.name.split(".").pop()?.toUpperCase() || "FILE"}
                            </div>
                          </div>
                        </div>
                        {!isSubmitting && (
                          <button
                            type="button"
                            onClick={() => removeFile(item.id)}
                            title="Remove file"
                            style={{
                              background: "transparent",
                              border: "none",
                              cursor: "pointer",
                              color: "var(--muted)",
                              padding: "4px",
                              borderRadius: "6px",
                              display: "flex",
                              alignItems: "center",
                            }}
                          >
                            <X size={15} />
                          </button>
                        )}
                      </div>
                      <div>
                        <label style={{ fontSize: "11px", fontWeight: 600, color: "var(--muted)", display: "block", marginBottom: "3px" }}>
                          Title in Course *
                        </label>
                        <input
                          type="text"
                          required
                          disabled={isSubmitting}
                          value={item.title}
                          onChange={(e) => updateTitle(item.id, e.target.value)}
                          placeholder="e.g. Chapter 1 Notes"
                          style={{
                            width: "100%",
                            padding: "6px 10px",
                            fontSize: "12.5px",
                            borderRadius: "6px",
                            border: "1px solid var(--border)",
                            background: "var(--bg, #f8fafc)",
                            color: "var(--text)",
                          }}
                        />
                      </div>
                    </div>
                  ))}
                </div>
              </div>
            )}

            {uploadProgress && (
              <div style={{ padding: "0.75rem 1rem", background: "var(--blue-soft)", border: "1px solid var(--primary)", borderRadius: "8px", marginBottom: "1rem", fontSize: "12px", color: "var(--primary)", display: "flex", alignItems: "center", gap: "8px" }}>
                <Radio size={14} className="spin" />
                <span>
                  Uploading {uploadProgress.current} of {uploadProgress.total}: <strong>{uploadProgress.title}</strong>…
                </span>
              </div>
            )}

            {errorMsg && <ErrorBox error={errorMsg} />}

            <button
              type="submit"
              className="primary"
              disabled={isSubmitting || files.length === 0}
              style={{ width: "100%", marginTop: "0.5rem" }}
            >
              {isSubmitting
                ? `Uploading (${uploadProgress?.current || 1}/${uploadProgress?.total || files.length})…`
                : files.length > 1
                ? `Upload ${files.length} Files`
                : files.length === 1
                ? "Upload 1 File"
                : "Choose Files to Upload"}
            </button>
          </form>
        </div>
      ) : (
        <>
          <div style={{ padding: "10px 12px", borderRadius: "10px", background: "rgba(99, 102, 241, 0.08)", border: "1px solid rgba(99, 102, 241, 0.2)", fontSize: "12px", color: "var(--muted)", marginBottom: "12px" }}>
            Sharing a Drive Link automatically posts a resource notice to your batch feed so classmates can open it in one tap.
          </div>
          <Form
            label="Share Drive Link"
            fields={[
              {
                name: "title",
                label: "Resource Title",
                required: true,
                placeholder: "e.g. Lecture Slides / Lab Manual",
              },
              {
                name: "url",
                label: "Google Drive or Resource Link",
                required: true,
                placeholder: "https://drive.google.com/...",
              },
              {
                name: "course",
                label: "Subject",
                value: defaultCourse || undefined,
                required: !permissions?.general,
                options: ctx.courses
                  .filter((c) => {
                    if (ctx.profile.role === "teacher" && ctx.selectedCourse?.offering_id) {
                      return c.offering_id === ctx.selectedCourse.offering_id;
                    }
                    return permissions?.courses[c.offering_id];
                  })
                  .sort((a, b) =>
                    String(a.course_code || "").localeCompare(String(b.course_code || ""), undefined, { numeric: true, sensitivity: "base" })
                  )
                  .map((c) => ({
                    value: c.offering_id,
                    label: c.course_code ? `${c.course_code} • ${c.course_title}` : c.course_title,
                  })),
              },
            ]}
            submit={async (d) => {
              const rawUrl = (d.url || "").trim();
              if (!rawUrl) throw new Error("Please enter a Google Drive or resource link.");
              const urlWithScheme = /^https?:\/\//i.test(rawUrl) ? rawUrl : `https://${rawUrl}`;
              try {
                new URL(urlWithScheme);
              } catch {
                throw new Error("Please enter a valid link URL (e.g. https://drive.google.com/...)");
              }
              await rpc("create_library_link", {
                target_batch: ctx.batch,
                target_course: d.course || null,
                target_title: d.title.trim(),
                target_category: "notes",
                target_url: urlWithScheme,
              });
              await done();
            }}
          />
        </>
      )}
    </div>
  );
}
