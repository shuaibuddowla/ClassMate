"use client";
import { useState, useEffect, useMemo } from "react";
import dynamic from "next/dynamic";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import {
  Plus,
  UserRound,
  Bus,
  ChevronLeft,
  ChevronRight,
  CalendarDays,
  Trash2,
  Clock3,
  Building2,
  Phone,
  MapPin,
  Navigation,
  Menu,
} from "lucide-react";
import {
  KNOWN_BUS_INFO,
  MBSTU_BUS_SCHEDULES,
  type MbstuBusSchedule,
  buildOffDayBusSchedules,
  computeNextDeparture,
  getTangailMinutes,
  getScheduleRemaining,
  normalizeBusId,
  parseScheduleTimeToMinutes,
  sanitizeBusScheduleMap,
  toBengaliDigits,
} from "@/lib/transit-data";
import { supabase, rpc, rows, type Row } from "@/lib/api";
import StudentAttendanceDashboard from "./student-attendance";
import { useAcademic } from "@/lib/queries";
import {
  busKind,
  classesClosed,
  dateKey,
  dhakaToday,
  formatTime,
  monthCells,
  parseDate,
  scopesFor,
} from "@/lib/calendar";
import { formatYearSemester } from "@/lib/academic-term";
import type { Context } from "./app";
import { Empty, ErrorBox, Form, Modal, Skeleton, Confirm } from "./ui";

const Lottie = dynamic(
  () => import("lottie-react").then((mod) => mod.Lottie),
  { ssr: false },
);

function HolidayLottie({
  name,
  fallbackEmoji,
}: {
  name: string;
  fallbackEmoji: string;
}) {
  const [data, setData] = useState<object | null>(null);

  useEffect(() => {
    let active = true;
    fetch(`/animations/${name}.json`)
      .then((res) => {
        if (!res.ok) throw new Error("Failed to load animation");
        return res.json();
      })
      .then((json) => {
        if (active) setData(json);
      })
      .catch((err) => {
        console.error("Failed to load Lottie animation", err);
        if (active) setData(null);
      });
    return () => {
      active = false;
    };
  }, [name]);

  if (!data) {
    return (
      <span style={{ fontSize: "3rem", display: "inline-block", lineHeight: 1 }}>
        {fallbackEmoji}
      </span>
    );
  }

  return (
    <div
      style={{
        width: 170,
        height: 170,
        margin: "0 auto",
        display: "flex",
        alignItems: "center",
        justifyContent: "center",
      }}
    >
      <Lottie
        src={data}
        autoplay={true}
        loop={true}
        style={{ width: "100%", height: "100%" }}
      />
    </div>
  );
}

function getTimetableAnimation(closureTitle?: string | null, isWeekend?: boolean) {
  const text = (closureTitle || "").toLowerCase();

  if (
    [
      "eid",
      "ramadan",
      "romjan",
      "fitr",
      "azha",
      "adho",
      "barat",
      "meraj",
      "qadr",
      "ashura",
      "hijri",
      "muharram",
      "fateha",
      "milad",
      "ঈদ",
      "রমজান",
      "মিরাজ",
      "বরাত",
      "কদর",
      "আশুরা",
      "ফাতেহা",
      "মিলাদুন্নবী",
      "সোম্বা",
    ].some((k) => text.includes(k))
  ) {
    return { name: "eid", emoji: "🌙" };
  }
  if (
    [
      "puja",
      "pooja",
      "durga",
      "saraswati",
      "kali",
      "diwali",
      "deepavali",
      "janmashtami",
      "dashami",
      "navami",
      "bijoya",
      "shivratri",
      "purnima",
      "buddha",
      "পূজা",
      "দুর্গা",
      "সরস্বতী",
      "জন্মাষ্টমী",
      "লক্ষ্মী",
      "বুদ্ধপূর্ণিমা",
    ].some((k) => text.includes(k))
  ) {
    return { name: "puja", emoji: "🪔" };
  }
  if (
    [
      "vacation",
      "break",
      "recess",
      "summer",
      "winter",
      "autumn",
      "spring",
      "অবকাশ",
      "ছুটি",
    ].some((k) => text.includes(k))
  ) {
    return { name: "vacation", emoji: "🏖️" };
  }
  if (
    [
      "independence",
      "victory",
      "language",
      "ekushey",
      "21st february",
      "21 february",
      "mourning",
      "revolution",
      "bangabandhu",
      "shaheed",
      "national",
      "may day",
      "labor",
      "martyrs",
      "uprising",
      "স্বাধীনতা",
      "বিজয়",
      "মাতৃভাষা",
      "শহিদ",
      "গণঅভ্যুত্থান",
      "ভাসানী",
      "বুদ্ধিজীবী",
    ].some((k) => text.includes(k))
  ) {
    return { name: "national", emoji: "🌺" };
  }
  if (
    ["weekend", "weekly", "শুক্রবার", "শনিবার"].some((k) => text.includes(k)) ||
    isWeekend
  ) {
    return { name: "weekend", emoji: "☕" };
  }
  return { name: "celebration", emoji: "🎉" };
}

const weekdays = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"];

function parseTimeToMinutes(t?: string): number {
  if (!t) return 0;
  const parts = t.trim().split(":");
  const h = parseInt(parts[0] || "0", 10);
  const m = parseInt(parts[1] || "0", 10);
  return (isNaN(h) ? 0 : h) * 60 + (isNaN(m) ? 0 : m);
}

function dhakaNowTime() {
  return new Intl.DateTimeFormat("en-GB", {
    timeZone: "Asia/Dhaka",
    hour: "2-digit",
    minute: "2-digit",
    hour12: false,
  }).format(new Date());
}

export function dhakaHour(): number {
  try {
    const parts = new Intl.DateTimeFormat("en-GB", {
      timeZone: "Asia/Dhaka",
      hour: "numeric",
      hour12: false,
    }).formatToParts(new Date());
    const val = parts.find((p) => p.type === "hour")?.value;
    return val ? parseInt(val, 10) : new Date().getHours();
  } catch {
    return new Date().getHours();
  }
}

export function defaultTeacherGreeting(hour = dhakaHour()): { greeting: string; eyebrow: string } {
  if (hour >= 5 && hour <= 11) return { greeting: "Good morning, Sir", eyebrow: "TEACHING SCHEDULE" };
  if (hour >= 12 && hour <= 14) return { greeting: "Good noon, Sir", eyebrow: "TEACHING SCHEDULE" };
  if (hour >= 15 && hour <= 17) return { greeting: "Good afternoon, Sir", eyebrow: "TEACHING SCHEDULE" };
  return { greeting: "Good evening, Sir", eyebrow: "TEACHING SCHEDULE" };
}

export function Schedule({ ctx }: { ctx: Context }) {
  const [mode, setMode] = useState("routine"),
    [date, setDate] = useState(dhakaToday()),
    [month, setMonth] = useState(() => parseDate(dhakaToday())),
    [currentTime, setCurrentTime] = useState(dhakaNowTime),
    [busFilter, setBusFilter] = useState<"all" | "campus" | "city">("all"),
    [busRefreshTick, setBusRefreshTick] = useState(0),
    [mbstuLiveKind, setMbstuLiveKind] = useState<"office_open" | "closed" | null>(() => {
      if (typeof window !== "undefined") {
        try {
          const saved = localStorage.getItem("classmate_mbstu_bus_live_kind");
          if (saved === "office_open" || saved === "closed") return saved;
        } catch (_) {}
      }
      return null;
    }),
    [mbstuSchedules, setMbstuSchedules] = useState<Record<string, MbstuBusSchedule>>(() => {
      if (typeof window !== "undefined") {
        try {
          const cached = localStorage.getItem("classmate_mbstu_bus_schedules");
          if (cached) {
            const clean = sanitizeBusScheduleMap(JSON.parse(cached));
            if (Object.keys(clean).length > 0) return clean;
          }
        } catch (_) {}
      }
      return MBSTU_BUS_SCHEDULES;
    }),
    [mbstuTypedSchedules, setMbstuTypedSchedules] = useState<Partial<Record<"office_open" | "closed", Record<string, MbstuBusSchedule>>>>(() => {
      if (typeof window === "undefined") return {};
      const out: Partial<Record<"office_open" | "closed", Record<string, MbstuBusSchedule>>> = {};
      for (const k of ["office_open", "closed"] as const) {
        try {
          const raw = localStorage.getItem(`classmate_mbstu_bus_schedules_${k}`);
          if (raw) {
            const clean = sanitizeBusScheduleMap(JSON.parse(raw));
            if (Object.keys(clean).length > 0) out[k] = clean;
          }
        } catch (_) {}
      }
      return out;
    }),
    [mbstuLiveSynced, setMbstuLiveSynced] = useState<boolean>(false),
    [editing, setEditing] = useState<Row | null>(null),
    [periodModalTab, setPeriodModalTab] = useState<"single" | "json">("single"),
    [event, setEvent] = useState<Row | null>(null),
    [deleting, setDeleting] = useState<Row | null>(null);
  const qc = useQueryClient();

  const attendanceSessions = useQuery({
    queryKey: [ctx.user, ctx.batch, "attendance-sessions"],
    queryFn: async () => {
      try {
        const data = await rpc<Array<{
          session_id: string;
          routine_slot_id: string;
          semester_course_id: string;
          started_at: string;
          status: string;
          present_count: number;
        }>>("active_attendance_sessions", { target_batch: ctx.batch });

        const map: Record<string, Row> = {};
        for (const item of data || []) {
          map[item.routine_slot_id] = {
            id: item.session_id,
            routine_slot_id: item.routine_slot_id,
            semester_course_id: item.semester_course_id,
            started_at: item.started_at,
            status: item.status,
            present_count: Number(item.present_count || 0),
          };
        }
        return map;
      } catch {
        const { data } = await supabase()
          .schema("classmate")
          .from("attendance_sessions")
          .select("id, routine_slot_id, started_by, started_at, status")
          .eq("status", "open");
        const map: Record<string, Row> = {};
        for (const item of data || []) {
          map[item.routine_slot_id] = item;
        }
        return map;
      }
    },
    refetchInterval: 3_000,
  });

  const sessionCounts = useQuery({
    queryKey: [ctx.user, ctx.batch, "attendance-counts", attendanceSessions.data],
    enabled: Boolean(
      attendanceSessions.data && Object.keys(attendanceSessions.data).length > 0,
    ),
    queryFn: async () => {
      const counts: Record<string, number> = {};
      for (const sess of Object.values(attendanceSessions.data || {})) {
        if (typeof (sess as any).present_count === "number") {
          counts[(sess as any).id] = (sess as any).present_count;
        }
      }
      return counts;
    },
    refetchInterval: 3_000,
  });

  useEffect(() => {
    if (mode !== "bus") return;
    let active = true;

    const syncMbstuLive = async () => {
      try {
        const res = await fetch("https://transport.mbstu.ac.bd/api/bus-schedule/", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ status: "success" }),
        });
        if (res.ok) {
          const json = await res.json();
          if (json.status === "success" && Array.isArray(json.data) && active) {
            const currentMin = getTangailMinutes();
            const updated: Record<string, MbstuBusSchedule> = {};
            const msg = String(json.message || "").toLowerCase();
            const detectedKind: "office_open" | "closed" =
              msg.includes("off") || msg.includes("closed") || msg.includes("holiday")
                ? "closed"
                : "office_open";

            json.data.forEach((b: any) => {
              const busNo = normalizeBusId(String(b.busNo || ""));
              if (!busNo) return;
              const campusList = Array.isArray(b.campusToDistrict) ? b.campusToDistrict : [];
              const cityList = Array.isArray(b.districtToCampus) ? b.districtToCampus : [];
              const nextFrom = computeNextDeparture(campusList, currentMin);
              const nextTo = computeNextDeparture(cityList, currentMin);

              updated[busNo] = {
                busId: busNo,
                nameBn:
                  String(b.busName || "").trim() ||
                  MBSTU_BUS_SCHEDULES[busNo]?.nameBn ||
                  KNOWN_BUS_INFO[busNo]?.nameBn ||
                  busNo,
                fromCampus: nextFrom.str,
                toCampus: nextTo.str,
                fromCampusMin: nextFrom.min,
                toCampusMin: nextTo.min,
                campusToDistrict: campusList,
                districtToCampus: cityList,
                pilotContact: String(b.pilotContact || "").trim(),
              };
            });

            const cleanUpdated = sanitizeBusScheduleMap(updated);
            setMbstuSchedules(cleanUpdated);
            setMbstuLiveKind(detectedKind);
            setMbstuTypedSchedules((prev) => ({ ...prev, [detectedKind]: cleanUpdated }));
            setMbstuLiveSynced(true);
            try {
              localStorage.setItem("classmate_mbstu_bus_schedules", JSON.stringify(cleanUpdated));
              localStorage.setItem(`classmate_mbstu_bus_schedules_${detectedKind}`, JSON.stringify(cleanUpdated));
              localStorage.setItem("classmate_mbstu_bus_live_kind", detectedKind);
            } catch (_) {}
          }
        }
      } catch (err) {
        console.warn("MBSTU bus-schedule sync fallback:", err);
      }
    };

    syncMbstuLive();
    const interval = setInterval(syncMbstuLive, 60_000);
    return () => {
      active = false;
      clearInterval(interval);
    };
  }, [mode, busRefreshTick]);

  useEffect(() => {
    const channel = supabase()
      .channel("web:schedule-listener")
      .on(
        "postgres_changes",
        { event: "*", schema: "classmate", table: "attendance_sessions" },
        () => attendanceSessions.refetch(),
      )
      .on(
        "postgres_changes",
        { event: "*", schema: "classmate", table: "attendance_records" },
        () => sessionCounts.refetch(),
      )
      .on(
        "postgres_changes",
        { event: "*", schema: "classmate", table: "routine_slots" },
        () => {
          routine.refetch();
          details.refetch();
        },
      )
      .on(
        "postgres_changes",
        { event: "*", schema: "classmate", table: "academic_calendar_events" },
        () => {
          calendar.refetch();
          details.refetch();
        },
      )
      .on(
        "postgres_changes",
        { event: "*", schema: "classmate", table: "class_changes" },
        () => details.refetch(),
      )
      .on(
        "postgres_changes",
        { event: "*", schema: "classmate", table: "bus_schedules" },
        () => buses.refetch(),
      )
      .subscribe();

    return () => {
      supabase().removeChannel(channel);
    };
  }, []);

  useEffect(() => {
    let lastToday = dhakaToday();
    const handleDayRollover = () => {
      const today = dhakaToday();
      if (today !== lastToday) {
        lastToday = today;
        setDate((prev) => (prev <= lastToday ? today : prev));
        setMonth(parseDate(today));
        qc.invalidateQueries({ queryKey: [ctx.user, ctx.batch] });
      }
      setCurrentTime(dhakaNowTime());
    };
    const timer = setInterval(handleDayRollover, 10_000);
    const onVisibility = () => {
      if (document.visibilityState === "visible") {
        handleDayRollover();
      }
    };
    window.addEventListener("focus", handleDayRollover);
    document.addEventListener("visibilitychange", onVisibility);
    return () => {
      clearInterval(timer);
      window.removeEventListener("focus", handleDayRollover);
      document.removeEventListener("visibilitychange", onVisibility);
    };
  }, [ctx.user, ctx.batch, qc]);
  const isTeacherViewer = ctx.profile.role === "teacher";
  const effectiveCacheBatch = ctx.batch || (isTeacherViewer ? "teacher-all" : "");
  const teacherOfferings = ctx.allTeacherCourses || [];
  const calendar = useAcademic<Row[]>(ctx.user, effectiveCacheBatch, "calendar", () =>
    rows("academic_calendar_events", {}, "*", "start_date", 1000),
  );
  const events = calendar.data || [];
  const routine = useAcademic<Row[]>(
    ctx.user,
    effectiveCacheBatch,
    "routine",
    async () => {
      if (isTeacherViewer) {
        if (!teacherOfferings.length) return [];
        const slots = await rows(
          "routine_slots",
          { semester_course_id: teacherOfferings.map((c) => c.offering_id) },
          "*",
          "start_time",
        );
        return slots.map((s) => ({
          ...s,
          course: teacherOfferings.find((c) => c.offering_id === s.semester_course_id),
        }));
      }
      const catalog = await rpc<Row[]>("batch_timetable_catalog", {
        target_batch: ctx.batch,
      });
      if (!catalog.length) return [];
      const slots = await rows(
        "routine_slots",
        { semester_course_id: catalog.map((c) => c.offering_id) },
        "*",
        "start_time",
      );
      return slots.map((s) => ({
        ...s,
        course: catalog.find((c) => c.offering_id === s.semester_course_id),
      }));
    },
    isTeacherViewer ? ["teacher", teacherOfferings.map((c) => c.offering_id).join(",")] : [],
  );
  const buses = useAcademic<Row[]>(ctx.user, effectiveCacheBatch, "buses", () =>
    rows("bus_schedules", { active: true }, "*", "departure_time"),
  );
  const directoryTeachers = useAcademic<Row[]>(
    ctx.user,
    ctx.batch,
    "directory-teachers",
    () => rpc<Row[]>("batch_teachers_directory", { target_batch: ctx.batch }),
  );
  const details = useAcademic<Row[]>(
    ctx.user,
    effectiveCacheBatch,
    "timetable-details",
    async () => {
      const slots = routine.data || [];
      if (!slots.length) return [];
      if (isTeacherViewer) {
        const byBatch = new Map<string, string[]>();
        for (const s of slots) {
          const bId = s.course?.batch_id || ctx.batch;
          if (!bId) continue;
          const arr = byBatch.get(bId) || [];
          if (!arr.includes(s.semester_course_id)) arr.push(s.semester_course_id);
          byBatch.set(bId, arr);
        }
        const perBatch = await Promise.all(
          Array.from(byBatch.entries()).map(([bId, ids]) =>
            rpc<Row[]>("timetable_details", {
              target_batch: bId,
              target_date: date,
              target_course_ids: ids,
            }).catch(() => []),
          ),
        );
        return perBatch.flat();
      }
      return rpc<Row[]>("timetable_details", {
        target_batch: ctx.batch,
        target_date: date,
        target_course_ids: [...new Set(slots.map((s) => s.semester_course_id))],
      });
    },
    [date, routine.data?.map((s) => s.semester_course_id).join(",") || ""],
  );
  const busPermission = useQuery({
    queryKey: [ctx.user, "bus-permission"],
    queryFn: () => rpc<boolean>("can_edit_bus_schedules"),
  });
  const editable = useQuery({
    queryKey: [
      ctx.user,
      ctx.batch,
      "routine-permissions",
      ctx.courses.map((c) => c.offering_id).join(","),
    ],
    queryFn: async () => {
      const permissions = await Promise.all(
        ctx.courses.map(
          async (c) =>
            [
              c.offering_id,
              await rpc<boolean>("can_manage_routine", {
                target_course: c.offering_id,
              }),
            ] as const,
        ),
      );
      return Object.fromEntries(permissions);
    },
  });
  const weekendDays = ((ctx.batchInfo?.institution as Row)?.weekend_days as number[]) || [4, 5];
  const hasTransit = Boolean((ctx.batchInfo?.institution as Row)?.has_bus_transit ?? true);
  const kind = busKind(date, events, weekendDays),
    day = parseDate(date).getDay(),
    closed = classesClosed(date, events, weekendDays);
  const displayedBusSchedules = useMemo(() => {
    // Live MBSTU Wheels API schedule applies when viewing today AND its schedule
    // type matches the selected date's calendar status (holiday/off-day vs regular).
    if (date === dhakaToday() && mbstuLiveSynced && mbstuLiveKind === kind) {
      return sanitizeBusScheduleMap(mbstuSchedules);
    }
    const cachedForKind = mbstuTypedSchedules[kind];
    if (cachedForKind && Object.keys(cachedForKind).length > 0) {
      return sanitizeBusScheduleMap(cachedForKind);
    }
    if (kind === "closed") {
      return buildOffDayBusSchedules(getTangailMinutes());
    }
    return sanitizeBusScheduleMap(MBSTU_BUS_SCHEDULES);
  }, [date, kind, mbstuLiveKind, mbstuLiveSynced, mbstuSchedules, mbstuTypedSchedules]);
  const busHolidayTitles = useMemo(
    () =>
      events
        .filter(
          (e) =>
            e.start_date <= date &&
            e.end_date >= date &&
            (e.scope === "university" || e.scope === "classes"),
        )
        .map((e) => e.title)
        .filter(Boolean),
    [events, date],
  );

  const showAttendance = false;
  const teacherGreetingQuery = useQuery({
    queryKey: ["teacher_greeting", isTeacherViewer],
    queryFn: async () => {
      return await rpc<{ greeting: string; eyebrow: string; slot: string }>("get_teacher_greeting", {
        client_hour: dhakaHour(),
      });
    },
    enabled: isTeacherViewer,
    staleTime: 60_000,
  });
  const teacherGreeting = teacherGreetingQuery.data || defaultTeacherGreeting();

  const filteredRoutineSlots = useMemo(() => {
    const raw = routine.data || [];
    if (!isTeacherViewer) return raw;
    if (teacherOfferings.length > 0) {
      const allowedIds = new Set(teacherOfferings.map((c) => c.offering_id));
      return raw.filter((s) => allowedIds.has(s.semester_course_id));
    }
    return raw.filter((s) => ctx.courses.some((c) => c.offering_id === s.semester_course_id) || Boolean(editable.data?.[s.semester_course_id]));
  }, [routine.data, isTeacherViewer, teacherOfferings, ctx.courses, editable.data]);

  const entries = filteredRoutineSlots.filter((s) => s.day_of_week === day);

  const isSlotLive = (s: Row) => {
    if (mode !== "routine" || date !== dhakaToday() || closed) return false;
    const detail = details.data?.find((d) => d.semester_course_id === s.semester_course_id);
    if (detail?.cancelled) return false;
    const nowMin = parseTimeToMinutes(currentTime);
    const startMin = parseTimeToMinutes(s.start_time);
    const endMin = parseTimeToMinutes(s.end_time);
    return startMin > 0 && endMin > startMin && startMin <= nowMin && nowMin < endMin;
  };

  const sortedEntries = entries;

  const showCalendar = true;
  useEffect(() => {
    if (isTeacherViewer && mode === "bus") {
      setMode("routine");
    }
  }, [mode, isTeacherViewer]);

  const start = parseDate(date);
  start.setDate(start.getDate() - start.getDay());
  const week = Array.from({ length: 7 }, (_, i) => {
    const d = new Date(start);
    d.setDate(d.getDate() + i);
    return dateKey(d);
  });
  const invalidate = () =>
    qc.invalidateQueries({ queryKey: [ctx.user, ctx.batch] });
  if (isTeacherViewer && !ctx.teacherCoursesLoading && teacherOfferings.length === 0) {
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
            display: "flex",
            flexDirection: "column",
            alignItems: "center",
            gap: "12px",
          }}
        >
          <span
            style={{
              width: "52px",
              height: "52px",
              borderRadius: "14px",
              display: "inline-flex",
              alignItems: "center",
              justifyContent: "center",
              background: "rgba(100, 116, 139, 0.12)",
              color: "var(--muted)",
            }}
          >
            <CalendarDays size={26} />
          </span>
          <h2 style={{ margin: 0, fontSize: "1.25rem", fontWeight: 800, color: "var(--ink)" }}>
            No active timetable
          </h2>
          <p style={{ margin: 0, fontSize: "13.5px", lineHeight: 1.6, color: "var(--muted)" }}>
            You are not currently assigned to any courses in the active semester of any existing batch in ClassMate. Previous and other semesters are hidden until a CR or administrator assigns you to a course.
          </p>
        </div>
      </div>
    );
  }
  return (
    <div className="schedule-screen">
      <div className="schedule-header">
        <div className="page-heading">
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
            <div>
              {mode === "calendar" ? (
                <span className="eyebrow">ACADEMIC SCHEDULE</span>
              ) : mode === "bus" ? (
                <span className="eyebrow">MBSTU WHEELS · LIVE SYNC</span>
              ) : null}
              {mode === "calendar" ? (
                <h1>Academic calendar</h1>
              ) : mode === "bus" ? (
                <div className="schedule-date-row">
                  <h1 className="schedule-date-heading">Bus Schedule</h1>
                  {date !== dhakaToday() && (
                    <button
                      type="button"
                      className="today-jump-pill"
                      onClick={() => {
                        const t = dhakaToday();
                        setDate(t);
                        setMonth(parseDate(t));
                      }}
                    >
                      Today
                    </button>
                  )}
                </div>
              ) : (
                <div className="schedule-date-row">
                  <h1 className="schedule-date-heading">
                    <span className="desktop-schedule-label">
                      {parseDate(date).toLocaleDateString("en", {
                        weekday: "long",
                        month: "short",
                        day: "numeric",
                      })}
                    </span>
                    <span className="mobile-schedule-label">
                      {parseDate(date).toLocaleDateString("en", {
                        weekday: "short",
                        month: "short",
                        day: "numeric",
                      })}
                    </span>
                  </h1>
                  {date !== dhakaToday() && (
                    <button
                      type="button"
                      className="today-jump-pill"
                      onClick={() => {
                        const t = dhakaToday();
                        setDate(t);
                        setMonth(parseDate(t));
                      }}
                    >
                      Today
                    </button>
                  )}
                </div>
              )}
            </div>
          </div>
          {mode === "routine" &&
            Object.values(editable.data || {}).some(Boolean) && (
              <button className="secondary compact-add-btn" onClick={() => setEditing({})}>
                <Plus size={15} />
                <span className="desktop-schedule-label">Add period</span>
                <span className="mobile-schedule-label">Add</span>
              </button>
            )}
        </div>
        <div className={`segment modes ${!isTeacherViewer && hasTransit ? "" : "two-up"}`}>
          {[
            ["routine", "Class Routine"],
            ...(!isTeacherViewer && hasTransit ? [["bus", "Bus Schedule"]] : []),
            ["calendar", "Calendar"],
          ].map(([id, label]) => (
            <button
              className={mode === id ? "selected" : ""}
              key={id}
              onClick={() => {
                setMode(id);
                if (id === "bus") setBusRefreshTick((t) => t + 1);
              }}
            >
              {label}
            </button>
          ))}
        </div>
        {mode !== "calendar" && (
          <div className="week">
            <button
              className="icon"
              aria-label="Previous week"
              onClick={() => {
                const d = parseDate(date);
                d.setDate(d.getDate() - 7);
                setDate(dateKey(d));
              }}
            >
              <ChevronLeft size={18} />
            </button>
            {week.map((d) => (
              <button
                key={d}
                aria-pressed={d === date}
                className={`day ${d === date ? "selected" : ""} ${classesClosed(d, events, weekendDays) ? "closed" : ""}`}
                onClick={() => setDate(d)}
              >
                <small>{weekdays[parseDate(d).getDay()]}</small>
                <strong>{parseDate(d).getDate()}</strong>
                <i />
              </button>
            ))}
            <button
              className="icon"
              aria-label="Next week"
              onClick={() => {
                const d = parseDate(date);
                d.setDate(d.getDate() + 7);
                setDate(dateKey(d));
              }}
            >
              <ChevronRight size={18} />
            </button>
          </div>
        )}
      </div>
      <ErrorBox error={calendar.error} retry={() => calendar.refetch()} />
      {mode === "calendar" ? (
        <>
          <CalendarPanel
            month={month}
            setMonth={setMonth}
            date={date}
            setDate={setDate}
            events={events}
            routineSlots={filteredRoutineSlots}
            weekendDays={weekendDays}
          />
          {/* Selected Date Class Routine & Events Sync */}
          <div className="card calendar-selected-day-card">
            <div className="calendar-selected-day-header">
              <div>
                <span className="eyebrow">
                  {parseDate(date).toLocaleDateString("en", { weekday: "long" }).toUpperCase()} · {date}
                </span>
                <h3>
                  {classesClosed(date, events, weekendDays)
                    ? "Classes Closed"
                    : `${filteredRoutineSlots.filter((s) => s.day_of_week === parseDate(date).getDay()).length} Classes Scheduled`}
                </h3>
              </div>
              <button
                className="pill-button"
                onClick={() => setMode("routine")}
              >
                Open in Timetable →
              </button>
            </div>
            {classesClosed(date, events, weekendDays) ? (
              <p className="calendar-selected-day-note">
                {events.filter((e) => e.start_date <= date && e.end_date >= date && ["university", "classes"].includes(e.scope)).map((e) => e.title).join(" · ") || "University weekly holiday"}
              </p>
            ) : (
              <div className="calendar-mini-routine">
                {filteredRoutineSlots
                  .filter((s) => s.day_of_week === parseDate(date).getDay())
                  .map((s) => (
                    <div key={s.id} className="calendar-mini-slot">
                      <strong>{formatTime(s.start_time)} – {formatTime(s.end_time)}</strong>
                      <span>{s.course?.course_title || "Course"}</span>
                      {s.room && s.room !== "null" && <small>Room {s.room}</small>}
                    </div>
                  ))}
                {filteredRoutineSlots.filter((s) => s.day_of_week === parseDate(date).getDay()).length === 0 && (
                  <p className="calendar-selected-day-note">No classes scheduled on {parseDate(date).toLocaleDateString("en", { weekday: "long" })}.</p>
                )}
              </div>
            )}
          </div>
          <div className="section-heading calendar-events-heading">
            <h2>Holidays & events</h2>
            {ctx.owner && (
              <button
                className="icon"
                aria-label="Add calendar event"
                onClick={() => setEvent({})}
              >
                <Plus />
              </button>
            )}
          </div>
          <div className="event-list">
            {events
              .filter(
                (e) =>
                  e.start_date <=
                    dateKey(
                      new Date(month.getFullYear(), month.getMonth() + 1, 0),
                    ) &&
                  e.end_date >=
                    dateKey(new Date(month.getFullYear(), month.getMonth(), 1)),
              )
              .map((e) => (
                <button
                  key={e.id}
                  className="card event-row"
                  disabled={!ctx.owner}
                  onClick={() => setEvent(e)}
                >
                  <span className={`event-date ${e.scope}`}>
                    {parseDate(e.start_date).toLocaleDateString("en", {
                      month: "short",
                    })}
                    <strong>{parseDate(e.start_date).getDate()}</strong>
                  </span>
                  <span>
                    <strong>{e.title}</strong>
                    <small>
                      {e.start_date}{" "}
                      {e.end_date !== e.start_date ? `— ${e.end_date}` : ""} ·{" "}
                      {e.scope.replace("_", " ")}
                    </small>
                  </span>
                </button>
              ))}
          </div>
        </>
      ) : (
        <>
          <div className="section-heading schedule-section-heading">
            <h3>
              <span className="mobile-schedule-label">
                {weekdays[day] === "Sun"
                  ? "Sunday"
                  : parseDate(date).toLocaleDateString("en", {
                      weekday: "long",
                    })}
                's schedule
              </span>
              <span className="desktop-schedule-label">
                {parseDate(date).toLocaleDateString("en", {
                  weekday: "long",
                  day: "numeric",
                  month: "short",
                })}
              </span>
            </h3>
            <span>
              {mode === "bus" ? (
                `${Object.keys(displayedBusSchedules).length} buses`
              ) : (
                <>
                  {sortedEntries.length}{" "}
                  <span className="desktop-schedule-label">periods</span>
                  <span className="mobile-schedule-label">classes</span>
                </>
              )}
            </span>
          </div>
          {mode === "routine" && closed ? (
            (() => {
              const holidayTitle =
                events
                  .filter(
                    (e) =>
                      e.start_date <= date &&
                      e.end_date >= date &&
                      ["university", "classes"].includes(e.scope),
                  )
                  .map((e) => e.title)
                  .join(" · ") || "University weekly holiday";
              const isWeekendDay = weekendDays.includes(parseDate(date).getDay());
              const anim = getTimetableAnimation(holidayTitle, isWeekendDay);
              return (
                <Empty
                  illustration={
                    <HolidayLottie
                      name={anim.name}
                      fallbackEmoji={anim.emoji}
                    />
                  }
                  title={
                    isTeacherViewer
                      ? date === dhakaToday()
                        ? "You have no classes today for the selected batch"
                        : "You have no classes on this day for the selected batch"
                      : "No classes today"
                  }
                  body={holidayTitle}
                />
              );
            })()
          ) : (
            <>
              <ErrorBox
                error={mode === "bus" ? null : routine.error}
                retry={() =>
                  mode === "bus" ? null : routine.refetch()
                }
              />
              {(mode === "bus" ? false : routine.isPending) ? (
                <>
                  <Skeleton />
                  <Skeleton />
                </>
              ) : (mode === "bus" ? Object.keys(displayedBusSchedules).length === 0 : sortedEntries.length === 0) ? (
                (() => {
                  const isWeekendDay = weekendDays.includes(parseDate(date).getDay());
                  const anim =
                    mode === "routine"
                      ? getTimetableAnimation(
                          isWeekendDay ? "weekend" : "",
                          isWeekendDay,
                        )
                      : null;
                  return (
                    <Empty
                      illustration={
                        mode === "routine" && anim ? (
                          <HolidayLottie
                            name={anim.name}
                            fallbackEmoji={anim.emoji}
                          />
                        ) : (
                          <span
                            style={{
                              fontSize: "3rem",
                              display: "inline-block",
                              lineHeight: 1,
                            }}
                          >
                            🚌
                          </span>
                        )
                      }
                      title={
                        mode === "routine" && isTeacherViewer
                          ? date === dhakaToday()
                            ? "You have no classes scheduled today"
                            : "You have no classes scheduled on this day"
                          : "Nothing scheduled"
                      }
                      body={
                        mode === "routine" && isTeacherViewer
                          ? "Your assigned courses have no routine slots scheduled on this day."
                          : mode === "routine"
                          ? "Enjoy your free day"
                          : "Schedules will appear here once configured."
                      }
                    />
                  );
                })()
              ) : (
                <>
                  {mode === "bus" ? (
                    <div className="android-bus-list">
                      <div
                        className={`bus-schedule-status-banner ${kind === "closed" ? "is-offday" : "is-regular"}`}
                        role="status"
                      >
                        <span className="bus-schedule-status-dot" aria-hidden="true" />
                        <span className="bus-schedule-status-text">
                          {kind === "closed" ? (
                            <>
                              <strong>Off-day schedule</strong>
                              {busHolidayTitles.length > 0
                                ? ` · ${busHolidayTitles.join(" · ")}`
                                : weekendDays.includes(parseDate(date).getDay())
                                  ? " · Weekend"
                                  : " · Holiday"}
                            </>
                          ) : (
                            <strong>Regular class-day schedule</strong>
                          )}
                        </span>
                        {date === dhakaToday() && mbstuLiveSynced && mbstuLiveKind === kind && (
                          <span className="bus-schedule-live-tag">MBSTU Wheels Live</span>
                        )}
                      </div>
                      {(() => {
                        const defaultOrder = ["SB0001", "SB0002", "SB0003", "SB0005", "SB0009", "SB0010", "SB5442", "SB5448"];
                        const fleetList = Object.values(displayedBusSchedules).sort((a, b) => {
                          const ia = defaultOrder.indexOf(a.busId);
                          const ib = defaultOrder.indexOf(b.busId);
                          if (ia !== -1 && ib !== -1) return ia - ib;
                          if (ia !== -1) return -1;
                          if (ib !== -1) return 1;
                          return a.busId.localeCompare(b.busId);
                        });
                        const currentMin = getTangailMinutes();
                        const isTodaySchedule = date === dhakaToday();

                        const openTransitForBus = (busId: string) => {
                          if (typeof window !== "undefined") {
                            (window as any).__classmateInitialBusId = busId;
                            if ((window as any).__classmateSelectBus) {
                              (window as any).__classmateSelectBus(busId);
                            }
                            window.dispatchEvent(
                              new CustomEvent("classmate-select-bus", {
                                detail: { busId },
                              }),
                            );
                          }
                          if (ctx.transit) {
                            ctx.transit();
                          } else if (typeof window !== "undefined") {
                            window.location.hash = `#transit?bus=${encodeURIComponent(busId)}`;
                          }
                        };

                        const renderDirection = (times: string[], label: string) => {
                          const parsedList = times
                            .map((str) => ({ str: str.trim(), min: parseScheduleTimeToMinutes(str) }))
                            .filter((x): x is { str: string; min: number } => x.min !== null)
                            .sort((a, b) => a.min - b.min);

                          const nextPair = isTodaySchedule
                            ? parsedList.find((x) => x.min !== null && x.min >= currentMin)
                            : parsedList[0];

                          const allDoneToday = isTodaySchedule && parsedList.length > 0 && !nextPair;

                          let badgeText: string | null = null;
                          let badgeType: "next" | "done" | null = null;
                          if (isTodaySchedule && nextPair?.min != null) {
                            const mins = nextPair.min - currentMin;
                            badgeType = "next";
                            badgeText =
                              mins <= 0
                                ? "Now"
                                : mins < 60
                                  ? `Next in ${mins}m`
                                  : `Next in ${Math.floor(mins / 60)}h ${mins % 60}m`;
                          } else if (allDoneToday) {
                            badgeType = "done";
                            badgeText = "Done today";
                          }

                          return (
                            <div className="android-bus-direction">
                              <div className="android-bus-direction-head">
                                <span className="android-bus-direction-label">{label}</span>
                                {badgeText && (
                                  <span className={`android-bus-badge is-${badgeType}`}>
                                    {badgeText}
                                  </span>
                                )}
                              </div>
                              {parsedList.length === 0 ? (
                                <p className="android-bus-empty">No scheduled trips</p>
                              ) : (
                                <div className="android-bus-chips">
                                  {parsedList.map(({ str, min }) => {
                                    const isNext = Boolean(nextPair && str === nextPair.str);
                                    const isPassed = Boolean(
                                      isTodaySchedule && min !== null && min < currentMin,
                                    );
                                    return (
                                      <span
                                        key={str}
                                        className={`android-bus-chip ${
                                          isNext ? "is-next" : isPassed ? "is-passed" : ""
                                        }`}
                                      >
                                        {str}
                                      </span>
                                    );
                                  })}
                                </div>
                              )}
                            </div>
                          );
                        };

                        return fleetList.map((bus) => {
                          const info = KNOWN_BUS_INFO[bus.busId] || {
                            nameBn: bus.nameBn,
                            nameEn: bus.busId,
                            color: "#6366f1",
                            defaultRoute: "",
                          };
                          const busNameBn = bus.nameBn || info.nameBn || bus.busId;
                          const busNameEn = info.nameEn || "";
                          const showSubtitle =
                            Boolean(busNameEn) &&
                            busNameEn.toLowerCase() !== bus.busId.toLowerCase() &&
                            busNameEn.toLowerCase() !== busNameBn.toLowerCase();

                          return (
                            <div
                              className="android-bus-card"
                              key={bus.busId}
                              role="button"
                              tabIndex={0}
                              onClick={() => openTransitForBus(bus.busId)}
                              onKeyDown={(e) => {
                                if (e.key === "Enter" || e.key === " ") {
                                  e.preventDefault();
                                  openTransitForBus(bus.busId);
                                }
                              }}
                            >
                              <div className="android-bus-header">
                                <div className="android-bus-icon">
                                  <Bus size={18} />
                                </div>
                                <div className="android-bus-title-wrap">
                                  <h3 className="android-bus-name">{busNameBn}</h3>
                                  {showSubtitle && (
                                    <p className="android-bus-subtitle">{busNameEn}</p>
                                  )}
                                </div>
                                <button
                                  type="button"
                                  className="android-bus-track-pill"
                                  onClick={(e) => {
                                    e.stopPropagation();
                                    openTransitForBus(bus.busId);
                                  }}
                                >
                                  <MapPin size={13} />
                                  <span>Track</span>
                                </button>
                              </div>

                              <div className="android-bus-divider" />
                              {renderDirection(bus.campusToDistrict || [], "Campus → City")}
                              <div className="android-bus-divider" />
                              {renderDirection(bus.districtToCampus || [], "City → Campus")}
                            </div>
                          );
                        });
                      })()}
                    </div>
                  ) : (
                  <>
                  <div className="schedule-list">
                    {sortedEntries.map((s) => {
                      const detail = details.data?.find(
                        (d) => d.semester_course_id === s.semester_course_id,
                      );
                      const canEdit =
                        mode === "bus"
                          ? busPermission.data
                          : editable.data?.[s.semester_course_id];
                      const isLive = isSlotLive(s);

                      const isLab =
                        s.type === "lab" ||
                        s.type === "practical" ||
                        s.course?.course_type === "lab" ||
                        s.course?.course_type === "practical";
                      const badgeLabel = detail?.cancelled
                        ? "Cancelled"
                        : isLive
                          ? "Live"
                          : isLab
                            ? "Lab"
                            : null;

                      return (
                        <div
                          className={`card routine-card-container ${isLab ? "is-lab" : "is-class"} ${detail?.cancelled ? "cancelled" : ""} ${isLive ? "live-pinned-card" : ""}`}
                          key={s.id}
                        >
                          {isLive && (
                            <div className="live-pinned-banner">
                              <span className="pulse-dot" />
                              <span>LIVE NOW · Ongoing Period</span>
                            </div>
                          )}
                          <div
                            role="button"
                            tabIndex={canEdit ? 0 : undefined}
                            className="schedule-row routine-row"
                            onClick={() => canEdit && setEditing(s)}
                          >
                            <div className="period-time">
                              <strong>
                                <Clock3
                                  className="period-start-icon"
                                  size={16}
                                />
                                <span className="desktop-schedule-label">
                                  {formatTime(s.start_time)}
                                </span>
                                <span className="mobile-schedule-label">
                                  {formatTime(s.start_time).replace(
                                    /\s*[AP]M$/,
                                    "",
                                  )}
                                </span>
                              </strong>
                              <small>
                                <i className="period-end-dot" />
                                {formatTime(s.end_time)}
                              </small>
                            </div>
                            <div className="period-course">
                              <h3>{s.course?.course_title || "Course"}</h3>
                              <p>
                                {(s.teacher_name || detail?.teacher_name || s.course?.teacher_name) &&
                                (s.teacher_name || detail?.teacher_name || s.course?.teacher_name) !== "null" ? (
                                  <span>
                                    <UserRound size={14} />
                                    {s.teacher_name || detail?.teacher_name || s.course?.teacher_name}
                                  </span>
                                ) : null}
                                {s.room && s.room !== "null" ? (
                                  <span>
                                    <Building2 size={14} />
                                    <span className="desktop-schedule-label">
                                      {/^[0-9]/.test(s.room)
                                        ? `Room ${s.room}`
                                        : s.room}
                                    </span>
                                    <span className="mobile-schedule-label">
                                      {String(s.room).replace(/^Room\s+/i, "")}
                                    </span>
                                  </span>
                                ) : null}
                              </p>
                            </div>
                            <div className="period-status">
                              <span
                                className={`period-tag ${detail?.cancelled ? "red" : isLive ? "live" : isLab ? "lab" : "class"}`}
                              >
                                {detail?.cancelled ? (
                                  "Cancelled"
                                ) : isLive ? (
                                  "Live now"
                                ) : isLab ? (
                                  <>
                                    <span className="desktop-schedule-label">Practical / Lab</span>
                                    <span className="mobile-schedule-label">LAB</span>
                                  </>
                                ) : (
                                  "Class"
                                )}
                              </span>
                              <small className="period-duration">
                                <Clock3 size={13} />
                                {Math.max(
                                  0,
                                  parseTimeToMinutes(s.end_time) - parseTimeToMinutes(s.start_time),
                                )}{" "}
                                min
                              </small>
                            </div>
                          </div>
                        </div>
                      );
                    })}
                  </div>
                  </>
                  )}
                </>
              )}
            </>
          )}
        </>
      )}
      {editing && (
        <Modal
          title={
            mode === "bus"
              ? editing.id
                ? "Edit bus"
                : "Add bus"
              : editing.id
                ? "Edit period"
                : "Add period"
          }
          close={() => {
            setEditing(null);
            setPeriodModalTab("single");
          }}
        >
          {mode === "routine" && !ctx.courses.length ? (
            <>
              <p>Configure your batch’s courses first.</p>
              <button onClick={ctx.manage}>Configure courses</button>
            </>
          ) : mode === "bus" ? (
            <Form
              fields={[
                {
                  name: "campus",
                  label: "From campus",
                  type: "time",
                  required: true,
                  value: editing.departure_time?.slice(0, 5),
                },
                {
                  name: "city",
                  label: "From city",
                  type: "time",
                  required: true,
                  value: editing.city_departure_time?.slice(0, 5),
                },
              ]}
              submit={async (d) => {
                await rpc("save_student_bus_schedule", {
                  target_id: editing.id || null,
                  target_kind: kind,
                  target_campus_departure: d.campus,
                  target_city_departure: d.city,
                  target_active: true,
                });
                await invalidate();
                setEditing(null);
              }}
            />
          ) : (
            <>
              {!editing.id && (
                <div className="routine-modal-tabs" role="tablist" aria-label="Add period mode">
                  <button
                    type="button"
                    role="tab"
                    aria-selected={periodModalTab === "single"}
                    className={periodModalTab === "single" ? "active" : ""}
                    onClick={() => setPeriodModalTab("single")}
                  >
                    Single Period
                  </button>
                  <button
                    type="button"
                    role="tab"
                    aria-selected={periodModalTab === "json"}
                    className={periodModalTab === "json" ? "active" : ""}
                    onClick={() => setPeriodModalTab("json")}
                  >
                    Import JSON
                  </button>
                </div>
              )}
              {editing.id || periodModalTab === "single" ? (
                <Form
                  fields={[
                    {
                      name: "course",
                      label: "Course",
                      required: true,
                      value: editing.semester_course_id,
                      options: ctx.courses
                        .filter((c) => editable.data?.[c.offering_id])
                        .map((c) => ({
                          value: c.offering_id,
                          label: `${c.course_code}: ${c.course_title}`,
                        })),
                    },
                    {
                      name: "instructor",
                      label: "Instructor for this class (Optional slot override)",
                      value: editing.teacher_record_id || "",
                      options: [
                        { value: "", label: "-- Default (Course Assigned Teacher) --" },
                        ...(directoryTeachers.data || []).map((t) => ({
                          value: t.id as string,
                          label: `${t.full_name} (${t.designation || "Faculty"}${t.department_code ? ` · ${String(t.department_code).toUpperCase()}` : ""})`,
                        })),
                      ],
                    },
                    {
                      name: "day",
                      label: "Day of week",
                      required: true,
                      value: String(editing.day_of_week ?? day),
                      options: [
                        { value: "0", label: "Sunday" },
                        { value: "1", label: "Monday" },
                        { value: "2", label: "Tuesday" },
                        { value: "3", label: "Wednesday" },
                        { value: "4", label: "Thursday" },
                        { value: "5", label: "Friday" },
                        { value: "6", label: "Saturday" },
                      ],
                    },
                    {
                      name: "start",
                      label: "Starts",
                      type: "time",
                      required: true,
                      value: editing.start_time?.slice(0, 5),
                    },
                    {
                      name: "end",
                      label: "Ends",
                      type: "time",
                      required: true,
                      value: editing.end_time?.slice(0, 5),
                    },
                    { name: "room", label: "Room", value: editing.room },
                  ]}
                  submit={async (d) => {
                    if (d.start >= d.end)
                      throw new Error("End time must be after start time.");
                    const targetDay =
                      d.day !== undefined ? Number(d.day) : (editing.day_of_week ?? day);
                    let slotTeacherRecord: string | null = null;
                    let slotTeacherName: string | null = null;
                    if (d.instructor) {
                      const matched = (directoryTeachers.data || []).find(
                        (t) => t.id === d.instructor,
                      );
                      if (matched) {
                        slotTeacherRecord = matched.id;
                        slotTeacherName = matched.full_name;
                      }
                    }
                    await rpc("save_routine_slot", {
                      target_id: editing.id || null,
                      target_semester_course: d.course,
                      target_day: targetDay,
                      target_start: d.start,
                      target_end: d.end,
                      target_room: d.room,
                      target_teacher_record: slotTeacherRecord,
                      target_teacher_name: slotTeacherName,
                    });
                    await invalidate();
                    setEditing(null);
                    setPeriodModalTab("single");
                  }}
                />
              ) : (
                <RoutineJsonImporter
                  courses={ctx.courses.filter((c) => editable.data?.[c.offering_id])}
                  teachers={directoryTeachers.data || []}
                  existingSlots={routine.data || []}
                  batchLabel={
                    ctx.batchInfo?.label ||
                    `${String(ctx.batchInfo?.departments?.code || "CSE").toUpperCase()} Batch ${ctx.batchInfo?.batch_number || ""}`.trim()
                  }
                  termLabel={
                    Number(ctx.batchInfo?.active_semester_number) > 0
                      ? formatYearSemester(Number(ctx.batchInfo?.active_semester_number))
                      : ctx.batchInfo?.semester_label || "Current Semester"
                  }
                  onImported={async () => {
                    await invalidate();
                    setEditing(null);
                    setPeriodModalTab("single");
                  }}
                />
              )}
            </>
          )}
          {editing.id && (
            <button
              className="text-button danger"
              onClick={() => {
                setDeleting({ ...editing, deleteKind: mode });
                setEditing(null);
              }}
            >
              <Trash2 size={16} />
              Delete
            </button>
          )}
        </Modal>
      )}
      {event && (
        <Modal
          title={event.id ? "Edit event" : "Add calendar event"}
          close={() => setEvent(null)}
        >
          <Form
            fields={[
              {
                name: "target_title",
                label: "Event title",
                required: true,
                value: event.title,
              },
              {
                name: "target_start",
                label: "From",
                type: "date",
                required: true,
                value: event.start_date || date,
              },
              {
                name: "target_end",
                label: "Until",
                type: "date",
                required: true,
                value: event.end_date || date,
              },
              {
                name: "target_scope",
                label: "Calendar effect",
                required: true,
                value: event.scope || "observance",
                options: [
                  {
                    value: "university",
                    label: "University closed (classes + buses)",
                  },
                  { value: "classes", label: "Class holiday" },
                  { value: "observance", label: "Event / observance" },
                  { value: "working_day", label: "Working day override" },
                ],
              },
            ]}
            submit={async (d) => {
              await rpc("save_calendar_event", {
                target_id: event.id || null,
                ...d,
              });
              await invalidate();
              setEvent(null);
            }}
          />
          {event.id && (
            <button
              className="text-button danger"
              onClick={() => {
                setDeleting({ ...event, deleteKind: "calendar" });
                setEvent(null);
              }}
            >
              Delete event
            </button>
          )}
        </Modal>
      )}
      {deleting && (
        <Confirm
          title="Delete this entry?"
          body="This change affects everyone who uses this schedule."
          close={() => setDeleting(null)}
          action={async () => {
            if (deleting.deleteKind === "calendar")
              await rpc("delete_calendar_event", { target_id: deleting.id });
            else if (deleting.deleteKind === "bus")
              await rpc("save_student_bus_schedule", {
                target_id: deleting.id,
                target_kind: deleting.schedule_kind,
                target_campus_departure: deleting.departure_time,
                target_city_departure: deleting.city_departure_time,
                target_active: false,
              });
            else await rpc("delete_routine_slot", { target_id: deleting.id });
            await invalidate();
          }}
        />
      )}
    </div>
  );
}
function CalendarPanel({
  month,
  setMonth,
  date,
  setDate,
  events,
  routineSlots = [],
  weekendDays = [4, 5],
}: {
  month: Date;
  setMonth: (d: Date) => void;
  date: string;
  setDate: (d: string) => void;
  events: Row[];
  routineSlots?: Row[];
  weekendDays?: number[];
}) {
  const year = month.getFullYear();
  const monthIndex = month.getMonth();
  const monthStartKey = useMemo(() => dateKey(new Date(year, monthIndex, 1)), [year, monthIndex]);
  const monthEndKey = useMemo(() => dateKey(new Date(year, monthIndex + 1, 0)), [year, monthIndex]);
  const monthEvents = useMemo(
    () => events.filter((e) => e.start_date <= monthEndKey && e.end_date >= monthStartKey),
    [events, monthStartKey, monthEndKey]
  );
  const count = monthEvents.length;
  const cells = useMemo(() => monthCells(year, monthIndex), [year, monthIndex]);
  const routineDays = useMemo(
    () => new Set(routineSlots.map((s) => Number(s.day_of_week))),
    [routineSlots]
  );
  return (
    <section className="calendar-surface">
      <div className="calendar-heading">
        <div className="scenery" aria-hidden="true">
          <i />
          <b />
          <span />
        </div>
        <span className="eyebrow">{year}</span>
        <h2>{month.toLocaleDateString("en", { month: "long" })}</h2>
        <p>{count} {count === 1 ? "event" : "events"} this month</p>
        <div className="calendar-controls">
          <button
            className="today"
            onClick={() => {
              setDate(dhakaToday());
              setMonth(parseDate(dhakaToday()));
            }}
          >
            <CalendarDays size={17} />
            Today
          </button>
          <div>
            <button
              className="circle"
              aria-label="Previous month"
              onClick={() =>
                setMonth(new Date(year, monthIndex - 1, 1))
              }
            >
              <ChevronLeft />
            </button>
            <button
              className="circle"
              aria-label="Next month"
              onClick={() =>
                setMonth(new Date(year, monthIndex + 1, 1))
              }
            >
              <ChevronRight />
            </button>
          </div>
        </div>
      </div>
      <div
        className="calendar-grid"
        key={`${year}-${monthIndex}`}
      >
        {weekdays.map((d) => (
          <span key={d} className="weekday">
            {d.toUpperCase()}
          </span>
        ))}
        {cells.map((d, i) => {
          if (!d) return <span key={`empty-${i}`} />;
          const scopes = scopesFor(d, monthEvents);
          const parsed = parseDate(d);
          const dayOfWeek = parsed.getDay();
          const isClosed = classesClosed(d, monthEvents, weekendDays);
          const hasClasses = !isClosed && routineDays.has(dayOfWeek);
          return (
            <button
              key={d}
              className={`date-cell ${date === d ? "selected" : isClosed ? "closed" : ""}`}
              aria-pressed={date === d}
              aria-label={`${d}${isClosed ? ", closed" : ""}`}
              onClick={() => setDate(d)}
            >
              <strong>{parsed.getDate()}</strong>
              <span className="dots">
                {isClosed ? (
                  <i
                    className={
                      scopes.has("classes") && !scopes.has("university")
                        ? "green"
                        : "red"
                    }
                  />
                ) : hasClasses ? (
                  <i className="blue" />
                ) : null}
                {scopes.has("observance") && <i className="event" />}
              </span>
            </button>
          );
        })}
      </div>
      <div className="legend">
        <span>
          <i className="blue" />
          Classes
        </span>
        <span>
          <i className="red" />
          Closed
        </span>
        <span>
          <i className="green" />
          Class holiday
        </span>
        <span>
          <i className="event" />
          Event
        </span>
      </div>
    </section>
  );
}

function getOverallNextDeparture(
  schedules: Record<string, MbstuBusSchedule>,
  direction: "campus" | "city",
  currentMin: number,
): { timeStr: string; busName: string; busId: string; diffMin: number; remainingText: string } | null {
  const allDepartures: Array<{ timeStr: string; min: number; busName: string; busId: string }> = [];
  Object.values(schedules).forEach((bus) => {
    const times = direction === "campus" ? bus.campusToDistrict : bus.districtToCampus;
    (times || []).forEach((t) => {
      const min = parseScheduleTimeToMinutes(t);
      if (min !== null) {
        allDepartures.push({
          timeStr: t,
          min,
          busName: bus.nameBn || bus.busId,
          busId: bus.busId,
        });
      }
    });
  });
  if (allDepartures.length === 0) return null;
  allDepartures.sort((a, b) => a.min - b.min);
  const upcoming = allDepartures.find((d) => d.min >= currentMin) || allDepartures[0];
  const rem = getScheduleRemaining(upcoming.min, Date.now());
  return {
    timeStr: upcoming.timeStr,
    busName: upcoming.busName,
    busId: upcoming.busId,
    diffMin: rem.diffMin,
    remainingText: rem.text,
  };
}

function isDeparturePast(timeStr: string, currentMin: number): boolean {
  const m = parseScheduleTimeToMinutes(timeStr);
  if (m === null) return false;
  return m < currentMin;
}

function BusHero({
  mbstuSchedules,
  date,
  kind,
  liveSynced,
}: {
  mbstuSchedules: Record<string, MbstuBusSchedule>;
  date: string;
  kind: string;
  liveSynced: boolean;
}) {
  const isToday = date === dhakaToday();
  const currentMin = getTangailMinutes();

  const nextCampus = getOverallNextDeparture(mbstuSchedules, "campus", currentMin);
  const nextCity = getOverallNextDeparture(mbstuSchedules, "city", currentMin);

  return (
    <div className="bus-hero">
      <div className="bus-hero-top-row">
        <span className="bus-hero-sync-pill">
          <span className="pulse-dot" />
          {liveSynced ? "MBSTU Wheels লাইভ সিঙ্কড" : "MBSTU Wheels অটো-রুটিন"} · ৮টি বাস
        </span>
        <button
          type="button"
          className="bus-hero-radar-btn"
          onClick={() => {
            window.location.hash = "transit";
          }}
        >
          <Navigation size={14} />
          <span>লাইভ জিপিএস ট্র্যাকার</span>
        </button>
      </div>

      <div className="bus-hero-main-title">
        <h2>মাভাবিপ্রবি সেন্ট্রাল বাস সার্ভিস</h2>
        <p className="bus-hero-sub">
          {kind === "closed"
            ? "ছুটির দিনের বিশেষ পরিবহন সেবা"
            : "বিশ্ববিদ্যালয় পরিবহন পুলের নিয়মিত দৈনিক বাস সময়সূচি"}
        </p>
      </div>

      <div className="bus-hero-next-grid">
        <div className="bus-hero-stat-card">
          <small>🏛️ ক্যাম্পাস হতে পরবর্তী প্রস্থান</small>
          <h3>{nextCampus?.timeStr || "সেবা শেষ"}</h3>
          {nextCampus && (
            <div className="bus-hero-stat-meta">
              <span className="bus-hero-bus-tag">{nextCampus.busName}</span>
              <span className="bus-hero-remaining">
                {isToday ? nextCampus.remainingText : "রুটিন সময়"}
              </span>
            </div>
          )}
        </div>

        <div className="bus-hero-stat-card">
          <small>🏙️ শহর (নিরালা) হতে পরবর্তী প্রস্থান</small>
          <h3>{nextCity?.timeStr || "সেবা শেষ"}</h3>
          {nextCity && (
            <div className="bus-hero-stat-meta">
              <span className="bus-hero-bus-tag">{nextCity.busName}</span>
              <span className="bus-hero-remaining">
                {isToday ? nextCity.remainingText : "রুটিন সময়"}
              </span>
            </div>
          )}
        </div>
      </div>

      <Bus className="hero-bus" aria-hidden="true" />
    </div>
  );
}

const DAY_NAMES = [
  "Sunday",
  "Monday",
  "Tuesday",
  "Wednesday",
  "Thursday",
  "Friday",
  "Saturday",
];

function parseDayIndex(raw: string): number | null {
  const s = raw.trim().toLowerCase();
  const idx = DAY_NAMES.findIndex(
    (d) => d.toLowerCase() === s || d.slice(0, 3).toLowerCase() === s.slice(0, 3),
  );
  if (idx !== -1) return idx;
  const n = Number(s);
  if (Number.isInteger(n) && n >= 0 && n <= 6) return n;
  return null;
}

function normalizeTimeTo24h(raw?: string | null): string | null {
  if (!raw) return null;
  const s = String(raw).trim().toUpperCase();
  const m24 = /^(\d{1,2}):(\d{2})(?::\d{2})?$/.exec(s);
  if (m24) {
    const h = Number(m24[1]);
    const min = Number(m24[2]);
    if (h >= 0 && h <= 23 && min >= 0 && min <= 59) {
      return `${String(h).padStart(2, "0")}:${String(min).padStart(2, "0")}`;
    }
  }
  const m12 = /^(\d{1,2}):(\d{2})\s*(AM|PM)$/.exec(s);
  if (m12) {
    let h = Number(m12[1]);
    const min = Number(m12[2]);
    if (h >= 1 && h <= 12 && min >= 0 && min <= 59) {
      if (m12[3] === "AM") h = h === 12 ? 0 : h;
      else h = h === 12 ? 12 : h + 12;
      return `${String(h).padStart(2, "0")}:${String(min).padStart(2, "0")}`;
    }
  }
  return null;
}

function normKey(v?: string | null): string {
  return String(v || "")
    .toUpperCase()
    .replace(/[^A-Z0-9]/g, "");
}

function stripJsonFences(raw: string): string {
  return raw
    .trim()
    .replace(/^```(?:json)?\s*/i, "")
    .replace(/\s*```$/, "")
    .trim();
}

interface ParsedRoutineSlot {
  key: string;
  day: number;
  dayName: string;
  start: string | null;
  end: string | null;
  room: string;
  rawCourse: string;
  courseId: string | null;
  courseLabel: string;
  teacherId: string | null;
  teacherName: string | null;
  status: "ready" | "warning" | "error";
  note: string;
  included: boolean;
}

function RoutineJsonImporter({
  courses,
  teachers,
  existingSlots,
  batchLabel,
  termLabel,
  onImported,
}: {
  courses: Row[];
  teachers: Row[];
  existingSlots: Row[];
  batchLabel: string;
  termLabel: string;
  onImported: () => Promise<void>;
}) {
  const [rawJson, setRawJson] = useState("");
  const [saveMode, setSaveMode] = useState<"merge" | "replace">("merge");
  const [confirmReplace, setConfirmReplace] = useState(false);
  const [excluded, setExcluded] = useState<Record<string, boolean>>({});
  const [copied, setCopied] = useState<"prompt" | "template" | "current" | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [progress, setProgress] = useState<string | null>(null);

  const buildTemplate = () => {
    const sampleA = courses[0]?.course_code || "CSE2101";
    const sampleB = courses[1]?.course_code || sampleA;
    const obj = {
      days: {
        Sunday: [
          { course: sampleA, start: "08:30", end: "09:50", room: "Gallery 1", instructor: "" },
          { course: sampleB, start: "10:00", end: "11:20", room: "Room 302", instructor: "" },
        ],
        Monday: [
          { course: sampleB, start: "11:30", end: "12:50", room: "Lab 1", instructor: "" },
        ],
      },
    };
    return JSON.stringify(obj, null, 2);
  };

  const buildAiPrompt = () => {
    const courseLines =
      courses.length > 0
        ? courses
            .map(
              (c) =>
                `- ${c.course_code}: ${c.course_title}${
                  c.teacher_name ? ` (Default teacher: ${c.teacher_name})` : ""
                }`,
            )
            .join("\n")
        : "- (Use the exact course codes shown in the routine image/PDF)";

    const teacherLines =
      teachers.length > 0
        ? teachers.map((t) => `- ${t.full_name}`).join("\n")
        : "";

    return [
      `You are extracting the weekly class routine for **${batchLabel}** — **${termLabel}** from the attached routine image or PDF.`,
      ``,
      `Carefully read ONLY the rows/columns belonging to **${termLabel}** (ignore other years/semesters if multiple are shown in the same image/PDF).`,
      ``,
      `### Allowed Courses for This Batch & Term`,
      courseLines,
      ...(teacherLines
        ? [``, `### Faculty / Teacher Directory (match names accurately when visible)`, teacherLines]
        : []),
      ``,
      `### Extraction Rules`,
      `1. Extract all 7 days of the week (Sunday through Saturday) that have classes.`,
      `2. If a day is a holiday/off-day (e.g., Thursday, Friday) or has no classes, **omit that day completely** from the JSON.`,
      `3. Use **exact course codes** from the "Allowed Courses" list above for the \`"course"\` field.`,
      `4. Convert all times to **24-hour \`HH:MM\` format** (e.g., \`"08:30"\`, \`"14:00"\`, \`"15:30"\`). Make sure \`"end"\` is always after \`"start"\`.`,
      `5. For lab/sessional classes spanning multiple consecutive slots, combine them into one entry with the full start and end time.`,
      `6. Include \`"room"\` exactly as printed (or \`""\` if not shown).`,
      `7. Include \`"instructor"\` with the teacher's full name if a specific teacher is written on that slot; otherwise leave it as \`""\`.`,
      `8. Do NOT invent classes or modify times. If a cell is blank or illegible, skip it.`,
      `9. Return **ONLY a single valid copyable JSON code block** (no explanation before or after).`,
      ``,
      `### Required JSON Format`,
      "```json",
      buildTemplate(),
      "```",
    ].join("\n");
  };

  const buildCurrentRoutineJson = () => {
    const days: Record<string, Array<{ course: string; start: string; end: string; room: string; instructor?: string }>> = {};
    for (const s of existingSlots) {
      const dName = DAY_NAMES[Number(s.day_of_week)] || "Sunday";
      if (!days[dName]) days[dName] = [];
      days[dName].push({
        course: String(s.course_code || s.course_title || ""),
        start: String(s.start_time || "").slice(0, 5),
        end: String(s.end_time || "").slice(0, 5),
        room: String(s.room || ""),
        ...(s.teacher_record_id && s.teacher_name ? { instructor: String(s.teacher_name) } : {}),
      });
    }
    return JSON.stringify({ days }, null, 2);
  };

  const copyText = async (text: string, kind: "prompt" | "template" | "current") => {
    try {
      await navigator.clipboard.writeText(text);
      setCopied(kind);
      setTimeout(() => setCopied((c) => (c === kind ? null : c)), 1800);
    } catch {
      setError("Could not copy to clipboard.");
    }
  };

  const parsed = useMemo(() => {
    const cleaned = stripJsonFences(rawJson);
    if (!cleaned) return { slots: [] as ParsedRoutineSlot[], parseError: null as string | null };
    let data: any;
    try {
      data = JSON.parse(cleaned);
    } catch (e: any) {
      return { slots: [] as ParsedRoutineSlot[], parseError: e?.message || "Invalid JSON syntax." };
    }

    const daysObj: Record<string, any> =
      data && typeof data === "object" && !Array.isArray(data)
        ? data.days && typeof data.days === "object"
          ? data.days
          : data
        : {};

    const out: ParsedRoutineSlot[] = [];
    let rowIdx = 0;

    for (const [rawDay, entries] of Object.entries(daysObj)) {
      if (rawDay === "available_courses" || rawDay === "notes") continue;
      const dayIdx = parseDayIndex(rawDay);
      if (dayIdx === null || !Array.isArray(entries)) continue;
      for (const item of entries) {
        rowIdx += 1;
        const rawCourse = String(item?.course || item?.course_code || item?.code || item?.title || "").trim();
        const start = normalizeTimeTo24h(item?.start || item?.start_time);
        const end = normalizeTimeTo24h(item?.end || item?.end_time);
        const room = String(item?.room || "").trim();
        const rawInstructor = String(item?.instructor || item?.teacher || "").trim();

        const cNorm = normKey(rawCourse);
        const matchedCourse = courses.find(
          (c) =>
            (cNorm && normKey(c.course_code) === cNorm) ||
            (cNorm && normKey(c.course_title) === cNorm) ||
            (rawCourse &&
              String(c.course_title || "")
                .toLowerCase()
                .includes(rawCourse.toLowerCase())),
        );

        let teacherId: string | null = null;
        let teacherName: string | null = null;
        let teacherWarn = "";
        if (rawInstructor) {
          const tLower = rawInstructor.toLowerCase();
          const matchedTeacher = teachers.find(
            (t) =>
              String(t.full_name || "").toLowerCase() === tLower ||
              String(t.full_name || "").toLowerCase().includes(tLower),
          );
          if (matchedTeacher) {
            teacherId = matchedTeacher.id;
            teacherName = matchedTeacher.full_name;
          } else {
            teacherWarn = `Teacher "${rawInstructor}" not matched (will use default)`;
          }
        }

        let status: "ready" | "warning" | "error" = "ready";
        let note = "Ready";
        if (!matchedCourse) {
          status = "error";
          note = rawCourse ? `Course "${rawCourse}" not found` : "Missing course";
        } else if (!start || !end) {
          status = "error";
          note = "Invalid start/end time";
        } else if (start >= end) {
          status = "error";
          note = "End must be after start";
        } else if (teacherWarn) {
          status = "warning";
          note = teacherWarn;
        }

        const key = `${dayIdx}-${rowIdx}`;
        out.push({
          key,
          day: dayIdx,
          dayName: DAY_NAMES[dayIdx],
          start,
          end,
          room,
          rawCourse,
          courseId: matchedCourse?.offering_id || null,
          courseLabel: matchedCourse
            ? `${matchedCourse.course_code || ""}`.trim() || String(matchedCourse.course_title)
            : rawCourse || "Unknown",
          teacherId,
          teacherName,
          status,
          note,
          included: !excluded[key],
        });
      }
    }

    // Mark overlapping times on the same day as warning
    for (let i = 0; i < out.length; i += 1) {
      const a = out[i];
      if (a.status === "error" || !a.start || !a.end) continue;
      for (let j = i + 1; j < out.length; j += 1) {
        const b = out[j];
        if (b.status === "error" || a.day !== b.day || !b.start || !b.end) continue;
        if (a.start < b.end && b.start < a.end) {
          if (a.status === "ready") {
            a.status = "warning";
            a.note = "Overlaps another slot";
          }
          if (b.status === "ready") {
            b.status = "warning";
            b.note = "Overlaps another slot";
          }
        }
      }
    }

    return { slots: out, parseError: null as string | null };
  }, [rawJson, courses, teachers, excluded]);

  const selectedSlots = parsed.slots.filter((s) => s.included && s.status !== "error");
  const blockingErrors = parsed.slots.filter((s) => s.included && s.status === "error");

  const handleFileUpload = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      setRawJson(String(reader.result || ""));
      setExcluded({});
      setError(null);
    };
    reader.readAsText(file);
    e.target.value = "";
  };

  const handleImport = async () => {
    setError(null);
    if (selectedSlots.length === 0) {
      setError("Paste valid routine JSON with at least one ready period.");
      return;
    }
    if (blockingErrors.length > 0) {
      setError("Fix or uncheck rows with red errors before importing.");
      return;
    }
    if (saveMode === "replace" && !confirmReplace) {
      setError("Please confirm replacing the existing routine.");
      return;
    }
    setBusy(true);
    try {
      if (saveMode === "replace" && existingSlots.length > 0) {
        for (let i = 0; i < existingSlots.length; i += 1) {
          setProgress(`Clearing existing routine (${i + 1}/${existingSlots.length})…`);
          await rpc("delete_routine_slot", { target_id: existingSlots[i].id });
        }
      }
      for (let i = 0; i < selectedSlots.length; i += 1) {
        const s = selectedSlots[i];
        setProgress(`Importing period ${i + 1}/${selectedSlots.length}…`);
        await rpc("save_routine_slot", {
          target_id: null,
          target_semester_course: s.courseId,
          target_day: s.day,
          target_start: s.start,
          target_end: s.end,
          target_room: s.room,
          target_teacher_record: s.teacherId,
          target_teacher_name: s.teacherName,
        });
      }
      setProgress(null);
      await onImported();
    } catch (err: any) {
      setError(err?.message || "Failed to import routine.");
    } finally {
      setBusy(false);
      setProgress(null);
    }
  };

  return (
    <div className="routine-json-importer">
      <div className="routine-json-actions">
        <button
          type="button"
          className="routine-json-chip primary-chip"
          onClick={() => copyText(buildAiPrompt(), "prompt")}
        >
          {copied === "prompt" ? "Copied AI prompt!" : "Copy AI Prompt (for Image/PDF)"}
        </button>
        <button
          type="button"
          className="routine-json-chip"
          onClick={() => copyText(buildTemplate(), "template")}
        >
          {copied === "template" ? "Copied JSON!" : "Copy JSON Only"}
        </button>
        {existingSlots.length > 0 && (
          <button
            type="button"
            className="routine-json-chip"
            onClick={() => copyText(buildCurrentRoutineJson(), "current")}
          >
            {copied === "current" ? "Copied routine!" : "Copy Current Routine"}
          </button>
        )}
        <label className="routine-json-chip routine-json-file">
          Upload .json
          <input type="file" accept=".json,application/json" onChange={handleFileUpload} hidden />
        </label>
      </div>

      <label className="routine-json-textarea-wrap">
        <span>Paste JSON routine (omit off-days like Thursday/Friday)</span>
        <textarea
          rows={6}
          value={rawJson}
          onChange={(e) => {
            setRawJson(e.target.value);
            setExcluded({});
            setError(null);
          }}
          placeholder='{ "days": { "Sunday": [{ "course": "CSE2101", "start": "08:30", "end": "09:50", "room": "Gallery 1" }] } }'
          spellCheck={false}
        />
      </label>

      {parsed.parseError && (
        <div className="routine-json-error">JSON error: {parsed.parseError}</div>
      )}
      {error && <div className="routine-json-error">{error}</div>}

      {parsed.slots.length > 0 && (
        <div className="routine-json-preview">
          <div className="routine-json-preview-head">
            <strong>Preview ({selectedSlots.length} ready)</strong>
            {blockingErrors.length > 0 && (
              <span className="routine-badge error">{blockingErrors.length} error(s)</span>
            )}
          </div>
          <div className="routine-json-table">
            {parsed.slots.map((s) => (
              <label key={s.key} className={`routine-json-row status-${s.status}`}>
                <input
                  type="checkbox"
                  checked={s.included}
                  onChange={(e) =>
                    setExcluded((prev) => ({ ...prev, [s.key]: !e.target.checked }))
                  }
                />
                <span className="rj-day">{s.dayName.slice(0, 3)}</span>
                <span className="rj-time">
                  {s.start || "?"}–{s.end || "?"}
                </span>
                <strong className="rj-course">{s.courseLabel}</strong>
                <span className="rj-room">{s.room || "—"}</span>
                <span className={`routine-badge ${s.status}`} title={s.note}>
                  {s.status === "ready" ? "Ready" : s.status === "warning" ? "Warn" : "Fix"}
                </span>
              </label>
            ))}
          </div>
        </div>
      )}

      <div className="routine-json-mode">
        <label>
          <input
            type="radio"
            name="routineSaveMode"
            checked={saveMode === "merge"}
            onChange={() => {
              setSaveMode("merge");
              setConfirmReplace(false);
            }}
          />
          <span>Merge with existing</span>
        </label>
        <label>
          <input
            type="radio"
            name="routineSaveMode"
            checked={saveMode === "replace"}
            onChange={() => setSaveMode("replace")}
          />
          <span>Replace entire routine</span>
        </label>
      </div>

      {saveMode === "replace" && (
        <label className="routine-json-confirm">
          <input
            type="checkbox"
            checked={confirmReplace}
            onChange={(e) => setConfirmReplace(e.target.checked)}
          />
          <span>
            I confirm replacing all {existingSlots.length} existing period(s) in this routine.
          </span>
        </label>
      )}

      <button
        type="button"
        className="primary"
        style={{ width: "100%" }}
        disabled={busy || selectedSlots.length === 0 || blockingErrors.length > 0}
        onClick={handleImport}
      >
        {busy
          ? progress || "Importing…"
          : `Import ${selectedSlots.length} period${selectedSlots.length === 1 ? "" : "s"}`}
      </button>
    </div>
  );
}
