"use client";
import { academicSession, sessionEnd } from "@/lib/academic-session";
import {
  ALL_YEAR_SEMESTER_OPTIONS,
  formatYearSemester,
} from "@/lib/academic-term";
import { useState } from "react";
import {
  useQuery,
  useInfiniteQuery,
  useQueryClient,
} from "@tanstack/react-query";
import {
  ArrowLeft,
  Plus,
  Search,
  ChevronRight,
  BookOpen,
  Users,
  GraduationCap,
  Building,
  Activity,
  Trash2,
  UserCheck,
  CalendarDays,
  CheckCircle2,
  RotateCcw,
  ShieldCheck,
} from "lucide-react";
import { rpc, rows, type Row } from "@/lib/api";
import type { Context } from "./app";
import {
  Avatar,
  Confirm,
  ErrorBox,
  Form,
  Modal,
  Skeleton,
  type Field,
} from "./ui";
type Action = {
  title: string;
  name: string;
  args?: Row;
  fields: Field[];
  destructive?: boolean;
  teacherName?: string;
};
export default function Manage({
  ctx,
  back,
}: {
  ctx: Context;
  back: () => void;
}) {
  const [section, setSection] = useState(ctx.batch ? "courses" : "structure"),
    [action, setAction] = useState<Action | null>(null),
    [error, setError] = useState<unknown>(null),
    [deleting, setDeleting] = useState<Row | null>(null),
    [postPublish, setPostPublish] = useState<{
      semesterId: string;
      semesterNumber: number;
      previousStatus: string;
    } | null>(null);
  const qc = useQueryClient();
  const isBatchAdmin = Boolean(
    ctx.owner || ctx.profile.role === "admin" || ctx.profile.is_cr,
  );
  const canManage = useQuery({
    queryKey: [ctx.user, ctx.batch, "catalog-permission"],
    enabled: !!ctx.batch,
    queryFn: () =>
      rpc<boolean>("can_manage_batch_catalog", { target_batch: ctx.batch }),
  });
  const catalog = useQuery({
    queryKey: [ctx.user, ctx.batch, "global-courses"],
    enabled: ctx.owner && section === "catalog",
    queryFn: () =>
      rows(
        "courses",
        { department_id: ctx.batchInfo.department_id },
        "*",
        "course_code",
      ),
  });
  const teachers = useQuery({
    queryKey: [ctx.user, "teachers"],
    enabled: ctx.owner && section === "teachers",
    queryFn: () => rpc<Row[]>("owner_teachers"),
  });
  const departments = useQuery({
    queryKey: [ctx.user, "all-departments"],
    enabled: ctx.owner && (section === "structure" || section === "teachers"),
    queryFn: () => rows("departments", {}, "*", "name"),
  });
  const semesters = useQuery({
    queryKey: [ctx.user, ctx.batch, "semesters"],
    enabled: Boolean(
      ctx.batch &&
        (isBatchAdmin || section === "structure" || section === "semesters"),
    ),
    queryFn: async () => {
      try {
        const summary = await rpc<Row[]>("batch_semester_summary", {
          target_batch: ctx.batch,
        });
        if (Array.isArray(summary) && summary.length > 0) return summary;
      } catch {
        // Fallback when summary RPC is not yet applied
      }
      return rows("semesters", { batch_id: ctx.batch }, "*", "semester_number");
    },
  });
  const activeSemester = (semesters.data || []).find((s) => s.status === "active");
  const health = useQuery({
    queryKey: [ctx.user, "health"],
    enabled: ctx.owner && section === "health",
    queryFn: () => rpc("system_health"),
    refetchInterval: 60_000,
  });
  const assignableTeachers = useQuery({
    queryKey: [ctx.user, ctx.batch, "assignable_teachers"],
    enabled: Boolean(ctx.batch && isBatchAdmin),
    queryFn: () => rpc<Row[]>("assignable_teachers", { target_batch: ctx.batch }),
  });
  const refresh = () => qc.invalidateQueries({ queryKey: [ctx.user] });
  const promptSelectRunningSemester = () => {
    setAction({
      title: "Set Running Semester",
      name: "publish_semester",
      fields: [
        {
          name: "target_semester",
          label: "Choose running semester for your batch",
          required: true,
          options: (semesters.data || []).map((s) => ({
            value: s.id,
            label: `${formatYearSemester(Number(s.semester_number))} (${s.status === "completed" ? "Completed" : "Draft"})`,
          })),
        },
      ],
    });
  };

  const courseAction = (c: Row = {}) => {
    if (!c.offering_id && !activeSemester) {
      promptSelectRunningSemester();
      return;
    }
    const initialCourseType = c.course_type || (/lab|practical|sessional/i.test(c.course_title || "") ? "lab" : "theory");
    const primaryTeacherId = (c.assigned_teachers?.[0]?.id || c.teacher_record_id || "") as string;
    const coTeacher1Id = (c.assigned_teachers?.[1]?.id || "") as string;
    const coTeacher2Id = (c.assigned_teachers?.[2]?.id || "") as string;

    const teacherOptions = [
      { value: "", label: "-- None / Select from Directory --" },
      ...(assignableTeachers.data || []).map((t) => ({
        value: t.id as string,
        label: `${t.full_name} (${t.designation || "Faculty"}${t.department_code && t.department_code !== "cse" ? ` · ${String(t.department_code).toUpperCase()}` : ""})`,
      })),
    ];

    setAction({
      title: c.offering_id ? "Edit batch course" : "Add course",
      name: "save_batch_course",
      teacherName: c.teacher_name || "",
      args: {
        target_batch: ctx.batch,
        target_offering: c.offering_id || null,
        target_teacher_record: primaryTeacherId || null,
        target_credit: c.credit || null,
        target_catalog_course: null,
      },
      fields: [
        {
          name: "target_code",
          label: "Course code",
          required: true,
          value: c.course_code,
          placeholder: "e.g. FISH 1101 or CSE 1101",
        },
        {
          name: "target_title",
          label: "Course name",
          required: true,
          value: c.course_title,
          placeholder: "e.g. Ichthyology or Data Structures",
        },
        {
          name: "target_course_type",
          label: "Course Type",
          required: true,
          value: initialCourseType,
          options: [
            { value: "theory", label: "Theory" },
            { value: "lab", label: "Practical / Lab" },
          ],
        },
        {
          name: "target_teacher_record",
          label: "Primary / Lead Teacher (Mandatory)",
          required: true,
          value: primaryTeacherId,
          options: teacherOptions,
        },
        {
          name: "target_co_teacher_1",
          label: "Co-Teacher 2 (Optional for multi-teacher course)",
          value: coTeacher1Id,
          options: teacherOptions,
        },
        {
          name: "target_co_teacher_2",
          label: "Co-Teacher 3 (Optional)",
          value: coTeacher2Id,
          options: teacherOptions,
        },
        {
          name: "target_teacher_name",
          label: "Custom / Visiting teacher name (Optional fallback)",
          value: c.teacher_name,
        },
      ],
    });
  };
  const tabs = [["courses", "Courses", BookOpen]] as [
    string,
    string,
    typeof BookOpen,
  ][];
  if (isBatchAdmin) {
    tabs.push(["semesters", "Semesters", CalendarDays]);
    tabs.push(["overrides", "Batch overrides", UserCheck]);
  }
  if (ctx.owner || ctx.profile.role === "admin") {
    tabs.push(["teachers", "Teacher directory", GraduationCap]);
  }
  if (ctx.owner)
    tabs.push(
      ...([
        ["people", "All Users & Roles", Users],
        ["catalog", "Shared catalog", BookOpen],
        ["structure", "Academic structure", Building],
        ["health", "System health", Activity],
      ] as [string, string, typeof BookOpen][]),
    );
  if (canManage.isPending && !ctx.owner) return <Skeleton />;
  if(ctx.profile.role==="teacher") return <><button className="text-button" onClick={back}><ArrowLeft size={17}/>Profile</button><div className="page-heading"><div><h1>Teaching tools</h1><p>Your assigned courses in this batch.</p></div></div><div className="course-grid">{ctx.courses.map(c=><div className="card" key={c.offering_id}><strong>{c.course_title}</strong><p>{c.course_code}</p></div>)}</div><div className="teacher-tool-links"><a className="secondary" href="#timetable">My teaching schedule</a><a className="secondary" href="#notices">Course notices & cancellations</a><a className="secondary" href="#library">Teaching resources</a><a className="secondary" href="#friends">Students</a></div></>;
  if (!ctx.owner && !canManage.data)
    return (
      <div className="card">
        <h2>Management unavailable</h2>
        <p>Your current role does not allow batch configuration.</p>
        <button onClick={back}>Back to Profile</button>
      </div>
    );
  return (
    <>
      <button className="text-button" onClick={back}>
        <ArrowLeft size={17} />
        Profile
      </button>
      <div className="page-heading">
        <div>
          <span className="eyebrow">YOUR ACADEMIC ENVIRONMENT</span>
          <h1>Manage</h1>
          <p>Changes are shared with your batch.</p>
        </div>
      </div>
      <div className="manage-tabs">
        {tabs.map(([value, label, Icon]) => (
          <button
            key={value}
            className={section === value ? "selected" : ""}
            onClick={() => setSection(value as string)}
          >
            <Icon size={17} />
            {label}
          </button>
        ))}
      </div>
      <ErrorBox
        error={
          error ||
          catalog.error ||
          teachers.error ||
          departments.error ||
          semesters.error ||
          health.error
        }
      />
      {section === "courses" && (
        <>
          {!activeSemester && !semesters.isPending && (
            <div
              className="card cr-step-banner warning"
              style={{
                borderLeft: "4px solid #f59e0b",
                background: "rgba(245, 158, 11, 0.08)",
                marginBottom: "18px",
                display: "flex",
                flexDirection: "column",
                gap: "10px",
              }}
            >
              <div>
                <strong style={{ fontSize: "1rem", color: "var(--foreground)" }}>
                  ⚠️ Step 1: Set your Batch's Running Semester
                </strong>
                <p style={{ margin: "4px 0 0", fontSize: "0.875rem", color: "var(--muted)" }}>
                  No active semester is set for this batch yet. Select which semester is currently running to activate your curriculum, routine slots, and course files.
                </p>
              </div>
              <div>
                <button
                  className="primary"
                  onClick={() =>
                    setAction({
                      title: "Set Running Semester",
                      name: "publish_semester",
                      fields: [
                        {
                          name: "target_semester",
                          label: "Choose running semester",
                          required: true,
                          options: (semesters.data || []).map((s) => ({
                            value: s.id,
                            label: `${formatYearSemester(Number(s.semester_number))} (${s.status === "completed" ? "Completed" : "Draft"})`,
                          })),
                        },
                      ],
                    })
                  }
                >
                  <GraduationCap size={16} style={{ marginRight: 6 }} /> Choose Running Semester
                </button>
              </div>
            </div>
          )}

          {activeSemester && (
            <div
              className="card cr-active-semester-bar"
              style={{
                display: "flex",
                alignItems: "center",
                justifyContent: "space-between",
                background: "rgba(37, 99, 235, 0.08)",
                border: "1px solid rgba(37, 99, 235, 0.2)",
                borderRadius: "12px",
                padding: "10px 16px",
                marginBottom: "16px",
              }}
            >
              <div style={{ display: "flex", alignItems: "center", gap: "10px" }}>
                <GraduationCap size={18} style={{ color: "var(--primary)" }} />
                <span style={{ fontSize: "0.9rem" }}>
                  Active Term: <strong style={{ color: "var(--primary)" }}>{formatYearSemester(Number(activeSemester.semester_number))}</strong>
                </span>
              </div>
              {isBatchAdmin && (
                <div style={{ display: "flex", gap: "8px", flexWrap: "wrap" }}>
                  <button
                    className="secondary"
                    style={{ fontSize: "0.8rem", padding: "4px 10px" }}
                    onClick={() => setSection("semesters")}
                  >
                    Manage Semesters
                  </button>
                  <button
                    className="secondary"
                    style={{ fontSize: "0.8rem", padding: "4px 10px" }}
                    onClick={() =>
                      setAction({
                        title: "Switch Running Semester",
                        name: "publish_semester",
                        fields: [
                          {
                            name: "target_semester",
                            label: "Select new running semester (previous semester data is preserved)",
                            required: true,
                            value: activeSemester.id,
                            options: (semesters.data || []).map((s) => ({
                              value: s.id,
                              label: `${formatYearSemester(Number(s.semester_number))} · ${s.status === "active" ? "Currently Active ✓" : s.status === "completed" ? "Completed (preserved)" : "Draft"}`,
                            })),
                          },
                        ],
                      })
                    }
                  >
                    Switch Semester
                  </button>
                </div>
              )}
            </div>
          )}

          {activeSemester && ctx.courses.length === 0 && (
            <div
              className="card cr-step-banner info"
              style={{
                borderLeft: "4px solid #10b981",
                background: "rgba(16, 185, 129, 0.08)",
                marginBottom: "18px",
                display: "flex",
                flexDirection: "column",
                gap: "10px",
              }}
            >
              <div>
                <strong style={{ fontSize: "1rem", color: "var(--foreground)" }}>
                  🎉 Step 2: {formatYearSemester(Number(activeSemester.semester_number))} is active! Register your courses
                </strong>
                <p style={{ margin: "4px 0 0", fontSize: "0.875rem", color: "var(--muted)" }}>
                  Add your courses, laboratory classes, and teacher names for this semester so your batch can access files and view the daily routine.
                </p>
              </div>
              <div>
                <button className="primary" onClick={() => courseAction()}>
                  <Plus size={16} style={{ marginRight: 6 }} /> Register First Course
                </button>
              </div>
            </div>
          )}

          {activeSemester && ctx.courses.length > 0 && (
            <div
              style={{
                background: "rgba(0, 0, 0, 0.03)",
                border: "1px dashed var(--border)",
                borderRadius: "12px",
                padding: "10px 16px",
                marginBottom: "16px",
                fontSize: "0.85rem",
                color: "var(--muted)",
                display: "flex",
                alignItems: "center",
                justifyContent: "space-between",
              }}
            >
              <span>✅ <strong>Step 3:</strong> Build your daily timetable routine with these courses.</span>
              <a href="#timetable" style={{ color: "var(--primary)", fontWeight: 600, textDecoration: "none" }}>
                Go to Schedule →
              </a>
            </div>
          )}

          <div className="section-heading">
            <h2>Batch courses</h2>
            <button className="primary" onClick={() => courseAction()}>
              <Plus size={17} />
              Add course
            </button>
          </div>
          {ctx.courses.length === 0 && (
            <p className="card">
              Start by adding your courses and teachers. You can assign multiple instructors and mark courses as Theory or Practical / Lab.
            </p>
          )}
          <div className="course-grid">
            {ctx.courses.map((c) => (
              <div className="card course-manage" key={c.offering_id}>
                <button onClick={() => courseAction(c)}>
                  <strong>{c.course_title}</strong>
                  <small>
                    {c.course_code} ·{" "}
                    {c.teacher_name || "Teacher not yet configured"} ·{" "}
                    {c.course_type === "lab" || c.course_type === "practical" ? "Practical / Lab" : "Theory"}
                  </small>
                </button>
                <button
                  className="icon danger"
                  aria-label="Remove course from batch"
                  onClick={() => setDeleting({ ...c, scope: "batch" })}
                >
                  <Trash2 size={17} />
                </button>
              </div>
            ))}
          </div>
        </>
      )}
      {section === "catalog" && (
        <>
          <p>
            These are shared courses across batches. Global deletion also
            removes linked data.
          </p>
          {catalog.data?.map((c) => (
            <div className="card course-manage" key={c.id}>
              <button
                onClick={() =>
                  setAction({
                    title: "Edit shared course",
                    name: "edit_course",
                    args: { target_course: c.id },
                    fields: [
                      {
                        name: "target_code",
                        label: "Course code",
                        required: true,
                        value: c.course_code,
                      },
                      {
                        name: "target_title",
                        label: "Course name",
                        required: true,
                        value: c.course_title,
                      },
                    ],
                  })
                }
              >
                <strong>{c.course_title}</strong>
                <small>{c.course_code}</small>
              </button>
              <button
                className="icon danger"
                aria-label="Delete shared course"
                onClick={async () => {
                  try {
                    const impact = await rpc("course_deletion_preview", {
                      target_course: c.id,
                    });
                    setDeleting({ ...c, scope: "global", impact });
                  } catch (e) {
                    setError(e);
                  }
                }}
              >
                <Trash2 size={17} />
              </button>
              <button
                className="inline"
                onClick={() => {
                  courseAction(c);
                  setAction((a) =>
                    a
                      ? {
                          ...a,
                          args: { ...a.args, target_catalog_course: c.id },
                        }
                      : a,
                  );
                }}
              >
                Add to this batch
              </button>
            </div>
          ))}
        </>
      )}
      {section === "teachers" && (
        <>
          <div className="section-heading">
            <h2>Teacher directory</h2>
            <button
              className="primary"
              onClick={() =>
                setAction({
                  title: "Register teacher",
                  name: "owner_create_teacher",
                  args: { target_department: ctx.batchInfo.department_id || ctx.profile.department_id },
                  fields: [
                    {
                      name: "target_name",
                      label: "Teacher name",
                      required: true,
                    },
                    {
                      name: "target_email",
                      label: "University email or Gmail (optional)",
                      type: "email",
                    },
                  ],
                })
              }
            >
              <Plus size={17} />
              Add teacher
            </button>
          </div>
          {(() => {
            const deptMap = new Map<string, Row>();
            for (const d of departments.data || []) deptMap.set(d.id, d);
            const ownDeptId = ctx.batchInfo?.department_id || ctx.profile.department_id;
            const groups = new Map<string, { id: string; name: string; code: string; teachers: Row[] }>();
            for (const t of teachers.data || []) {
              const dept = deptMap.get(t.department_id);
              const id = String(t.department_id || "other");
              const code = String(dept?.code || t.department_code || "").toUpperCase();
              const name = String(dept?.name || t.department_name || (code || "Other Departments"));
              let g = groups.get(id);
              if (!g) {
                g = { id, name, code, teachers: [] };
                groups.set(id, g);
              }
              g.teachers.push(t);
            }
            const sortedGroups = Array.from(groups.values())
              .map((g) => ({
                ...g,
                teachers: g.teachers.sort((a, b) =>
                  String(a.full_name || "").localeCompare(String(b.full_name || "")),
                ),
              }))
              .sort((a, b) => {
                if (a.id === ownDeptId && b.id !== ownDeptId) return -1;
                if (b.id === ownDeptId && a.id !== ownDeptId) return 1;
                return a.name.localeCompare(b.name);
              });
            return (
              <div className="teachers-dept-groups">
                {sortedGroups.map((group) => (
                  <section className="teachers-dept-group" key={group.id}>
                    <header className="teachers-dept-header">
                      <div className="teachers-dept-title">
                        <h2>{group.name}</h2>
                        {group.code && (
                          <span className="teachers-dept-code">{group.code}</span>
                        )}
                      </div>
                      <span className="teachers-dept-count">
                        {group.teachers.length}{" "}
                        {group.teachers.length === 1 ? "teacher" : "teachers"}
                      </span>
                    </header>
                    {group.teachers.map((t) => (
                      <div className="card person" key={t.id}>
                        <Avatar name={t.full_name} />
                        <span>
                          <strong>{t.full_name}</strong>
                          <small>
                            {t.email || "Email not yet added"} · {t.course_count} courses
                          </small>
                        </span>
                        <button
                          onClick={() =>
                            setAction({
                              title: "Edit teacher",
                              name: "owner_save_teacher",
                              args: { target_record: t.id },
                              fields: [
                                {
                                  name: "target_name",
                                  label: "Name",
                                  required: true,
                                  value: t.full_name,
                                },
                                {
                                  name: "target_email",
                                  label: "University email or Gmail",
                                  type: "email",
                                  value: t.email,
                                },
                              ],
                            })
                          }
                        >
                          Edit
                        </button>
                        <button
                          onClick={() =>
                            setAction({
                              title: "Assign teacher",
                              name: "owner_assign_teacher_record",
                              args: { target_record: t.id },
                              fields: [
                                {
                                  name: "target_offering",
                                  label: "Course in current batch",
                                  required: true,
                                  options: ctx.courses.map((c) => ({
                                    value: c.offering_id,
                                    label: c.course_title,
                                  })),
                                },
                              ],
                            })
                          }
                        >
                          Assign
                        </button>
                        <button
                          className="icon danger"
                          aria-label={`Delete ${t.full_name}`}
                          title="Delete teacher"
                          onClick={async () => {
                            if (!window.confirm(`Delete ${t.full_name} from the teacher directory? Linked courses will become unassigned.`)) return;
                            try {
                              await rpc("owner_delete_teacher", { target_record: t.id });
                              await Promise.all([
                                qc.invalidateQueries({ queryKey: [ctx.user, "teachers"] }),
                                qc.invalidateQueries({ queryKey: [ctx.user, ctx.batch, "batch-teacher-directory"] }),
                                refresh(),
                              ]);
                            } catch (e) { setError(e); }
                          }}
                        >
                          <Trash2 size={17} />
                        </button>
                      </div>
                    ))}
                  </section>
                ))}
              </div>
            );
          })()}
        </>
      )}
      {section === "people" && (
        <People ctx={ctx} open={setAction} refresh={refresh} />
      )}
      {section === "semesters" && (
        <div style={{ display: "flex", flexDirection: "column", gap: "16px" }}>
          <div
            className="card"
            style={{
              display: "flex",
              flexDirection: "column",
              gap: "8px",
              borderLeft: activeSemester
                ? "4px solid #10b981"
                : "4px solid #f59e0b",
              background: activeSemester
                ? "rgba(16, 185, 129, 0.06)"
                : "rgba(245, 158, 11, 0.08)",
            }}
          >
            <div
              style={{
                display: "flex",
                alignItems: "center",
                justifyContent: "space-between",
                gap: "12px",
                flexWrap: "wrap",
              }}
            >
              <div>
                <div
                  style={{
                    fontSize: "0.75rem",
                    fontWeight: 700,
                    letterSpacing: "0.06em",
                    textTransform: "uppercase",
                    color: activeSemester ? "#059669" : "#d97706",
                  }}
                >
                  {activeSemester ? "Currently Running" : "Setup Required"}
                </div>
                <h2 style={{ margin: "2px 0 0", fontSize: "1.25rem" }}>
                  {activeSemester
                    ? formatYearSemester(Number(activeSemester.semester_number))
                    : "No active semester selected"}
                </h2>
              </div>
              {activeSemester && (
                <button
                  type="button"
                  className="secondary"
                  onClick={() => setSection("courses")}
                >
                  Manage courses ({ctx.courses.length})
                </button>
              )}
            </div>
            <div
              style={{
                display: "flex",
                alignItems: "flex-start",
                gap: "8px",
                fontSize: "0.85rem",
                color: "var(--muted)",
                marginTop: "2px",
              }}
            >
              <ShieldCheck size={16} style={{ flexShrink: 0, marginTop: "2px", color: "#10b981" }} />
              <span>
                Publishing or switching semesters never deletes data. Previous
                courses, timetable periods, notices, classwork, files, and
                attendance sessions remain safely preserved. Teachers not
                assigned in the new active semester automatically lose access to
                previous and other semesters.
              </span>
            </div>
          </div>

          {semesters.isPending ? (
            <Skeleton />
          ) : (semesters.data || []).length === 0 ? (
            <div className="card">
              <strong>No semesters found for this batch.</strong>
              <p style={{ margin: "6px 0 0", color: "var(--muted)", fontSize: "0.875rem" }}>
                Ask the system owner to initialize semesters for this batch.
              </p>
            </div>
          ) : (
            <div
              style={{
                display: "grid",
                gridTemplateColumns: "repeat(auto-fill, minmax(290px, 1fr))",
                gap: "12px",
              }}
            >
              {(semesters.data || []).map((s) => {
                const isActive = s.status === "active";
                const isCompleted = s.status === "completed";
                const hasStats = typeof s.courses_count === "number";
                const statusBg = isActive
                  ? "rgba(16, 185, 129, 0.14)"
                  : isCompleted
                    ? "rgba(37, 99, 235, 0.12)"
                    : "rgba(100, 116, 139, 0.14)";
                const statusColor = isActive
                  ? "#059669"
                  : isCompleted
                    ? "#2563eb"
                    : "var(--muted)";
                const statusLabel = isActive
                  ? "Active"
                  : isCompleted
                    ? "Completed · Preserved"
                    : "Draft";
                return (
                  <div
                    key={s.id}
                    className="card"
                    style={{
                      display: "flex",
                      flexDirection: "column",
                      gap: "12px",
                      border: isActive
                        ? "1.5px solid rgba(16, 185, 129, 0.5)"
                        : undefined,
                    }}
                  >
                    <div
                      style={{
                        display: "flex",
                        alignItems: "center",
                        justifyContent: "space-between",
                        gap: "8px",
                      }}
                    >
                      <strong style={{ fontSize: "1.05rem" }}>
                        {formatYearSemester(Number(s.semester_number))}
                      </strong>
                      <span
                        style={{
                          fontSize: "0.72rem",
                          fontWeight: 700,
                          padding: "3px 9px",
                          borderRadius: "999px",
                          background: statusBg,
                          color: statusColor,
                          whiteSpace: "nowrap",
                        }}
                      >
                        {statusLabel}
                      </span>
                    </div>

                    {hasStats && (
                      <div
                        style={{
                          display: "flex",
                          flexWrap: "wrap",
                          gap: "6px",
                          fontSize: "0.75rem",
                          color: "var(--muted)",
                        }}
                      >
                        {[
                          [`${s.courses_count || 0}`, "courses"],
                          [`${s.routine_count || 0}`, "periods"],
                          [`${s.notices_count || 0}`, "notices"],
                          [`${s.assessments_count || 0}`, "classwork"],
                          [`${s.files_count || 0}`, "files"],
                          [`${s.sessions_count || 0}`, "attendance"],
                        ].map(([count, label]) => (
                          <span
                            key={label}
                            style={{
                              padding: "2px 8px",
                              borderRadius: "8px",
                              background: "rgba(100, 116, 139, 0.09)",
                              color: "var(--ink)",
                            }}
                          >
                            <strong>{count}</strong> {label}
                          </span>
                        ))}
                      </div>
                    )}

                    <div
                      style={{
                        display: "flex",
                        gap: "8px",
                        flexWrap: "wrap",
                        marginTop: "auto",
                        paddingTop: "4px",
                      }}
                    >
                      {!isActive && (
                        <button
                          type="button"
                          className={isCompleted ? "secondary" : "primary"}
                          style={{
                            display: "inline-flex",
                            alignItems: "center",
                            gap: "6px",
                            fontSize: "0.82rem",
                            padding: "7px 12px",
                          }}
                          onClick={() =>
                            setAction({
                              title: isCompleted
                                ? `Switch back to ${formatYearSemester(Number(s.semester_number))}?`
                                : `Publish ${formatYearSemester(Number(s.semester_number))}?`,
                              name: "publish_semester",
                              args: {
                                target_semester: s.id,
                                _meta_semester_number: s.semester_number,
                                _meta_previous_status: s.status,
                              },
                              fields: [],
                            })
                          }
                        >
                          {isCompleted ? (
                            <>
                              <RotateCcw size={14} /> Switch back
                            </>
                          ) : (
                            <>
                              <GraduationCap size={14} /> Publish
                            </>
                          )}
                        </button>
                      )}
                      {isActive && (
                        <button
                          type="button"
                          className="primary"
                          style={{ fontSize: "0.82rem", padding: "7px 12px" }}
                          onClick={() => {
                            if (ctx.courses.length === 0) courseAction();
                            else setSection("courses");
                          }}
                        >
                          {ctx.courses.length === 0 ? "Set up courses" : "View courses"}
                        </button>
                      )}
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </div>
      )}
      {section === "overrides" && (
        <Overrides ctx={ctx} open={setAction} refresh={refresh} />
      )}
      {section === "structure" && (
        <>
          <div className="section-heading">
            <h2>Departments & batches</h2>
            <button
              className="primary"
              onClick={() =>
                setAction({
                  title: "Create department",
                  name: "create_department",
                  fields: [
                    {
                      name: "target_name",
                      label: "Department name",
                      required: true,
                    },
                    {
                      name: "target_code",
                      label: "Department code",
                      required: true,
                    },
                  ],
                })
              }
            >
              Add department
            </button>
          </div>
          {departments.data?.map((d) => (
            <button
              className="card course-tile"
              key={d.id}
              onClick={() =>
                setAction({
                  title: "Configure department",
                  name: "configure_department",
                  args: { target_department: d.id },
                  fields: [
                    {
                      name: "target_prefix",
                      label: "Student email prefix",
                      value: d.email_prefix,
                    },
                    {
                      name: "target_offset",
                      label: "Session to batch offset",
                      type: "number",
                      value: d.session_offset,
                    },
                    {
                      name: "target_active",
                      label: "Status",
                      value: String(d.is_active),
                      required: true,
                      options: [
                        { value: "true", label: "Active" },
                        { value: "false", label: "Inactive" },
                      ],
                    },
                  ],
                })
              }
            >
              <Building size={20} />
              <span>
                <strong>{d.name}</strong>
                <small>
                  {d.is_active ? "Active" : "Inactive"} · {d.code}
                </small>
              </span>
              <ChevronRight size={16} />
            </button>
          ))}
          <button
            className="secondary"
            onClick={() =>
              setAction({
                title: "Create batch",
                name: "create_batch",
                fields: [
                  {
                    name: "target_department",
                    label: "Department",
                    required: true,
                    options: (departments.data || []).map((d) => ({
                      value: d.id,
                      label: d.name,
                    })),
                  },
                  {
                    name: "target_batch_number",
                    label: "Batch number",
                    type: "number",
                    required: true,
                  },
                  {
                    name: "target_session",
                    label: "Academic session (e.g. 24-25)",
                    required: true,
                    min: "0",
                    max: "99",
                  },
                  {
                    name: "target_initial_semester",
                    label: "Initial running semester",
                    options: [
                      { value: "", label: "None (Draft / Inactive)" },
                      ...ALL_YEAR_SEMESTER_OPTIONS,
                    ],
                  },
                ],
              })
            }
          >
            Create batch
          </button>
          <h2>Semesters in this batch</h2>
          {semesters.data?.map((s) => (
            <div className="card person" key={s.id}>
              <span>
                <strong>{formatYearSemester(Number(s.semester_number))}</strong>
                <small>{s.status}</small>
              </span>
              {s.status !== "active" && (
                <button
                  onClick={() =>
                    setAction({
                      title:
                        s.status === "completed"
                          ? `Switch back to ${formatYearSemester(Number(s.semester_number))}?`
                          : `Publish ${formatYearSemester(Number(s.semester_number))}?`,
                      name: "publish_semester",
                      args: {
                        target_semester: s.id,
                        _meta_semester_number: s.semester_number,
                        _meta_previous_status: s.status,
                      },
                      fields: [],
                    })
                  }
                >
                  {s.status === "completed" ? "Switch back" : "Publish"}
                </button>
              )}
            </div>
          ))}
        </>
      )}
      {section === "health" && (
        <Health
          data={health.data}
          loading={health.isPending}
          refresh={() => health.refetch()}
          retry={async (id) => {
            await rpc("retry_failed_notifications", { target_event: id });
            await health.refetch();
          }}
        />
      )}
      {action && (
        <Modal title={action.title} close={() => setAction(null)}>
          {action.name === "publish_semester" && (
            <p
              style={{
                margin: "0 0 12px",
                padding: "10px 12px",
                borderRadius: "10px",
                background: "rgba(16, 185, 129, 0.08)",
                border: "1px solid rgba(16, 185, 129, 0.25)",
                fontSize: "0.82rem",
                lineHeight: 1.5,
                color: "var(--muted)",
              }}
            >
              Previous semester data (courses, timetable, notices, classwork,
              files, and attendance sessions) is safely preserved. Unassigned
              teachers will no longer see previous or other semesters.
            </p>
          )}
          <Form
            fields={action.fields}
            label={action.fields.length ? "Save" : "Confirm"}
            submit={async (d) => {
              const args: Row = { ...action.args, ...d };
              if (action.name === "save_batch_course") {
                const teachersList = Array.from(
                  new Set(
                    [
                      args.target_teacher_record,
                      args.target_co_teacher_1,
                      args.target_co_teacher_2,
                    ].filter(
                      (id): id is string =>
                        Boolean(id) && typeof id === "string" && id.length > 10,
                    ),
                  ),
                );
                delete args.target_co_teacher_1;
                delete args.target_co_teacher_2;

                if (teachersList.length > 0) {
                  args.target_teacher_record = teachersList[0];
                  args.target_teacher_records = teachersList;
                  const matchedNames = teachersList
                    .map((id) => {
                      const found = assignableTeachers.data?.find((t) => t.id === id);
                      return found?.full_name;
                    })
                    .filter(Boolean);
                  if (matchedNames.length > 0) {
                    args.target_teacher_name = matchedNames.join(" · ");
                  }
                } else {
                  args.target_teacher_record = null;
                  args.target_teacher_records = null;
                }
                if (typeof args.target_teacher_name !== "string") {
                  args.target_teacher_name = "";
                }
              }
              for (const key of [
                "target_offset",
                "target_batch_number",
                "target_session",
                "corrected_session",
                "target_initial_semester",
                "target_credit",
              ])
                if (key in args)
                  args[key] = key.endsWith("session")
                    ? sessionEnd(args[key])
                    : args[key] !== null && args[key] !== ""
                      ? Number(args[key])
                      : null;
              if ("target_active" in args)
                args.target_active = args.target_active === "true";
              if ("target_email" in args)
                args.target_email = args.target_email || null;
              const isPublish = action.name === "publish_semester";
              const targetSemesterId = isPublish ? String(args.target_semester || "") : "";
              const targetSemesterRow = isPublish
                ? (semesters.data || []).find((s) => s.id === targetSemesterId)
                : null;
              const metaSemesterNumber =
                Number(args._meta_semester_number ?? targetSemesterRow?.semester_number) || 0;
              const metaPreviousStatus = String(
                args._meta_previous_status ?? targetSemesterRow?.status ?? "not_started",
              );
              delete args._meta_semester_number;
              delete args._meta_previous_status;

              await rpc(action.name, args);
              await refresh();
              setAction(null);
              if (isPublish && targetSemesterId) {
                setPostPublish({
                  semesterId: targetSemesterId,
                  semesterNumber: metaSemesterNumber,
                  previousStatus: metaPreviousStatus,
                });
              }
            }}
          />
          {action.name === "save_batch_course" && action.args?.target_offering && (
            <div style={{ marginTop: "16px", paddingTop: "12px", borderTop: "1px solid var(--border)" }}>
              <button
                type="button"
                className="text-button danger"
                style={{ width: "100%", justifyContent: "center" }}
                onClick={() => {
                  const offId = action.args?.target_offering;
                  const course = ctx.courses.find((c) => c.offering_id === offId);
                  setAction(null);
                  if (course) setDeleting({ ...course, scope: "batch" });
                }}
              >
                <Trash2 size={16} />
                Delete course from batch
              </button>
            </div>
          )}
        </Modal>
      )}
      {postPublish && (() => {
        const currentRow = (semesters.data || []).find(
          (s) => s.id === postPublish.semesterId,
        );
        const courseCount =
          typeof currentRow?.courses_count === "number"
            ? currentRow.courses_count
            : ctx.courses.length;
        const isEmptySemester = courseCount === 0;
        return (
          <Modal
            title={`${formatYearSemester(postPublish.semesterNumber) || "New term"} is now live!`}
            close={() => setPostPublish(null)}
          >
            <div style={{ display: "flex", flexDirection: "column", gap: "14px" }}>
              <div
                style={{
                  display: "flex",
                  alignItems: "flex-start",
                  gap: "10px",
                  padding: "12px 14px",
                  borderRadius: "12px",
                  background: "rgba(16, 185, 129, 0.1)",
                  border: "1px solid rgba(16, 185, 129, 0.28)",
                  fontSize: "0.86rem",
                  lineHeight: 1.5,
                }}
              >
                <CheckCircle2
                  size={18}
                  style={{ color: "#10b981", flexShrink: 0, marginTop: "2px" }}
                />
                <span>
                  All previous semester data has been safely preserved.{" "}
                  {isEmptySemester
                    ? "Set up this semester now so students and teachers can start using it right away."
                    : `Restored ${courseCount} existing ${courseCount === 1 ? "course" : "courses"}${typeof currentRow?.routine_count === "number" ? ` · ${currentRow.routine_count} periods` : ""}.`}
                </span>
              </div>

              {isEmptySemester ? (
                <>
                  <button
                    type="button"
                    className="primary"
                    style={{
                      width: "100%",
                      justifyContent: "center",
                      display: "inline-flex",
                      alignItems: "center",
                      gap: "8px",
                    }}
                    onClick={() => {
                      setPostPublish(null);
                      setSection("courses");
                      setTimeout(() => courseAction(), 60);
                    }}
                  >
                    <Plus size={16} /> Add first course & assign teachers
                  </button>

                  <div style={{ display: "flex", gap: "8px", justifyContent: "space-between", flexWrap: "wrap" }}>
                    <a
                      href="#timetable"
                      className="secondary"
                      onClick={() => setPostPublish(null)}
                      style={{
                        textDecoration: "none",
                        padding: "8px 14px",
                        borderRadius: "10px",
                        fontSize: "0.85rem",
                        fontWeight: 600,
                      }}
                    >
                      Build Timetable →
                    </a>
                    <button
                      type="button"
                      className="secondary"
                      onClick={() => {
                        setPostPublish(null);
                        setSection("semesters");
                      }}
                    >
                      Set up later
                    </button>
                  </div>
                </>
              ) : (
                <div style={{ display: "flex", gap: "8px", flexWrap: "wrap", justifyContent: "flex-end" }}>
                  <button
                    type="button"
                    className="secondary"
                    onClick={() => {
                      setPostPublish(null);
                      setSection("courses");
                    }}
                  >
                    Manage courses
                  </button>
                  <a
                    href="#timetable"
                    className="primary"
                    onClick={() => setPostPublish(null)}
                    style={{
                      textDecoration: "none",
                      padding: "8px 14px",
                      borderRadius: "10px",
                      fontSize: "0.85rem",
                      fontWeight: 600,
                    }}
                  >
                    Open Timetable →
                  </a>
                  <button
                    type="button"
                    className="secondary"
                    onClick={() => setPostPublish(null)}
                  >
                    Done
                  </button>
                </div>
              )}
            </div>
          </Modal>
        );
      })()}
      {deleting && (
        <Confirm
          title={
            deleting.scope === "global"
              ? "Delete course across all batches?"
              : "Remove batch course?"
          }
          body={
            deleting.scope === "global"
              ? `${deleting.course_title}: ${deleting.impact.batches} batches, ${deleting.impact.periods} periods, ${deleting.impact.files} files and ${deleting.impact.notices} notices will be affected. This cannot be undone.`
              : `Remove ${deleting.course_title} and its linked batch data?`
          }
          close={() => setDeleting(null)}
          action={async () => {
            await rpc(
              deleting.scope === "global"
                ? "delete_global_course"
                : "remove_batch_course",
              deleting.scope === "global"
                ? { target_course: deleting.id }
                : { target_offering: deleting.offering_id },
            );
            await refresh();
          }}
        />
      )}
    </>
  );
}
function People({
  ctx,
  open,
  refresh,
}: {
  ctx: Context;
  open: (a: Action) => void;
  refresh: () => Promise<void>;
}) {
  const [search, setSearch] = useState(""),
    [error, setError] = useState<unknown>(null);
  const users = useInfiniteQuery({
    queryKey: [ctx.user, "owner-people", search],
    initialPageParam: 0,
    queryFn: ({ pageParam }) =>
      rpc<Row[]>("owner_people", {
        query_text: search,
        result_offset: pageParam,
      }),
    getNextPageParam: (last, pages) =>
      last.length === 50 ? pages.length * 50 : undefined,
  });
  return (
    <>
      <label className="search">
        <Search size={18} />
        <input
          placeholder="Search all users"
          aria-label="Search all users"
          value={search}
          maxLength={100}
          onChange={(e) => setSearch(e.target.value)}
        />
      </label>
      <ErrorBox error={error || users.error} />
      {users.isPending ? (
        <Skeleton />
      ) : (
        users.data?.pages.flat().map((p) => (
          <div className="card person" key={p.profile_id}>
            <Avatar url={p.avatar_url} name={p.full_name} />
            <span>
              <strong>{p.full_name}</strong>
              <small>
                {p.student_id || p.role} ·{" "}
                {p.batch_name || p.verification_status}
              </small>
            </span>
            {p.role === "student" && p.verification_status === "active" && (
              <label className="cr-toggle">
                CR
                <input
                  type="checkbox"
                  checked={p.is_cr}
                  onChange={async () => {
                    try {
                      await rpc(
                        p.is_cr ? "revoke_cr" : "assign_cr",
                        p.is_cr
                          ? { target_profile: p.profile_id }
                          : {
                              target_profile: p.profile_id,
                              target_batch: p.batch_id,
                              valid_until: null,
                            },
                      );
                      await refresh();
                    } catch (e) {
                      setError(e);
                    }
                  }}
                />
              </label>
            )}
            {p.role === "student" && p.student_id && (
              <button
                className="secondary"
                onClick={() =>
                  open({
                    title: `Override batch: ${p.student_id}`,
                    name: "set_batch_override",
                    fields: [
                      {
                        name: "target_student_id",
                        label: "Student ID",
                        required: true,
                        value: p.student_id,
                      },
                      {
                        name: "target_batch",
                        label: "Effective batch",
                        required: true,
                        value: p.batch_id,
                        options: (ctx.batches || [ctx.batchInfo]).map((b) => ({
                          value: b.id,
                          label: `${b.departments?.code?.toUpperCase() || ""} Batch ${b.batch_number}`,
                        })),
                      },
                      {
                        name: "target_reason",
                        label: "Reason (optional)",
                        value: "",
                      },
                    ],
                  })
                }
              >
                Override
              </button>
            )}
            {p.profile_source === "manual" &&
              ["pending", "rejected"].includes(p.verification_status) && (
                <button
                  onClick={() =>
                    open({
                      title: "Approve student",
                      name: "approve_student_profile",
                      args: { target_profile: p.profile_id },
                      fields: [
                        {
                          name: "corrected_student_id",
                          label: "Student ID",
                          required: true,
                          value: p.student_id,
                        },
                        {
                          name: "target_batch",
                          label: "Batch",
                          required: true,
                          value: ctx.batch,
                          options: [
                            {
                              value: ctx.batch,
                              label: `Current batch ${ctx.batchInfo.batch_number}`,
                            },
                          ],
                        },
                        {
                          name: "corrected_session",
                          label: "Academic session (e.g. 24-25)",
                          required: true,
                          value: academicSession(
                            ctx.batchInfo.academic_session,
                          ),
                        },
                      ],
                    })
                  }
                >
                  Approve
                </button>
              )}
            {p.profile_source === "manual" &&
              p.verification_status === "pending" && (
                <button
                  onClick={() =>
                    open({
                      title: "Reject profile",
                      name: "reject_student_profile",
                      args: { target_profile: p.profile_id },
                      fields: [
                        { name: "reason", label: "Reason", required: true },
                      ],
                    })
                  }
                >
                  Reject
                </button>
              )}
          </div>
        ))
      )}
      {users.hasNextPage && (
        <button onClick={() => users.fetchNextPage()}>Load 50 more</button>
      )}
    </>
  );
}
function Overrides({
  ctx,
  open,
  refresh,
}: {
  ctx: Context;
  open: (a: Action) => void;
  refresh: () => Promise<void>;
}) {
  const [search, setSearch] = useState(""),
    [error, setError] = useState<unknown>(null),
    [modalOverride, setModalOverride] = useState<{ open: boolean; initial?: Row }>({ open: false }),
    [deleting, setDeleting] = useState<Row | null>(null);

  const overrides = useQuery({
    queryKey: [ctx.user, "owner-batch-overrides"],
    queryFn: () => rpc<Row[]>("owner_batch_overrides"),
  });

  const batches = useQuery({
    queryKey: [ctx.user, "available-batches"],
    queryFn: () => rpc<Row[]>("available_batches"),
  });

  const canCreateNewBatch = Boolean(ctx.owner || ctx.profile.role === "admin");

  const batchOptions = (batches.data || [])
    .filter((b) => canCreateNewBatch || b.id === ctx.batch)
    .map((b) => ({
      value: b.id,
      label: `${b.departments?.code?.toUpperCase() || ""} Batch ${b.batch_number}${b.academic_session ? ` (${academicSession(b.academic_session)})` : ""}`,
    }));

  const openForm = (initial?: Row) => {
    setModalOverride({ open: true, initial });
  };

  const list = (overrides.data || []).filter((o) => {
    if (!search.trim()) return true;
    const q = search.toLowerCase();
    return (
      o.student_id?.toLowerCase().includes(q) ||
      o.email?.toLowerCase().includes(q) ||
      o.profile_full_name?.toLowerCase().includes(q) ||
      o.reason?.toLowerCase().includes(q) ||
      o.department_code?.toLowerCase().includes(q) ||
      String(o.batch_number).includes(q)
    );
  });

  return (
    <>
      <div className="section-heading" style={{ alignItems: "center", gap: "12px", flexWrap: "wrap" }}>
        <div style={{ flex: 1, minWidth: "220px" }}>
          <h2>Batch overrides</h2>
          <small>
            Pre-register students with dropped/repeated semesters using their institutional email or student ID.
          </small>
        </div>
        <button
          className="primary"
          style={{ whiteSpace: "nowrap", flexShrink: 0 }}
          onClick={() => openForm()}
        >
          <Plus size={17} />
          Add override
        </button>
      </div>
      <label className="search">
        <Search size={18} />
        <input
          placeholder="Search by email, student ID, batch, or reason"
          aria-label="Search overrides"
          value={search}
          maxLength={100}
          onChange={(e) => setSearch(e.target.value)}
        />
      </label>
      <ErrorBox error={error || overrides.error || batches.error} />
      {overrides.isPending ? (
        <Skeleton />
      ) : list.length === 0 ? (
        <p className="card">
          {search
            ? "No overrides match your search."
            : "No overrides registered yet. Students with dropped semesters can be pre-assigned to their new batch here using their university email or student ID."}
        </p>
      ) : (
        list.map((o) => (
          <div className="card person" key={o.id}>
            <span>
              <strong>
                {o.email && o.student_id ? `${o.student_id} (${o.email})` : (o.email || o.student_id)} → {o.batch_name || `${o.department_code || ""} Batch ${o.batch_number}`}
              </strong>
              <small>
                {o.reason ? `Reason: ${o.reason} · ` : ""}
                {o.profile_full_name
                  ? `Active profile: ${o.profile_full_name} (${o.profile_verification_status})`
                  : "Awaiting first sign-in"}
                {o.added_by_name ? ` · Added by ${o.added_by_name}` : ""}
              </small>
            </span>
            <button className="secondary" onClick={() => openForm(o)}>
              Edit
            </button>
            <button
              className="icon danger"
              aria-label="Delete override"
              onClick={() => setDeleting(o)}
            >
              <Trash2 size={17} />
            </button>
          </div>
        ))
      )}
      {modalOverride.open && (
        <BatchOverrideModal
          ctx={ctx}
          initial={modalOverride.initial}
          batchOptions={batchOptions}
          canCreateNewBatch={canCreateNewBatch}
          close={() => setModalOverride({ open: false })}
          done={async () => {
            setModalOverride({ open: false });
            await Promise.all([refresh(), overrides.refetch(), batches.refetch()]);
          }}
        />
      )}
      {deleting && (
        <Confirm
          title="Delete batch override?"
          body={`Remove the override for student ${deleting.email || deleting.student_id}? If this student signs in again, they will fall back to their email-derived batch.`}
          close={() => setDeleting(null)}
          action={async () => {
            try {
              await rpc("delete_batch_override", {
                target_student_id: deleting.email || deleting.student_id,
                target_override_id: deleting.id,
              });
              await refresh();
              await overrides.refetch();
              setDeleting(null);
            } catch (e) {
              setError(e);
            }
          }}
        />
      )}
    </>
  );
}

function BatchOverrideModal({
  ctx,
  initial,
  batchOptions,
  canCreateNewBatch,
  close,
  done,
}: {
  ctx: Context;
  initial?: Row;
  batchOptions: { value: string; label: string }[];
  canCreateNewBatch: boolean;
  close: () => void;
  done: () => Promise<void>;
}) {
  const [studentInput, setStudentInput] = useState(
    String(initial?.email || initial?.student_id || ""),
  );
  const [batchChoice, setBatchChoice] = useState(
    String(initial?.effective_batch_id || ctx.batch || batchOptions[0]?.value || ""),
  );
  const [newBatchNum, setNewBatchNum] = useState("");
  const [batchNumWarn, setBatchNumWarn] = useState<string | null>(null);
  const [reason, setReason] = useState(String(initial?.reason || ""));
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);

  const isAddingBatch = canCreateNewBatch && batchChoice === "__new__";

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    const cleanedStudent = studentInput.trim();
    if (!cleanedStudent) {
      setErr("Enter a university email or student ID.");
      return;
    }
    if (isAddingBatch) {
      const n = Number(newBatchNum);
      if (!newBatchNum || !Number.isInteger(n) || n < 1 || n > 99) {
        setErr("Enter only a valid batch number (1–99), e.g. 21.");
        return;
      }
    }
    setBusy(true);
    setErr(null);
    try {
      if (isAddingBatch) {
        const deptId = ctx.batchInfo?.department_id || ctx.profile.department_id;
        if (!deptId) throw new Error("Could not determine department for the new batch.");
        await rpc("set_batch_override_by_number", {
          target_student_id: cleanedStudent,
          target_department: deptId,
          target_batch_number: Number(newBatchNum),
          target_reason: reason.trim() || null,
        });
      } else {
        await rpc("set_batch_override", {
          target_student_id: cleanedStudent,
          target_batch: batchChoice,
          target_reason: reason.trim() || null,
        });
      }
      await done();
    } catch (error) {
      setErr(error instanceof Error ? error.message : "Could not save batch override.");
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal
      title={initial ? "Edit batch override" : "Add batch override (Re-add)"}
      close={close}
    >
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
        <div className="upcoming-form-group">
          <label>University Email or Student ID</label>
          <input
            value={studentInput}
            onChange={(e) => setStudentInput(e.target.value)}
            placeholder="e.g. ce21045@mbstu.ac.bd or CE21045"
            required
          />
        </div>
        <div className="upcoming-form-group">
          <label>{canCreateNewBatch ? "Effective batch" : "Effective batch (Your batch)"}</label>
          <select
            value={batchChoice}
            onChange={(e) => {
              setBatchChoice(e.target.value);
              setBatchNumWarn(null);
            }}
            required
          >
            {batchOptions.map((o) => (
              <option key={o.value} value={o.value}>
                {o.label}
              </option>
            ))}
            {canCreateNewBatch && (
              <option value="__new__">+ Add new batch</option>
            )}
          </select>
        </div>
        {isAddingBatch && (
          <div className="upcoming-form-group">
            <label>New batch number</label>
            <input
              type="text"
              inputMode="numeric"
              value={newBatchNum}
              onChange={(e) => {
                const raw = e.target.value;
                const digitsOnly = raw.replace(/\D/g, "").slice(0, 2);
                if (raw !== digitsOnly && /\D/.test(raw)) {
                  setBatchNumWarn("Use only the batch number (e.g. 21 — not CSE-21 or Batch 21).");
                } else {
                  setBatchNumWarn(null);
                }
                setNewBatchNum(digitsOnly);
              }}
              placeholder="e.g. 21"
              required
            />
            {batchNumWarn ? (
              <small style={{ color: "#d97706", fontSize: "0.75rem", marginTop: "4px", display: "block" }}>
                {batchNumWarn}
              </small>
            ) : (
              <small style={{ color: "var(--muted)", fontSize: "0.74rem", marginTop: "4px", display: "block" }}>
                Creates the batch automatically and assigns the student when they sign in.
              </small>
            )}
          </div>
        )}
        <div className="upcoming-form-group">
          <label>Reason (optional)</label>
          <input
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            placeholder="e.g. Readmitted from Batch 20"
          />
        </div>
        <button type="submit" className="primary" disabled={busy} style={{ width: "100%" }}>
          {busy ? "Saving…" : initial ? "Save override" : "Add override"}
        </button>
      </form>
    </Modal>
  );
}
function Health({
  data,
  loading,
  refresh,
  retry,
}: {
  data?: Row;
  loading: boolean;
  refresh: () => void;
  retry: (id: string) => Promise<void>;
}) {
  const [error, setError] = useState<unknown>(null);
  if (loading) return <Skeleton />;
  if (!data) return null;
  return (
    <>
      <div className="section-heading">
        <h2>System health</h2>
        <button onClick={refresh}>Refresh</button>
      </div>
      <small>Observed {new Date(data.observed_at).toLocaleString()}</small>
      <div className="health-grid">
        {[
          ["Pending deliveries", data.pending_jobs],
          [
            "Oldest pending notice",
            `${Math.round(data.oldest_pending_notice_seconds)} seconds`,
          ],
          ["Successful sends", data.accepted_sends],
          ["Failures", data.failed_jobs],
          [
            "Database size",
            `${(data.database_bytes / 1024 / 1024).toFixed(1)} MB`,
          ],
        ].map(([label, value]) => (
          <div className="card" key={String(label)}>
            <small>{label}</small>
            <h2>{value}</h2>
          </div>
        ))}
      </div>
      {data.oldest_pending_notice_seconds > 300 && (
        <div className="error">Queue age exceeds five minutes.</div>
      )}
      <div className="card">
        <h3>Hosting & usage snapshot</h3>
        {data.hosting && (
          <>
            <p>
              {Date.now() - new Date(data.hosting.observed_at).getTime() >
              86400000
                ? "Stale provider metrics — refresh before capacity decisions."
                : "Timestamped provider metrics."}
            </p>
            {data.hosting.database_limit_bytes &&
              data.database_bytes / data.hosting.database_limit_bytes > 0.8 && (
                <p className="error">
                  Database usage exceeds 80% of the verified allowance.
                </p>
              )}
            {data.hosting.egress_limit_bytes &&
              data.hosting.egress_bytes / data.hosting.egress_limit_bytes >
                0.8 && (
                <p className="error">
                  Bandwidth usage exceeds 80% of the verified allowance.
                </p>
              )}
          </>
        )}
        {data.hosting ? (
          <pre>{JSON.stringify(data.hosting, null, 2)}</pre>
        ) : (
          <p>Provider metrics unavailable. No verified quota information.</p>
        )}
        <h3>Client receipt states</h3>
        <pre>{JSON.stringify(data.client_states, null, 2)}</pre>
        <h3>Largest tables</h3>
        {data.largest_tables?.map((t: Row) => (
          <p key={t.name}>
            {t.name} · {(t.bytes / 1024 / 1024).toFixed(2)} MB
          </p>
        ))}
      </div>
      <ErrorBox error={error} />
      {data.failed_events?.map((e: Row) => (
        <div className="card person" key={e.id}>
          <span>
            {e.kind} · {e.devices} failed deliveries
          </span>
          <button onClick={() => retry(e.id).catch(setError)}>
            Retry failed deliveries
          </button>
        </div>
      ))}
    </>
  );
}
