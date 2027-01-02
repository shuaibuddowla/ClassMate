"use client";
import { useEffect, useRef, useState, type RefObject } from "react";
import {
  useInfiniteQuery,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";
import {
  Bell,
  BellRing,
  CalendarClock,
  FileText,
  Heart,
  MessageCircle,
  MessageSquare,
  MoreVertical,
  Plus,
  Search,
  ExternalLink,
  Link2 as Link,
  Copy,
  Check,
  Languages,
  LoaderCircle,
  ArrowLeft,
  X,
  Image as ImageIcon,
  Palmtree,
  CalendarDays,
  Share2,
  BarChart2,
  ChevronLeft,
  ChevronRight,
  Menu,
  RefreshCw,
  Mic,
  MicOff,
  Sparkles,
} from "lucide-react";
import { WhatsAppText } from "@/lib/whatsapp-formatter";
import { trackEvent } from "@/lib/analytics";
import { edge, rpc, supabase, mutation, openFile, type Row } from "@/lib/api";
import { readAcademic, saveAcademic } from "@/lib/cache";
import { dhakaToday, formatStamp, parseDate, dateKey } from "@/lib/calendar";
import { TinyAsrController, TINYASR_LANGS, type TinyAsrLang } from "@/lib/tinyasr-client";
import type { Context } from "./app";
import { Avatar, Confirm, Empty, ErrorBox, Form, Modal, Skeleton } from "./ui";
import { Comments } from "./notice-comments";

export interface NoticeAttachmentItem {
  id: string;
  url: string;
  fileName: string;
  mimeType: string;
  sizeBytes: number;
  storageKey?: string;
}

const SUPABASE_BASE_URL = (
  process.env.NEXT_PUBLIC_SUPABASE_URL || "https://cbskpifgbdbgdmnnxfrh.supabase.co"
).replace(/\/$/, "");

/** Resolves a notice attachment URL for both Cloudflare R2 (`r2_notice:*`) and legacy Supabase keys. */
export function resolveNoticeAttachmentUrl(storageKey: string): string {
  if (!storageKey) return "";
  if (storageKey.startsWith("r2_notice:")) {
    return `${SUPABASE_BASE_URL}/functions/v1/notice-attachment?key=${encodeURIComponent(storageKey)}`;
  }
  return supabase().storage.from("notice-images").getPublicUrl(storageKey).data?.publicUrl || "";
}

type Page = {
  entries: Row[];
  details: Row;
  attachments?: Record<string, { id: string; url: string; fileName: string; sizeBytes: number }>;
  attachmentsList?: Record<string, NoticeAttachmentItem[]>;
  hasMore: boolean;
};
type NoticeFilter = "all" | "exams" | "cancelled" | "general";

function matchesNoticeFilter(n: Row, filter: NoticeFilter): boolean {
  if (filter === "all") return true;
  const title = String(n.title || "");
  const body = String(n.body || "");
  const isCancelled = Boolean(n.class_change_id) || /\bcancel(led|ed)?\b/i.test(title);
  if (filter === "cancelled") return isCancelled;
  const isExam =
    body.includes("[assessment_id:") ||
    /\b(class test|quiz|exam|assignment|midterm|final|viva|lab test|assessment)\b/i.test(
      `${title} ${body}`,
    );
  if (filter === "exams") return isExam;
  return !isCancelled && !isExam;
}

export function Notices({
  ctx,
  scrollContainer,
}: {
  ctx: Context;
  scrollContainer?: RefObject<HTMLDivElement | null>;
}) {
  const qc = useQueryClient(),
    [search, setSearch] = useState(""),
    [searchOpen, setSearchOpen] = useState(false),
    [composer, setComposer] = useState(false),
    [editing, setEditing] = useState<Row | null>(null),
    [deleting, setDeleting] = useState<Row | null>(null),
    [readers, setReaders] = useState<{ notice: Row; triggerRef?: React.RefObject<HTMLElement | null> } | null>(null),
    [comments, setComments] = useState<Row | null>(null),
    [detailNotice, setDetailNotice] = useState<Row | null>(null),
    [error, setError] = useState<unknown>(null),
    [reminder, setReminder] = useState<Row | null>(null),
    [noticeAssessmentId, setNoticeAssessmentId] = useState<string | null>(null),
    [filter, setFilter] = useState<"all" | "exams" | "cancelled" | "general">("all");
  const searchInputRef = useRef<HTMLInputElement | null>(null);

  const noticeAssessmentQuery = useQuery({
    queryKey: [ctx.user, ctx.batch, "notice-assessment-detail", noticeAssessmentId],
    enabled: !!noticeAssessmentId,
    queryFn: async () => {
      const { data } = await supabase()
        .schema("classmate")
        .from("assessments")
        .select("*")
        .eq("id", noticeAssessmentId!)
        .maybeSingle();
      return data;
    },
  });
  const receiptsEnabled = useQuery({
    queryKey: [ctx.user, "owner-preferences"],
    enabled: ctx.owner,
    queryFn: async () => {
      const res = await rpc<{ read_receipts_enabled?: boolean }>("owner_preferences");
      return res?.read_receipts_enabled ?? true;
    },
  });
  const end = useRef<HTMLDivElement>(null);
  const scrolled = useRef(false);
  useEffect(() => {
    const update = () => {
      scrolled.current = true;
    };
    const root = scrollContainer?.current;
    if (root) {
      root.addEventListener("scroll", update, { passive: true });
      return () => {
        root.removeEventListener("scroll", update);
      };
    } else {
      window.addEventListener("scroll", update, { passive: true });
      return () => {
        window.removeEventListener("scroll", update);
      };
    }
  }, [scrollContainer]);
  const permissions = useQuery({
    queryKey: [
      ctx.user,
      ctx.batch,
      "post-permissions",
      ctx.courses.map((c) => c.offering_id).join(","),
    ],
    queryFn: async () => {
      const general =
        ctx.profile.role !== "teacher"
          ? await rpc<boolean>("can_post", {
              target_batch: ctx.batch,
              target_course: null,
            })
          : false;
      const courses = await Promise.all(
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
      );
      return { general, courses: Object.fromEntries(courses) };
    },
  });
  const feed = useInfiniteQuery({
    queryKey: [
      ctx.user,
      ctx.batch,
      "notices",
      ctx.profile.role === "teacher" ? ctx.selectedCourse?.offering_id || "" : "all",
    ],
    networkMode: "always",
    refetchInterval: ctx.active === false ? false : 30_000,
    initialPageParam: null as Row | null,
    queryFn: async ({ pageParam }): Promise<Page> => {
      if (!navigator.onLine) {
        const cached = readAcademic(ctx.user, ctx.batch, "notices")?.data as
          | Page[]
          | undefined;
        if (!cached) throw new Error("Connect once to sync your notices.");
        const index = pageParam
          ? cached.findIndex((p) =>
              p.entries.some((n) => n.id === pageParam.id),
            ) + 1
          : 0;
        return cached[index]
          ? { ...cached[index], hasMore: index < cached.length - 1 }
          : { entries: [], details: {}, hasMore: false };
      }
      let query = supabase()
        .schema("classmate")
        .from("notices")
        .select(
          "id,title,body,published_at,semester_course_id,author_id,resource_id,class_change_id,poll_id",
        )
        .eq("batch_id", ctx.batch)
        .order("published_at", { ascending: false })
        .order("id", { ascending: false })
        .limit(10);
      if (ctx.profile.role === "teacher") {
        query = query.eq("author_id", ctx.user);
        if (ctx.selectedCourse?.offering_id) {
          query = query.eq("semester_course_id", ctx.selectedCourse.offering_id);
        }
      }
      if (pageParam)
        query = query.or(
          `published_at.lt.${pageParam.published_at},and(published_at.eq.${pageParam.published_at},id.lt.${pageParam.id})`,
        );
      const { data, error } = await query;
      if (error) throw error;
      const entries = data || [],
        noticeIds = entries.map((n) => n.id);

      const [details, attachmentsData] = await Promise.all([
        noticeIds.length
          ? rpc("notice_feed_details", {
              target_ids: noticeIds,
            }).catch((err) => {
              console.warn("notice_feed_details error:", err);
              return {};
            })
          : {},
        noticeIds.length
          ? (async () => {
              try {
                // First try default schema (which now has classmate.notice_attachments view)
                const res = await supabase()
                  .from("notice_attachments")
                  .select("id,notice_id,storage_key,file_name,mime_type,size_bytes")
                  .in("notice_id", noticeIds);
                if (res.data && res.data.length > 0) return res.data as any[];
                // Fallback to explicit public schema
                const resPublic = await supabase()
                  .schema("public")
                  .from("notice_attachments")
                  .select("id,notice_id,storage_key,file_name,mime_type,size_bytes")
                  .in("notice_id", noticeIds);
                return (resPublic.data || []) as any[];
              } catch {
                return [] as any[];
              }
            })()
          : Promise.resolve([]),
      ]);

      const allAtts = [
        ...((details as any)?.attachments || []),
        ...((attachmentsData as any[]) || []),
      ];

      const seenAttIds = new Set<string>();
      const attachmentsListMap: Record<string, NoticeAttachmentItem[]> = {};
      const attachmentMap: Record<
        string,
        { id: string; url: string; fileName: string; sizeBytes: number }
      > = {};

      for (const a of allAtts) {
        if (!a || !a.id || seenAttIds.has(a.id) || !a.notice_id || !a.storage_key) continue;
        seenAttIds.add(a.id);
        const url = resolveNoticeAttachmentUrl(a.storage_key);
        if (!url) continue;

        const item: NoticeAttachmentItem = {
          id: a.id,
          url,
          fileName: a.file_name || "Attachment",
          mimeType: a.mime_type || "image/jpeg",
          sizeBytes: Number(a.size_bytes || 0),
          storageKey: a.storage_key,
        };

        const nid = String(a.notice_id).trim();
        const keys = Array.from(new Set([nid, nid.toLowerCase(), nid.toUpperCase()]));
        for (const k of keys) {
          if (!attachmentsListMap[k]) {
            attachmentsListMap[k] = [];
          }
          if (!attachmentsListMap[k].some((existing) => existing.id === item.id)) {
            attachmentsListMap[k].push(item);
          }

          if (!attachmentMap[k]) {
            attachmentMap[k] = {
              id: a.id,
              url,
              fileName: item.fileName,
              sizeBytes: item.sizeBytes,
            };
          }
        }
      }

      return {
        entries,
        details,
        attachments: attachmentMap,
        attachmentsList: attachmentsListMap,
        hasMore: entries.length === 10,
      };
    },
    getNextPageParam: (last) =>
      last.hasMore ? last.entries.at(-1) : undefined,
    initialData: () => {
      const cached = readAcademic(ctx.user, ctx.batch, "notices");
      return cached?.data?.length
        ? {
            pages: [
              navigator.onLine
                ? cached.data[0]
                : { ...cached.data[0], hasMore: cached.data.length > 1 },
            ],
            pageParams: [null],
          }
        : undefined;
    },
    initialDataUpdatedAt: () => {
      const cached = readAcademic(ctx.user, ctx.batch, "notices");
      // Force network refresh if cached data does not have attachmentsList
      if (!cached?.data?.[0]?.attachmentsList) return 0;
      return cached?.syncedAt || 0;
    },
  });
  useEffect(() => {
    if (feed.data && navigator.onLine)
      saveAcademic(ctx.user, ctx.batch, "notices", feed.data.pages);
  }, [feed.data, ctx.user, ctx.batch]);
  useEffect(() => {
    if (!end.current) return;
    const observer = new IntersectionObserver(
      (entries) => {
        if (
          scrolled.current &&
          !search &&
          entries[0].isIntersecting &&
          feed.hasNextPage &&
          !feed.isFetching &&
          !feed.isFetchNextPageError
        )
          feed.fetchNextPage();
      },
      { rootMargin: "150px", root: scrollContainer?.current || null },
    );
    observer.observe(end.current);
    return () => observer.disconnect();
  }, [
    search,
    feed.hasNextPage,
    feed.isFetching,
    feed.isFetchNextPageError,
    feed.fetchNextPage,
    scrollContainer,
  ]);
  const notices =
    feed.data?.pages
      .flatMap((p) => p.entries)
      .filter((n) => ctx.profile.role !== "teacher" || n.author_id === ctx.user)
      .filter((n, i, a) => a.findIndex((x) => x.id === n.id) === i) || [];
  const details =
    feed.data?.pages.reduce((acc, p) => {
      if (!p?.details) return acc;
      for (const k of Object.keys(p.details)) {
        acc[k] = [...(acc[k] || []), ...(p.details[k] || [])];
      }
      return acc;
    }, {} as Row) || {};
  const attachments =
    feed.data?.pages.reduce((acc, p) => {
      return { ...acc, ...(p.attachments || {}) };
    }, {} as Record<string, { id: string; url: string; fileName: string; sizeBytes: number }>) || {};
  const attachmentsList =
    feed.data?.pages.reduce((acc, p) => {
      return { ...acc, ...(p.attachmentsList || {}) };
    }, {} as Record<string, NoticeAttachmentItem[]>) || {};
  const refresh = () =>
    qc.invalidateQueries({ queryKey: [ctx.user, ctx.batch] });
  async function reaction(n: Row, change: Row) {
    const state =
      details.engagement?.find((x: Row) => x.notice_id === n.id) || {};
    await mutation("notice_reactions", "upsert", {
      profile_id: ctx.user,
      notice_id: n.id,
      liked: state.is_liked || false,
      pinned: state.is_pinned || false,
      reminder_at: state.reminder_at || null,
      ...change,
    });
    await refresh();
  }
  const handleVote = async (pollId: string, optionId: string) => {
    try {
      const allPolls = feed.data?.pages.flatMap((p) => (p.details as any)?.polls || []) || [];
      const targetPoll = allPolls.find((p: Row) => p.poll_id === pollId || p.id === pollId);
      let selectedIds: string[] = [optionId];
      if (targetPoll?.is_multiple_choice) {
        const currentVotes = (targetPoll.options || [])
          .filter((opt: Row) => opt.is_my_vote)
          .map((opt: Row) => opt.id);
        if (currentVotes.includes(optionId)) {
          selectedIds = currentVotes.filter((id: string) => id !== optionId);
        } else {
          selectedIds = [...currentVotes, optionId];
        }
      }
      await rpc("cast_poll_vote", {
        target_poll: pollId,
        selected_option_ids: selectedIds,
      });
      qc.invalidateQueries({ queryKey: [ctx.user, ctx.batch, "notices"] });
    } catch (err: any) {
      alert(err?.message || "Failed to submit vote");
    }
  };

  return (
    <div className="notices-screen">
      <div className="page-heading transparent">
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
            <span className="eyebrow">STAY IN THE LOOP</span>
            <h1>Notices</h1>
            <p>
              {notices.length}
              {feed.hasNextPage ? "+" : ""} updates
            </p>
          </div>
        </div>
        <div className="notice-heading-actions">
          <button
            type="button"
            className={`icon notice-refresh-btn ${feed.isFetching ? "spinning" : ""}`}
            aria-label="Refresh notices"
            title="Refresh notices"
            onClick={() => feed.refetch()}
          >
            <RefreshCw size={17} />
          </button>
          <button
            type="button"
            className={`icon notice-search-toggle ${searchOpen || search ? "active" : ""}`}
            aria-label={searchOpen || search ? "Close search" : "Search notices"}
            title="Search notices"
            aria-expanded={searchOpen || Boolean(search)}
            onClick={() => {
              if (searchOpen || search) {
                setSearch("");
                setSearchOpen(false);
              } else {
                setSearchOpen(true);
                setTimeout(() => searchInputRef.current?.focus(), 0);
              }
            }}
          >
            <Search size={17} />
          </button>
          {(permissions.data?.general ||
            Object.values(permissions.data?.courses || {}).some(Boolean)) && (
            <button className="primary" onClick={() => setComposer(true)}>
              <Plus size={16} />
              Post
            </button>
          )}
        </div>
      </div>
      <label
        className={`search notice-search ${searchOpen || search ? "open" : ""}`}
      >
        <Search size={16} />
        <input
          ref={searchInputRef}
          value={search}
          maxLength={100}
          onChange={(e) => setSearch(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === "Escape") {
              setSearch("");
              setSearchOpen(false);
            }
          }}
          placeholder="Search notices..."
          aria-label="Search notices"
        />
        {(searchOpen || search) && (
          <button
            type="button"
            className="notice-search-clear"
            aria-label="Close search"
            onClick={(e) => {
              e.preventDefault();
              setSearch("");
              setSearchOpen(false);
            }}
          >
            <X size={15} />
          </button>
        )}
      </label>
      <ErrorBox error={error || feed.error} retry={() => feed.refetch()} />
      {feed.isPending ? (
        <>
          <Skeleton />
          <Skeleton />
        </>
      ) : null}
      <div className="notice-list">
        {(() => {
          const filtered = notices
            .filter((n) => matchesNoticeFilter(n, filter))
            .filter((n) =>
              `${n.title} ${n.body}`.toLowerCase().includes(search.toLowerCase()),
            );
          if (!feed.isPending && notices.length > 0 && filtered.length === 0) {
            return (
              <div className="notice-empty-filter">
                <p>No matching notices.</p>
                {(filter !== "all" || search) && (
                  <button
                    type="button"
                    className="notice-filter-reset"
                    onClick={() => {
                      setFilter("all");
                      setSearch("");
                    }}
                  >
                    Show all notices
                  </button>
                )}
              </div>
            );
          }
          const formatNoticeDay = (iso?: string | null) => {
            if (!iso) return "";
            const d = new Date(iso);
            if (!Number.isFinite(d.getTime())) return "";
            const key = d.toLocaleDateString("en-CA", { timeZone: "Asia/Dhaka" });
            const todayKey = new Date().toLocaleDateString("en-CA", { timeZone: "Asia/Dhaka" });
            if (key === todayKey) return "Today";
            const y = new Date();
            y.setDate(y.getDate() - 1);
            const yesterdayKey = y.toLocaleDateString("en-CA", { timeZone: "Asia/Dhaka" });
            if (key === yesterdayKey) return "Yesterday";
            return d.toLocaleDateString("en", {
              timeZone: "Asia/Dhaka",
              month: "short",
              day: "numeric",
              year: d.getFullYear() !== new Date().getFullYear() ? "numeric" : undefined,
            });
          };
          let lastDayLabel = "";
          return filtered.map((n) => {
            const dayLabel = formatNoticeDay(n.published_at);
            const showDayDivider = Boolean(dayLabel && dayLabel !== lastDayLabel);
            lastDayLabel = dayLabel;
            return (
              <div className="notice-feed-item" key={n.id}>
                {showDayDivider && (
                  <div className="notice-day-divider" aria-label={dayLabel}>
                    <span>{dayLabel}</span>
                  </div>
                )}
                <NoticeCard
                  notice={n}
              ctx={ctx}
              batch={ctx.batch}
              search={search}
              poll={details.polls?.find((x: Row) => x.notice_id === n.id)}
              resource={details.resources?.find((x: Row) => x.notice_id === n.id)}
              onVote={handleVote}
              state={
                details.engagement?.find((x: Row) => x.notice_id === n.id) || {}
              }
              read={details.reads?.find((x: Row) => x.notice_id === n.id) || {}}
              previews={(details.previews || [])
                .filter((x: Row) => x.notice_id === n.id && x.profile_id !== n.author_id)
                .filter(
                  (x: Row) =>
                    !(
                      ctx.owner &&
                      receiptsEnabled.data === false &&
                      x.profile_id === ctx.user
                    ),
                )
                .slice(0, 4)}
              editable={
                ctx.owner ||
                (n.author_id === ctx.user &&
                  (n.semester_course_id
                    ? permissions.data?.courses[n.semester_course_id]
                    : permissions.data?.general))
              }
              attachment={attachments[n.id] || attachments[String(n.id).toLowerCase()]}
              attachmentsList={
                attachmentsList[n.id] ||
                attachmentsList[String(n.id).toLowerCase()] ||
                (attachments[n.id] ? [{ ...attachments[n.id], mimeType: "image/jpeg" }] : [])
              }
              onEdit={() => setEditing(n)}
              onDelete={() => setDeleting(n)}
              onOpenDetail={() => setDetailNotice(n)}
              onOpenAssessment={setNoticeAssessmentId}
              onReaders={(triggerRef) => setReaders({ notice: n, triggerRef })}
              onComments={() => setComments(n)}
              onReact={(emoji) => {
                const st = details.engagement?.find((x: Row) => x.notice_id === n.id) || {};
                const currentEmoji = String(st.my_reaction || (st.is_liked ? "❤️" : "") || "");
                const nextEmoji = currentEmoji === emoji ? null : emoji;
                return reaction(n, {
                  liked: nextEmoji !== null,
                  reaction_emoji: nextEmoji,
                }).catch((e) => {
                  setError(e);
                  throw e;
                });
              }}
              onLike={(liked) =>
                reaction(n, { liked, reaction_emoji: liked ? "❤️" : null }).catch((e) => {
                  setError(e);
                  throw e;
                })
              }
              onReminder={() => setReminder(n)}
              markRead={() => {
                // Optimistically clear unread badge in unread-activity query
                qc.setQueryData(
                  [ctx.user, ctx.batch, "unread-activity"],
                  (old: any) => {
                    if (!old) return old;
                    return {
                      ...old,
                      notices: false,
                      notice_count: 0,
                    };
                  },
                );
                rpc("mark_notices_read", { target_ids: [n.id] })
                  .then(() => Promise.all([
                    qc.invalidateQueries({queryKey: [ctx.user, ctx.batch, "notices"]}),
                    qc.invalidateQueries({queryKey: [ctx.user, ctx.batch, "unread-activity"]}),
                  ]))
                  .catch(() => {});
              }}
            />
              </div>
            );
          });
        })()}
      </div>
      {!feed.isPending && !notices.length && (
        <Empty
          title={ctx.profile.role === "teacher" ? "You haven’t posted any notices" : "You’re all caught up"}
          body={ctx.profile.role === "teacher" ? "Try posting your first course notice!" : "Updates for your batch will appear here."}
        />
      )}
      <div ref={end} className="paging">
        {feed.isFetchingNextPage ? (
          <Skeleton />
        ) : feed.hasNextPage ? (
          <button onClick={() => feed.fetchNextPage()}>
            {feed.isFetchNextPageError
              ? "Try loading older notices again"
              : "Load 10 older notices"}
          </button>
        ) : notices.length > 0 ? (
          <small>You’ve reached the beginning.</small>
        ) : null}
      </div>
      {composer && (
        <Modal title="Post a notice" close={() => setComposer(false)}>
          <NoticeComposer
            ctx={ctx}
            allowed={permissions.data}
            done={async (created?: Row) => {
              if (created && created.id) {
                qc.setQueryData(
                  [ctx.user, ctx.batch, "notices"],
                  (old: any) => {
                    if (!old || !old.pages || old.pages.length === 0) return old;
                    const firstPage = old.pages[0];
                    const newEntries = [created, ...firstPage.entries.filter((e: Row) => e.id !== created.id)];
                    const newPages = [
                      { ...firstPage, entries: newEntries },
                      ...old.pages.slice(1),
                    ];
                    return { ...old, pages: newPages };
                  },
                );
              }
              await refresh();
              setComposer(false);
            }}
          />
        </Modal>
      )}
      {editing && (
        <Modal title="Edit notice" close={() => setEditing(null)}>
          <Form
            fields={[
              {
                name: "target_title",
                label: "Title",
                required: true,
                value: editing.title,
              },
              {
                name: "target_body",
                label: "Message",
                type: "textarea",
                value: editing.body,
              },
            ]}
            submit={async (d) => {
              await rpc("edit_notice", { target_id: editing.id, ...d });
              await refresh();
              setEditing(null);
            }}
          />
        </Modal>
      )}
      {deleting && (
        <Confirm
          title="Delete notice?"
          body="This notice will be removed from your batch feed."
          close={() => setDeleting(null)}
          action={async () => {
            await rpc("delete_notice", { target_id: deleting.id });
            await refresh();
          }}
        />
      )}
      {readers && (
        <ReaderList
          notice={readers.notice}
          ctx={ctx}
          receiptsEnabled={receiptsEnabled.data !== false}
          triggerRef={readers.triggerRef}
          close={() => setReaders(null)}
        />
      )}{" "}
      {comments && (
        <Comments notice={comments} ctx={ctx} close={() => setComments(null)} />
      )}{" "}
      {detailNotice && (
        <NoticeDetailModal
          notice={detailNotice}
          resource={details.resources?.find((x: Row) => x.notice_id === detailNotice.id)}
          attachment={attachments[detailNotice.id] || attachments[String(detailNotice.id).toLowerCase()]}
          attachmentsList={
            attachmentsList[detailNotice.id] ||
            attachmentsList[String(detailNotice.id).toLowerCase()] ||
            (attachments[detailNotice.id] ? [{ ...attachments[detailNotice.id], mimeType: "image/jpeg" }] : [])
          }
          close={() => setDetailNotice(null)}
        />
      )}{" "}
      {noticeAssessmentId && (
        <Modal
          title={
            noticeAssessmentQuery.data
              ? `${noticeAssessmentQuery.data.type?.toUpperCase() || "ASSESSMENT"} · ${noticeAssessmentQuery.data.course_code || ""}`
              : "Assessment Details"
          }
          close={() => setNoticeAssessmentId(null)}
        >
          {noticeAssessmentQuery.isLoading ? (
            <div style={{ padding: 24, textAlign: "center" }}>
              <LoaderCircle className="spin" size={24} />
            </div>
          ) : noticeAssessmentQuery.data ? (
            <div style={{ display: "flex", flexDirection: "column", gap: 16 }}>
              <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between" }}>
                <span
                  style={{
                    padding: "4px 10px",
                    borderRadius: 9999,
                    fontSize: "0.75rem",
                    fontWeight: 700,
                    textTransform: "uppercase",
                    background: "rgba(99, 102, 241, 0.12)",
                    color: "var(--accent, #6366f1)",
                    border: "1px solid rgba(99, 102, 241, 0.25)",
                  }}
                >
                  {noticeAssessmentQuery.data.type || "Assessment"}
                </span>
                <span style={{ fontSize: "0.85rem", fontWeight: 600, color: "var(--foreground)" }}>
                  {noticeAssessmentQuery.data.course_code}
                </span>
              </div>

              <div>
                <h3 style={{ fontSize: "1.15rem", fontWeight: 700, margin: "0 0 6px 0", color: "var(--foreground)" }}>
                  {noticeAssessmentQuery.data.title}
                </h3>
                <p style={{ margin: 0, fontSize: "0.88rem", color: "var(--muted)" }}>
                  {noticeAssessmentQuery.data.course_title}
                </p>
              </div>

              <div
                style={{
                  display: "grid",
                  gridTemplateColumns: "1fr 1fr",
                  gap: 10,
                  padding: "12px 14px",
                  borderRadius: 12,
                  background: "var(--surface-variant, rgba(0,0,0,0.03))",
                  border: "1px solid var(--border)",
                  fontSize: "0.85rem",
                }}
              >
                <div>
                  <div style={{ color: "var(--muted)", fontSize: "0.75rem", marginBottom: 2 }}>📅 Deadline</div>
                  <div style={{ fontWeight: 600 }}>
                    {noticeAssessmentQuery.data.deadline_date}{" "}
                    {noticeAssessmentQuery.data.deadline_time ? `at ${noticeAssessmentQuery.data.deadline_time}` : ""}
                  </div>
                </div>
                {noticeAssessmentQuery.data.room && (
                  <div>
                    <div style={{ color: "var(--muted)", fontSize: "0.75rem", marginBottom: 2 }}>📍 Venue</div>
                    <div style={{ fontWeight: 600 }}>
                      {/^\d+$/.test(noticeAssessmentQuery.data.room.trim())
                        ? `Room ${noticeAssessmentQuery.data.room.trim()}`
                        : noticeAssessmentQuery.data.room.trim()}
                    </div>
                  </div>
                )}
              </div>

              {noticeAssessmentQuery.data.syllabus && (
                <div>
                  <div style={{ fontWeight: 600, fontSize: "0.85rem", marginBottom: 6, color: "var(--muted)" }}>
                    Syllabus & Instructions
                  </div>
                  <div
                    style={{
                      padding: "12px 14px",
                      borderRadius: 12,
                      background: "var(--surface-variant, rgba(0,0,0,0.02))",
                      border: "1px solid var(--border)",
                      fontSize: "0.9rem",
                      lineHeight: 1.5,
                      whiteSpace: "pre-wrap",
                    }}
                  >
                    {noticeAssessmentQuery.data.syllabus}
                  </div>
                </div>
              )}

              <button
                type="button"
                className="accent"
                style={{
                  width: "100%",
                  marginTop: 8,
                  padding: "10px 16px",
                  borderRadius: 12,
                  display: "flex",
                  alignItems: "center",
                  justifyContent: "center",
                  gap: 8,
                  fontWeight: 600,
                  cursor: "pointer",
                }}
                onClick={() => {
                  setNoticeAssessmentId(null);
                  window.location.hash = "#upcoming";
                }}
              >
                <CalendarClock size={16} />
                <span>Browse Upcoming Tab</span>
              </button>
            </div>
          ) : (
            <div style={{ padding: 16, textAlign: "center", color: "var(--muted)" }}>
              Assessment details could not be loaded.
            </div>
          )}
        </Modal>
      )}{" "}
      {reminder && (
        <Modal title="Set a reminder" close={() => setReminder(null)}>
          <p>
            Reminders appear while ClassMate Web is open. Browser background
            scheduling is not guaranteed.
          </p>
          <Form
            fields={[
              {
                name: "at",
                label: "Remind me at",
                type: "datetime-local",
                required: true,
                min: new Date(Date.now() + 60_000).toISOString().slice(0, 16),
              },
            ]}
            submit={async (d) => {
              const at = new Date(d.at);
              if (at.getTime() <= Date.now())
                throw new Error("Choose a future time.");
              await reaction(reminder, { reminder_at: at.toISOString() });
              setReminder(null);
            }}
          />
          <button
            className="text-button"
            onClick={async () => {
              try {
                await reaction(reminder, { reminder_at: null });
                setReminder(null);
              } catch (e) {
                setError(e);
              }
            }}
          >
            Remove reminder
          </button>
        </Modal>
      )}
    </div>
  );
}
function NoticeComposer({
  ctx,
  allowed,
  done,
}: {
  ctx: Context;
  allowed?: Row;
  done: (created?: Row) => Promise<void>;
}) {
  const canPostGeneral = ctx.profile.role !== "teacher" && Boolean(allowed?.general);
  const lockedTeacherCourseId =
    ctx.profile.role === "teacher" && !canPostGeneral
      ? ctx.selectedCourse?.offering_id || ""
      : "";
  const allowedCourses = ctx.courses
    .filter((c) => {
      if (lockedTeacherCourseId) return c.offering_id === lockedTeacherCourseId;
      return canPostGeneral || allowed?.courses?.[c.offering_id];
    })
    .sort((a, b) =>
      String(a.course_code || "").localeCompare(String(b.course_code || ""), undefined, {
        numeric: true,
        sensitivity: "base",
      }),
    );

  const [type, setType] = useState<"general" | "cancelled" | "poll">("general");
  const [selectedCourse, setSelectedCourse] = useState<string>(() =>
    !canPostGeneral ? allowedCourses[0]?.offering_id || "" : "",
  );
  const [cancelCourse, setCancelCourse] = useState<string>(
    () => allowedCourses[0]?.offering_id || "",
  );
  const [cancelDate, setCancelDate] = useState<string>(dhakaToday());
  const [showCustomTitle, setShowCustomTitle] = useState(false);
  const [customTitle, setCustomTitle] = useState("");
  const [messageBody, setMessageBody] = useState("");
  const [isListening, setIsListening] = useState(false);
  const [asrLang, setAsrLang] = useState<TinyAsrLang>("en");
  const [asrStatus, setAsrStatus] = useState<string>("");
  const [asrProgress, setAsrProgress] = useState<number | null>(null);
  const [asrPartial, setAsrPartial] = useState<string>("");
  const [asrBusy, setAsrBusy] = useState(false);
  const tinyAsrRef = useRef<TinyAsrController | null>(null);
  const messageBaseRef = useRef<string>("");
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [submitStage, setSubmitStage] = useState<string | null>(null);

  // Multi-image (up to 5) or single PDF attachment state matching Android PostNoticeScreen
  const [attachments, setAttachments] = useState<
    Array<{ file: File; previewUrl: string | null; isPdf: boolean; mimeType: string }>
  >([]);
  const [attachmentError, setAttachmentError] = useState<string | null>(null);
  const [uploadProgress, setUploadProgress] = useState<string | null>(null);
  const photoInputRef = useRef<HTMLInputElement | null>(null);
  const pdfInputRef = useRef<HTMLInputElement | null>(null);
  const recognitionRef = useRef<any>(null);

  useEffect(() => {
    if (!canPostGeneral && !selectedCourse && allowedCourses.length > 0) {
      setSelectedCourse(allowedCourses[0].offering_id);
    }
    if (!cancelCourse && allowedCourses.length > 0) {
      setCancelCourse(allowedCourses[0].offering_id);
    }
  }, [canPostGeneral, allowedCourses.length]);

  useEffect(() => {
    return () => {
      try {
        recognitionRef.current?.stop();
      } catch {}
      try {
        tinyAsrRef.current?.dispose();
      } catch {}
    };
  }, []);

  const toggleVoiceDictation = async () => {
    // Stop active recording (TinyASR or fallback Web Speech)
    if (isListening || asrBusy) {
      setAsrBusy(false);
      setIsListening(false);
      setAsrStatus("Finalizing…");
      try {
        recognitionRef.current?.stop();
      } catch {}
      if (tinyAsrRef.current) {
        const finalText = await tinyAsrRef.current.stop();
        if (finalText) {
          const base = messageBaseRef.current.trim();
          setMessageBody(base ? `${base} ${finalText}` : finalText);
        }
      }
      setAsrPartial("");
      setAsrProgress(null);
      setAsrStatus("");
      return;
    }

    setSubmitError(null);
    setAsrPartial("");
    setAsrProgress(0);
    setAsrBusy(true);
    messageBaseRef.current = messageBody;

    // Primary engine: Telegram's open-source TinyASR (on-device WASM + INT4 + Silero VAD)
    try {
      if (!tinyAsrRef.current) {
        tinyAsrRef.current = new TinyAsrController();
      }
      await tinyAsrRef.current.start(asrLang, {
        onStatus: (status, progress) => {
          setAsrStatus(status);
          setAsrProgress(typeof progress === "number" ? progress : null);
        },
        onTranscript: (committed, partial) => {
          if (committed) {
            const base = messageBaseRef.current.trim();
            setMessageBody(base ? `${base} ${committed}` : committed);
          }
          setAsrPartial(partial);
        },
        onError: (msg) => {
          setSubmitError(`TinyASR: ${msg}`);
          setIsListening(false);
          setAsrBusy(false);
          setAsrStatus("");
          setAsrProgress(null);
        },
      });
      setAsrBusy(false);
      setIsListening(true);
      return;
    } catch (err: any) {
      const msg = String(err?.message || "");
      // If user denied mic permission or has no microphone, show the error immediately
      if (/permission|denied|no microphone|not available/i.test(msg)) {
        setAsrBusy(false);
        setAsrProgress(null);
        setAsrStatus("");
        setSubmitError(msg || "Microphone access is required for voice dictation.");
        return;
      }
      // Otherwise fall back cleanly to browser Web Speech API
      setAsrBusy(false);
      setAsrProgress(null);
      setAsrStatus("Falling back to browser voice…");
    }

    const SpeechRec =
      (window as any).SpeechRecognition || (window as any).webkitSpeechRecognition;
    if (!SpeechRec) {
      setAsrStatus("");
      setSubmitError("Voice dictation could not start in this browser.");
      return;
    }
    try {
      const rec = new SpeechRec();
      rec.continuous = true;
      rec.interimResults = false;
      rec.lang = asrLang === "bn" ? "bn-BD" : "en-US";
      rec.onresult = (ev: any) => {
        let finalChunk = "";
        for (let i = ev.resultIndex; i < ev.results.length; i++) {
          if (ev.results[i].isFinal) {
            finalChunk += ev.results[i][0].transcript + " ";
          }
        }
        if (finalChunk.trim()) {
          setMessageBody((prev) =>
            prev.trim() ? `${prev.trim()} ${finalChunk.trim()}` : finalChunk.trim(),
          );
        }
      };
      rec.onerror = () => {
        setIsListening(false);
        setAsrStatus("");
      };
      rec.onend = () => {
        setIsListening(false);
        setAsrStatus("");
      };
      recognitionRef.current = rec;
      rec.start();
      setAsrStatus("Listening (browser speech)…");
      setIsListening(true);
    } catch {
      setIsListening(false);
      setAsrStatus("");
      setSubmitError("Could not start microphone.");
    }
  };

  const normalizeAttachmentMime = (file: File): string => {
    const raw = (file.type || "").toLowerCase().trim();
    if (["image/jpeg", "image/png", "image/webp", "application/pdf"].includes(raw)) {
      return raw;
    }
    const lower = (file.name || "").toLowerCase();
    if (lower.endsWith(".pdf")) return "application/pdf";
    if (lower.endsWith(".png")) return "image/png";
    if (lower.endsWith(".webp")) return "image/webp";
    if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
    return "";
  };

  const handlePhotosChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    const files = Array.from(e.target.files || []);
    if (!files.length) return;
    setAttachmentError(null);
    if (attachments.some((a) => a.isPdf)) {
      setAttachmentError("Remove the PDF before attaching images.");
      if (photoInputRef.current) photoInputRef.current.value = "";
      return;
    }
    const next = [...attachments];
    for (const file of files) {
      if (next.length >= 5) {
        setAttachmentError("Maximum 5 images allowed per notice.");
        break;
      }
      const mimeType = normalizeAttachmentMime(file);
      if (!["image/jpeg", "image/png", "image/webp"].includes(mimeType)) {
        setAttachmentError("Only JPG, PNG, or WebP images are supported.");
        continue;
      }
      if (file.size < 1) {
        setAttachmentError("The selected image is empty.");
        continue;
      }
      if (file.size > 100 * 1024 * 1024) {
        setAttachmentError("Choose images smaller than 100 MB.");
        continue;
      }
      next.push({ file, previewUrl: URL.createObjectURL(file), isPdf: false, mimeType });
    }
    setAttachments(next);
    if (photoInputRef.current) photoInputRef.current.value = "";
  };

  const handlePdfChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    setAttachmentError(null);
    const mimeType = normalizeAttachmentMime(file);
    if (mimeType !== "application/pdf") {
      setAttachmentError("Only PDF documents are supported here.");
      if (pdfInputRef.current) pdfInputRef.current.value = "";
      return;
    }
    if (file.size < 1) {
      setAttachmentError("The selected PDF file is empty.");
      if (pdfInputRef.current) pdfInputRef.current.value = "";
      return;
    }
    if (file.size > 100 * 1024 * 1024) {
      setAttachmentError("Choose a PDF smaller than 100 MB.");
      if (pdfInputRef.current) pdfInputRef.current.value = "";
      return;
    }
    attachments.forEach((a) => {
      if (a.previewUrl) URL.revokeObjectURL(a.previewUrl);
    });
    setAttachments([{ file, previewUrl: null, isPdf: true, mimeType: "application/pdf" }]);
    if (pdfInputRef.current) pdfInputRef.current.value = "";
  };

  const removeAttachmentAt = (index: number) => {
    setAttachments((prev) => {
      const target = prev[index];
      if (target?.previewUrl) URL.revokeObjectURL(target.previewUrl);
      return prev.filter((_, i) => i !== index);
    });
    setAttachmentError(null);
  };

  const deriveNoticeTitle = (bodyText: string, courseId: string): string => {
    const explicit = customTitle.trim();
    if (explicit) return explicit.slice(0, 200);
    const cleaned = bodyText.replace(/^\/silent\s*/i, "").trim();
    const firstLine = cleaned.split(/\r?\n/)[0]?.trim() || "";
    if (firstLine.length >= 4 && firstLine.length <= 72) return firstLine;
    if (firstLine.length > 72) return `${firstLine.slice(0, 68).trim()}…`;
    const c = ctx.courses.find((x) => x.offering_id === courseId);
    if (c) return c.course_code ? `${c.course_code} Update` : `${c.course_title} Update`;
    return "Batch Notice";
  };

  const submitGeneral = async (e: React.FormEvent) => {
    e.preventDefault();
    setSubmitError(null);
    const body = messageBody.trim();
    if (!body) {
      setSubmitError("Please write a notice message.");
      return;
    }
    if (!canPostGeneral && !selectedCourse) {
      setSubmitError("Select an assigned course to post this notice.");
      return;
    }
    setIsSubmitting(true);
    try {
      let titleToSend = showCustomTitle ? customTitle.trim().slice(0, 200) : "";
      let bodyToSend = body;

      if (!titleToSend) {
        setSubmitStage("Generating title with AI…");
        try {
          const aiRes = await edge("classmate-ai", {
            mode: "auto_notice",
            request_id: crypto.randomUUID(),
            batch_id: ctx.batch,
            text: body,
          });
          const aiTitle = String(aiRes?.result?.title || "").trim();
          const aiBody = String(aiRes?.result?.body || "").trim();
          if (aiTitle) titleToSend = aiTitle.slice(0, 200);
          if (aiBody) bodyToSend = aiBody;
        } catch {
          // Graceful fallback to local title derivation if AI is unavailable
        }
      }

      if (!titleToSend) {
        titleToSend = deriveNoticeTitle(bodyToSend, selectedCourse);
      }

      // Upload every attachment straight to the dedicated Cloudflare R2 notice bucket first,
      // then publish the notice + all grouped attachments atomically in one RPC.
      let targetAttachments: Row[] = [];
      if (attachments.length > 0) {
        try {
          setUploadProgress("Preparing attachments…");
          const prep = await edge("notice-attachment", {
            action: "prepare",
            files: attachments.map((item) => ({
              file_name: item.file.name,
              mime_type: item.mimeType,
              size_bytes: item.file.size,
            })),
          });
          const items: Row[] = Array.isArray(prep?.items) ? prep.items : [];
          if (items.length !== attachments.length) {
            throw new Error("Could not prepare attachment upload");
          }
          for (let i = 0; i < attachments.length; i++) {
            const item = attachments[i];
            const slot = items[i];
            setUploadProgress(
              `Uploading ${attachments.length > 1 ? `attachment ${i + 1}/${attachments.length}` : item.isPdf ? "PDF" : "attachment"}…`,
            );
            const putRes = await fetch(String(slot.upload_url), {
              method: "PUT",
              headers: { "Content-Type": String(slot.mime_type || item.mimeType) },
              body: item.file,
            });
            if (!putRes.ok) {
              throw new Error(`Upload failed (HTTP ${putRes.status})`);
            }
          }
          targetAttachments = items.map((slot) => ({
            storage_key: slot.storage_key,
            file_name: slot.file_name,
            mime_type: slot.mime_type,
            size_bytes: slot.size_bytes,
          }));
        } catch (err: any) {
          throw new Error(`Attachment upload failed: ${err?.message || err}`);
        } finally {
          setUploadProgress(null);
        }
      }

      setSubmitStage("Publishing notice…");
      const created = await rpc<Row>("post_notice", {
        target_batch: ctx.batch,
        target_course: selectedCourse || null,
        notice_title: titleToSend,
        notice_body: bodyToSend,
        target_attachments: targetAttachments,
        client_request_id: crypto.randomUUID(),
      });

      await done(created || undefined);
    } catch (err: any) {
      setSubmitError(err?.message || "Failed to post notice.");
    } finally {
      setSubmitStage(null);
      setIsSubmitting(false);
    }
  };

  const submitCancellation = async (e: React.FormEvent) => {
    e.preventDefault();
    setSubmitError(null);
    if (!cancelCourse) {
      setSubmitError("Please select a course.");
      return;
    }
    setIsSubmitting(true);
    try {
      const created = await rpc<Row>("post_cancellation_notice", {
        target_batch: ctx.batch,
        target_course: cancelCourse,
        change_date: cancelDate,
      });
      await done(created || undefined);
    } catch (err: any) {
      setSubmitError(err?.message || "Failed to post cancellation notice.");
    } finally {
      setSubmitStage(null);
      setIsSubmitting(false);
    }
  };

  const tomorrowKey = (() => {
    const d = parseDate(dhakaToday());
    d.setDate(d.getDate() + 1);
    return dateKey(d);
  })();

  const todayShortLabel = (() => {
    try {
      return parseDate(dhakaToday()).toLocaleDateString("en-US", {
        weekday: "short",
        month: "short",
        day: "numeric",
      });
    } catch {
      return dhakaToday();
    }
  })();

  const tomorrowShortLabel = (() => {
    try {
      return parseDate(tomorrowKey).toLocaleDateString("en-US", {
        weekday: "short",
        month: "short",
        day: "numeric",
      });
    } catch {
      return tomorrowKey;
    }
  })();

  const imageCount = attachments.filter((a) => !a.isPdf).length;
  const hasPdf = attachments.some((a) => a.isPdf);
  const batchSubtitle =
    ctx.batchInfo?.label && ctx.batchInfo.label.toLowerCase() !== "batch"
      ? ctx.batchInfo.label
      : "";

  return (
    <div className="cm-post-notice-redesign">
      {(batchSubtitle || ctx.batchInfo?.semester_label || !canPostGeneral) && (
        <div className="cm-post-notice-meta">
          <span className="cm-post-notice-batch">
            {batchSubtitle || (!canPostGeneral ? "Teacher" : "")}
            {batchSubtitle && !canPostGeneral ? " · Teacher" : ""}
          </span>
          {ctx.batchInfo?.semester_label && (
            <span className="cm-post-notice-sem">{ctx.batchInfo.semester_label}</span>
          )}
        </div>
      )}

      <div className="notice-compose-pill-track" role="tablist" aria-label="Notice type">
        <button
          type="button"
          role="tab"
          aria-selected={type === "general"}
          className={`notice-compose-pill ${type === "general" ? "active" : ""}`}
          onClick={() => {
            setSubmitError(null);
            setType("general");
          }}
        >
          General
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={type === "cancelled"}
          className={`notice-compose-pill ${type === "cancelled" ? "active" : ""}`}
          onClick={() => {
            setSubmitError(null);
            setType("cancelled");
          }}
        >
          Cancel Class
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={type === "poll"}
          className={`notice-compose-pill ${type === "poll" ? "active" : ""}`}
          onClick={() => {
            setSubmitError(null);
            setType("poll");
          }}
        >
          Poll
        </button>
      </div>

      {submitError && (
        <div className="cm-post-notice-error">{submitError}</div>
      )}

      {type === "poll" ? (
        <PollComposeForm
          ctx={ctx}
          onCancel={() => done()}
          onCreated={(created) => done(created)}
        />
      ) : type === "general" ? (
        <form onSubmit={submitGeneral} className="cm-post-notice-form">
          {(allowedCourses.length > 0 || !canPostGeneral) && (
            <label className="cm-post-notice-field">
              <span>{canPostGeneral ? "Course (optional)" : "Target course *"}</span>
              {allowedCourses.length === 0 ? (
                <div className="cm-post-notice-empty-course">
                  No assigned courses found for you in this batch.
                </div>
              ) : (
                <select
                  className="cm-styled-select"
                  value={selectedCourse}
                  onChange={(e) => setSelectedCourse(e.target.value)}
                  required={!canPostGeneral}
                >
                  {canPostGeneral && <option value="">General (Entire Batch)</option>}
                  {allowedCourses.map((c) => (
                    <option key={c.offering_id} value={c.offering_id}>
                      {c.course_code ? `${c.course_code} · ${c.course_title}` : c.course_title}
                    </option>
                  ))}
                </select>
              )}
            </label>
          )}

          {/* Optional custom title toggle — AI auto-generates title when off */}
          <div className="cm-ai-title-row">
            <button
              type="button"
              className={`cm-ai-title-toggle ${showCustomTitle ? "active" : ""}`}
              onClick={() => {
                setShowCustomTitle((v) => {
                  if (v) setCustomTitle("");
                  return !v;
                });
              }}
            >
              <span>{showCustomTitle ? "Use AI auto-title" : "+ Custom title"}</span>
            </button>
            {!showCustomTitle && (
              <span className="cm-ai-title-hint">Title auto-generated by ClassMate AI</span>
            )}
          </div>

          {showCustomTitle && (
            <label className="android-outlined-field">
              <input
                type="text"
                value={customTitle}
                onChange={(e) => setCustomTitle(e.target.value)}
                placeholder="Enter custom notice title…"
                maxLength={200}
                autoFocus
              />
            </label>
          )}

          {/* Sleek Composer Box with clear PDF, Photos & Voice controls */}
          <div className="android-notice-message-box">
            <textarea
              rows={4}
              value={messageBody}
              onChange={(e) => setMessageBody(e.target.value)}
              placeholder="Write your notice message… (English or বাংলা/Banglish)"
              required
            />

            <input
              type="file"
              ref={photoInputRef}
              onChange={handlePhotosChange}
              accept=".jpg,.jpeg,.png,.webp,image/jpeg,image/png,image/webp"
              multiple
              style={{ display: "none" }}
            />
            <input
              type="file"
              ref={pdfInputRef}
              onChange={handlePdfChange}
              accept=".pdf,application/pdf"
              style={{ display: "none" }}
            />

            {attachments.length > 0 && (
              <div className="android-notice-attachments">
                {attachments.map((att, idx) => (
                  <div className="android-notice-attachment-pill" key={`${att.file.name}-${idx}`}>
                    {att.previewUrl ? (
                      <img src={att.previewUrl} alt="Attachment preview" />
                    ) : (
                      <span className="android-notice-attachment-pdf">
                        <FileText size={16} />
                      </span>
                    )}
                    <div className="android-notice-attachment-meta">
                      <strong>{att.file.name}</strong>
                      <small>{(att.file.size / 1024 / 1024).toFixed(2)} MB</small>
                    </div>
                    <button
                      type="button"
                      className="android-notice-attachment-remove"
                      onClick={() => removeAttachmentAt(idx)}
                      aria-label="Remove attachment"
                    >
                      <X size={15} />
                    </button>
                  </div>
                ))}
              </div>
            )}

            {attachmentError && (
              <div className="android-notice-inline-error">{attachmentError}</div>
            )}

            {uploadProgress && (
              <div className="android-notice-inline-progress">
                <LoaderCircle size={13} className="spin" /> {uploadProgress}
              </div>
            )}

            {(asrStatus || asrPartial) && (
              <div className="cm-tinyasr-status" role="status" aria-live="polite">
                {asrStatus && (
                  <div className="cm-tinyasr-status-row">
                    {asrBusy && <LoaderCircle size={12} className="spin" />}
                    <span>{asrStatus}</span>
                  </div>
                )}
                {typeof asrProgress === "number" && asrProgress > 0 && asrProgress < 1 && (
                  <div className="cm-tinyasr-progress">
                    <div
                      className="cm-tinyasr-progress-fill"
                      style={{ width: `${Math.round(asrProgress * 100)}%` }}
                    />
                  </div>
                )}
                {asrPartial && (
                  <div className="cm-tinyasr-partial">{asrPartial}</div>
                )}
              </div>
            )}

            <div className="android-notice-composer-bar">
              <div className="android-notice-composer-left">
                <button
                  type="button"
                  className={`cm-attach-chip ${hasPdf ? "active" : ""}`}
                  onClick={() => {
                    if (imageCount > 0) {
                      setAttachmentError("Remove images first to attach a PDF.");
                      return;
                    }
                    pdfInputRef.current?.click();
                  }}
                  title="Attach PDF document (up to 100 MB)"
                  aria-label="Attach PDF"
                >
                  <FileText size={14} />
                  <span>{hasPdf ? "Replace PDF" : "PDF"}</span>
                </button>
                <button
                  type="button"
                  className={`cm-attach-chip ${imageCount > 0 ? "active" : ""}`}
                  onClick={() => {
                    if (hasPdf) {
                      setAttachmentError("Remove the PDF first to attach images.");
                      return;
                    }
                    if (imageCount >= 5) {
                      setAttachmentError("Maximum 5 images allowed per notice.");
                      return;
                    }
                    photoInputRef.current?.click();
                  }}
                  title="Attach up to 5 images (JPG, PNG, WebP)"
                  aria-label="Attach images"
                >
                  <ImageIcon size={14} />
                  <span>{imageCount > 0 ? `Photos (${imageCount}/5)` : "Photos"}</span>
                </button>
              </div>
              <div className="android-notice-composer-right">
                {!isListening && !asrBusy && (
                  <div className="cm-tinyasr-lang" role="group" aria-label="Dictation language">
                    {TINYASR_LANGS.map((l) => (
                      <button
                        key={l.id}
                        type="button"
                        className={`cm-tinyasr-lang-btn ${asrLang === l.id ? "active" : ""}`}
                        onClick={() => setAsrLang(l.id)}
                        title={`Dictate in ${l.id === "bn" ? "Bengali (TinyASR)" : "English (TinyASR)"}`}
                      >
                        {l.label}
                      </button>
                    ))}
                  </div>
                )}
                {isListening && (
                  <div className="android-voice-signal" aria-hidden="true">
                    <span /><span /><span /><span />
                  </div>
                )}
                <button
                  type="button"
                  className={`android-composer-voice-btn ${isListening ? "listening" : ""}`}
                  onClick={() => void toggleVoiceDictation()}
                  title={isListening ? "Stop TinyASR dictation" : "Voice dictation (Telegram TinyASR on-device)"}
                  aria-label={isListening ? "Stop voice dictation" : "Start TinyASR voice dictation"}
                >
                  {asrBusy ? (
                    <LoaderCircle size={15} className="spin" />
                  ) : isListening ? (
                    <MicOff size={15} />
                  ) : (
                    <Mic size={15} />
                  )}
                </button>
              </div>
            </div>
          </div>

          <button
            type="submit"
            className="android-publish-btn"
            disabled={isSubmitting || (!canPostGeneral && allowedCourses.length === 0)}
          >
            {isSubmitting ? (
              <>
                <LoaderCircle size={15} className="spin" />
                <span>{submitStage || "Publishing…"}</span>
              </>
            ) : (
              "Publish Notice"
            )}
          </button>
        </form>
      ) : (
        <form onSubmit={submitCancellation} className="cm-post-notice-form">
          <label className="cm-post-notice-field">
            <span>Course to cancel *</span>
            {allowedCourses.length === 0 ? (
              <div className="cm-post-notice-empty-course">
                No assigned courses found for you in this batch.
              </div>
            ) : (
              <select
                className="cm-styled-select"
                value={cancelCourse}
                onChange={(e) => setCancelCourse(e.target.value)}
                required
              >
                {allowedCourses.map((c) => (
                  <option key={c.offering_id} value={c.offering_id}>
                    {c.course_code ? `${c.course_code} · ${c.course_title}` : c.course_title}
                  </option>
                ))}
              </select>
            )}
          </label>

          <div className="cm-post-notice-field">
            <span>Cancellation day</span>
            <div className="cm-cancel-day-grid" role="radiogroup" aria-label="Cancellation day">
              <button
                type="button"
                role="radio"
                aria-checked={cancelDate === dhakaToday()}
                className={`cm-cancel-day-pill ${cancelDate === dhakaToday() ? "active" : ""}`}
                onClick={() => setCancelDate(dhakaToday())}
              >
                <strong>Today</strong>
                <small>{todayShortLabel}</small>
              </button>
              <button
                type="button"
                role="radio"
                aria-checked={cancelDate === tomorrowKey}
                className={`cm-cancel-day-pill ${cancelDate === tomorrowKey ? "active" : ""}`}
                onClick={() => setCancelDate(tomorrowKey)}
              >
                <strong>Tomorrow</strong>
                <small>{tomorrowShortLabel}</small>
              </button>
            </div>
          </div>

          <button
            type="submit"
            className="android-publish-btn"
            disabled={isSubmitting || allowedCourses.length === 0}
          >
            {isSubmitting ? "Publishing…" : "Publish Cancellation"}
          </button>
        </form>
      )}
    </div>
  );
}
function Highlight({ text, search }: { text: string; search: string }) {
  if (!search) return <>{text}</>;
  const lower = text.toLowerCase(),
    term = search.toLowerCase(),
    parts: React.ReactNode[] = [];
  let pos = 0,
    index = lower.indexOf(term);
  while (index >= 0) {
    parts.push(
      text.slice(pos, index),
      <mark key={index}>{text.slice(index, index + search.length)}</mark>,
    );
    pos = index + search.length;
    index = lower.indexOf(term, pos);
  }
  parts.push(text.slice(pos));
  return <>{parts}</>;
}

export function canViewNoticeReaders(_notice?: Row, _ctx?: Context): boolean {
  return true;
}

const urlRegex =
  /((?:https?:\/\/|www\.)[a-zA-Z0-9+&@#/%?=~_|!:,.;-]*[a-zA-Z0-9+&@#/%=~_|-]|\b[a-zA-Z0-9](?:[a-zA-Z0-9-]*[a-zA-Z0-9])?(?:\.[a-zA-Z0-9](?:[a-zA-Z0-9-]*[a-zA-Z0-9])?)*\.(?:com|org|net|edu|gov|mil|app|dev|io|co|me|bd|ai|tech|xyz|info|biz|tv|cc|live|online|site|page|link|store|cloud|space|uk|us|ca|de|in|eu|au|fr|jp|gg|so|gl|ly|to|mobi|pro|name|asia|int|arpa)(?::[0-9]{1,5})?(?:\/[a-zA-Z0-9+&@#/%?=~_|!:,.;-]*[a-zA-Z0-9+&@#/%=~_|-]|(?!\/)))/gi;

const isUrl = (s: string) =>
  /^(?:https?:\/\/|www\.)[a-zA-Z0-9+&@#/%?=~_|!:,.;-]*[a-zA-Z0-9+&@#/%=~_|-]$/i.test(s) ||
  /^[a-zA-Z0-9](?:[a-zA-Z0-9-]*[a-zA-Z0-9])?(?:\.[a-zA-Z0-9](?:[a-zA-Z0-9-]*[a-zA-Z0-9])?)*\.(?:com|org|net|edu|gov|mil|app|dev|io|co|me|bd|ai|tech|xyz|info|biz|tv|cc|live|online|site|page|link|store|cloud|space|uk|us|ca|de|in|eu|au|fr|jp|gg|so|gl|ly|to|mobi|pro|name|asia|int|arpa)(?::[0-9]{1,5})?(?:\/[a-zA-Z0-9+&@#/%?=~_|!:,.;-]*[a-zA-Z0-9+&@#/%=~_|-])?$/i.test(s);

function truncateSafely(str: string, maxLen: number): string {
  if (str.length <= maxLen) return str;
  let cutoff = maxLen;
  const lastSpace = str.lastIndexOf(" ", cutoff);
  const lastNewline = str.lastIndexOf("\n", cutoff);
  const boundary = Math.max(lastSpace, lastNewline);
  if (boundary > maxLen * 0.6) {
    cutoff = boundary;
  }
  return str.slice(0, cutoff).trimEnd();
}


export function NoticeImageLightbox({
  src,
  fileName,
  images,
  initialIndex = 0,
  onClose,
}: {
  src?: string;
  fileName?: string;
  images?: Array<{ url: string; fileName?: string }>;
  initialIndex?: number;
  onClose: () => void;
}) {
  const allImages = images && images.length > 0 ? images : src ? [{ url: src, fileName }] : [];
  const [index, setIndex] = useState(
    Math.max(0, Math.min(initialIndex, allImages.length - 1))
  );

  const current = allImages[index] || { url: src || "", fileName };

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
      else if (e.key === "ArrowLeft") {
        setIndex((prev) => (prev > 0 ? prev - 1 : allImages.length - 1));
      } else if (e.key === "ArrowRight") {
        setIndex((prev) => (prev < allImages.length - 1 ? prev + 1 : 0));
      }
    };
    window.addEventListener("keydown", onKeyDown);
    const prevOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      window.removeEventListener("keydown", onKeyDown);
      document.body.style.overflow = prevOverflow;
    };
  }, [onClose, allImages.length]);

  return (
    <div
      className="notice-lightbox-overlay"
      onClick={onClose}
      role="dialog"
      aria-modal="true"
      style={{
        position: "fixed",
        inset: 0,
        zIndex: 99999,
        background: "rgba(0, 0, 0, 0.94)",
        backdropFilter: "blur(12px)",
        WebkitBackdropFilter: "blur(12px)",
        display: "flex",
        flexDirection: "column",
        alignItems: "center",
        justifyContent: "center",
        cursor: "zoom-out",
      }}
    >
      <div
        className="notice-lightbox-topbar"
        style={{
          position: "absolute",
          top: 0,
          left: 0,
          right: 0,
          height: "64px",
          display: "flex",
          alignItems: "center",
          justifyContent: "space-between",
          padding: "0 20px",
          background: "linear-gradient(to bottom, rgba(0, 0, 0, 0.75), transparent)",
          zIndex: 2,
          pointerEvents: "auto",
          cursor: "default",
        }}
        onClick={(e) => e.stopPropagation()}
      >
        <span
          style={{
            color: "#ffffff",
            fontSize: "14px",
            fontWeight: 500,
            overflow: "hidden",
            textOverflow: "ellipsis",
            whiteSpace: "nowrap",
            maxWidth: "70vw",
          }}
          title={current.fileName}
        >
          {current.fileName || "Notice Attachment"}
          {allImages.length > 1 ? ` (${index + 1} of ${allImages.length})` : ""}
        </span>
        <div style={{ display: "flex", alignItems: "center", gap: "10px" }}>
          <a
            href={current.url}
            target="_blank"
            rel="noopener noreferrer"
            title="Open original"
            style={{
              color: "#ffffff",
              background: "rgba(255, 255, 255, 0.16)",
              border: "none",
              borderRadius: "50%",
              width: "38px",
              height: "38px",
              display: "grid",
              placeItems: "center",
              textDecoration: "none",
            }}
          >
            <ExternalLink size={18} />
          </a>
          <button
            type="button"
            onClick={onClose}
            title="Close (Esc)"
            style={{
              color: "#ffffff",
              background: "rgba(255, 255, 255, 0.16)",
              border: "none",
              borderRadius: "50%",
              width: "38px",
              height: "38px",
              display: "grid",
              placeItems: "center",
              cursor: "pointer",
            }}
          >
            <X size={20} />
          </button>
        </div>
      </div>

      <div
        style={{
          width: "100%",
          height: "100%",
          display: "flex",
          alignItems: "center",
          justifyContent: "center",
          padding: "68px 16px 24px",
          boxSizing: "border-box",
          position: "relative",
        }}
      >
        {allImages.length > 1 && (
          <>
            <button
              type="button"
              onClick={(e) => {
                e.stopPropagation();
                setIndex((prev) => (prev > 0 ? prev - 1 : allImages.length - 1));
              }}
              style={{
                position: "absolute",
                left: "20px",
                top: "50%",
                transform: "translateY(-50%)",
                background: "rgba(255, 255, 255, 0.18)",
                border: "none",
                borderRadius: "50%",
                width: "44px",
                height: "44px",
                color: "white",
                display: "grid",
                placeItems: "center",
                cursor: "pointer",
                zIndex: 3,
                transition: "background 0.2s",
              }}
              title="Previous photo"
            >
              <ChevronLeft size={24} />
            </button>
            <button
              type="button"
              onClick={(e) => {
                e.stopPropagation();
                setIndex((prev) => (prev < allImages.length - 1 ? prev + 1 : 0));
              }}
              style={{
                position: "absolute",
                right: "20px",
                top: "50%",
                transform: "translateY(-50%)",
                background: "rgba(255, 255, 255, 0.18)",
                border: "none",
                borderRadius: "50%",
                width: "44px",
                height: "44px",
                color: "white",
                display: "grid",
                placeItems: "center",
                cursor: "pointer",
                zIndex: 3,
                transition: "background 0.2s",
              }}
              title="Next photo"
            >
              <ChevronRight size={24} />
            </button>
          </>
        )}

        <img
          key={current.url}
          src={current.url}
          alt={current.fileName || "Notice attachment"}
          onClick={(e) => e.stopPropagation()}
          style={{
            maxWidth: "96vw",
            maxHeight: "88vh",
            objectFit: "contain",
            borderRadius: "6px",
            boxShadow: "0 10px 40px rgba(0,0,0,0.6)",
            userSelect: "none",
            cursor: "default",
          }}
        />
      </div>
    </div>
  );
}

function isImageNoticeAttachment(a: { mimeType?: string; fileName?: string }): boolean {
  const mime = (a.mimeType || "").toLowerCase();
  if (mime.startsWith("image/")) return true;
  if (mime && mime !== "application/octet-stream") return false;
  return /\.(jpe?g|png|webp|gif|heic|heif|bmp|svg)$/i.test(a.fileName || "");
}

function getFileBadgeMeta(fileName?: string, mimeType?: string): { ext: string; color: string; bg: string } {
  const rawExt = (fileName || "").includes(".")
    ? (fileName || "").split(".").pop()!.toUpperCase().slice(0, 5)
    : (mimeType || "").split("/").pop()!.toUpperCase().slice(0, 5);
  const ext = rawExt || "FILE";
  if (ext === "PDF") return { ext, color: "#dc2626", bg: "rgba(220, 38, 38, 0.12)" };
  if (["DOC", "DOCX", "ODT", "RTF", "TXT"].includes(ext)) return { ext, color: "#2563eb", bg: "rgba(37, 99, 235, 0.12)" };
  if (["PPT", "PPTX", "ODP"].includes(ext)) return { ext, color: "#ea580c", bg: "rgba(234, 88, 12, 0.12)" };
  if (["XLS", "XLSX", "ODS", "CSV"].includes(ext)) return { ext, color: "#059669", bg: "rgba(5, 150, 105, 0.12)" };
  if (["ZIP", "RAR", "7Z", "TAR", "GZ"].includes(ext)) return { ext, color: "#d97706", bg: "rgba(217, 119, 6, 0.12)" };
  return { ext, color: "#7c3aed", bg: "rgba(124, 58, 237, 0.12)" };
}

function formatAttSize(bytes: number): string {
  if (!bytes || bytes <= 0) return "";
  return bytes > 1048576 ? `${(bytes / 1048576).toFixed(1)} MB` : `${Math.round(bytes / 1024)} KB`;
}

export function NoticeAttachmentsView({
  attachments,
  onImageClick,
  inModal = false,
}: {
  attachments: NoticeAttachmentItem[];
  onImageClick?: (item: NoticeAttachmentItem, index: number, allImages: NoticeAttachmentItem[]) => void;
  inModal?: boolean;
}) {
  if (!attachments || attachments.length === 0) return null;

  const images = attachments.filter((a) => isImageNoticeAttachment(a));
  const docs = attachments.filter((a) => !isImageNoticeAttachment(a));
  const maxWidth = inModal ? "100%" : "520px";

  return (
    <div className="notice-attachments-container" style={{ marginTop: "10px", marginBottom: "10px", display: "flex", flexDirection: "column", gap: "8px", maxWidth }}>
      {/* Grouped Files (PDF, DOCX, PPTX, XLSX, ZIP, etc.) */}
      {docs.length > 0 && (
        <div
          className="notice-attachment-doc-group"
          style={{
            borderRadius: "12px",
            border: "1px solid var(--border)",
            background: "var(--card)",
            overflow: "hidden",
          }}
          onClick={(e) => e.stopPropagation()}
        >
          {docs.map((doc, idx) => {
            const badge = getFileBadgeMeta(doc.fileName, doc.mimeType);
            const sizeText = formatAttSize(doc.sizeBytes);
            return (
              <div
                key={doc.id || idx}
                style={{
                  display: "flex",
                  alignItems: "center",
                  justifyContent: "space-between",
                  gap: "10px",
                  padding: "8px 12px",
                  borderTop: idx > 0 ? "1px solid var(--border)" : undefined,
                }}
              >
                <div style={{ display: "flex", alignItems: "center", gap: "10px", minWidth: 0, flex: 1 }}>
                  <div
                    style={{
                      width: "34px",
                      height: "34px",
                      borderRadius: "8px",
                      background: badge.bg,
                      color: badge.color,
                      display: "grid",
                      placeItems: "center",
                      flexShrink: 0,
                      fontWeight: 700,
                      fontSize: "9.5px",
                      letterSpacing: "0.02em",
                    }}
                  >
                    {badge.ext}
                  </div>
                  <div style={{ minWidth: 0, flex: 1 }}>
                    <div
                      style={{
                        fontWeight: 600,
                        fontSize: "13px",
                        overflow: "hidden",
                        textOverflow: "ellipsis",
                        whiteSpace: "nowrap",
                      }}
                      title={doc.fileName}
                    >
                      {doc.fileName}
                    </div>
                    <div style={{ fontSize: "11px", color: "var(--muted)", marginTop: "1px" }}>
                      {badge.ext}{sizeText ? ` · ${sizeText}` : ""}
                    </div>
                  </div>
                </div>
                <a
                  href={doc.url}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="secondary"
                  style={{
                    display: "inline-flex",
                    alignItems: "center",
                    gap: "5px",
                    padding: "5px 10px",
                    borderRadius: "8px",
                    fontSize: "12px",
                    textDecoration: "none",
                    flexShrink: 0,
                  }}
                >
                  <span>Open</span>
                  <ExternalLink size={12} />
                </a>
              </div>
            );
          })}
        </div>
      )}

      {/* Single Image Attachment */}
      {images.length === 1 && (
        <div
          className="notice-attachment-wrapper"
          style={{
            borderRadius: "12px",
            overflow: "hidden",
            border: "1px solid var(--border)",
            background: "rgba(0,0,0,0.06)",
          }}
          onClick={(e) => e.stopPropagation()}
        >
          <img
            src={images[0].url}
            alt={images[0].fileName || "Notice attachment"}
            style={{
              width: "100%",
              maxHeight: inModal ? "480px" : "360px",
              objectFit: inModal ? "contain" : "cover",
              display: "block",
              cursor: "pointer",
            }}
            onClick={() => onImageClick?.(images[0], 0, images)}
            loading="lazy"
          />
        </div>
      )}

      {/* Grouped Photo Album Mosaic (matches Android: 1x2, 1+2, 2x2 + "+N" overlay) */}
      {images.length === 2 && (
        <div
          className="notice-attachment-mosaic"
          style={{
            display: "grid",
            gridTemplateColumns: "1fr 1fr",
            gap: "3px",
            height: inModal ? "260px" : "210px",
            borderRadius: "12px",
            overflow: "hidden",
            border: "1px solid var(--border)",
          }}
          onClick={(e) => e.stopPropagation()}
        >
          {images.map((img, idx) => (
            <div key={img.id || idx} style={{ position: "relative", overflow: "hidden", cursor: "pointer" }} onClick={() => onImageClick?.(img, idx, images)}>
              <img src={img.url} alt={img.fileName || `Photo ${idx + 1}`} style={{ width: "100%", height: "100%", objectFit: "cover", display: "block" }} loading="lazy" />
            </div>
          ))}
        </div>
      )}

      {images.length === 3 && (
        <div
          className="notice-attachment-mosaic"
          style={{
            display: "grid",
            gridTemplateColumns: "1.15fr 1fr",
            gridTemplateRows: "1fr 1fr",
            gap: "3px",
            height: inModal ? "280px" : "236px",
            borderRadius: "12px",
            overflow: "hidden",
            border: "1px solid var(--border)",
          }}
          onClick={(e) => e.stopPropagation()}
        >
          <div style={{ gridRow: "1 / 3", position: "relative", overflow: "hidden", cursor: "pointer" }} onClick={() => onImageClick?.(images[0], 0, images)}>
            <img src={images[0].url} alt={images[0].fileName || "Photo 1"} style={{ width: "100%", height: "100%", objectFit: "cover", display: "block" }} loading="lazy" />
          </div>
          {images.slice(1, 3).map((img, idx) => (
            <div key={img.id || idx + 1} style={{ position: "relative", overflow: "hidden", cursor: "pointer" }} onClick={() => onImageClick?.(img, idx + 1, images)}>
              <img src={img.url} alt={img.fileName || `Photo ${idx + 2}`} style={{ width: "100%", height: "100%", objectFit: "cover", display: "block" }} loading="lazy" />
            </div>
          ))}
        </div>
      )}

      {images.length >= 4 && (
        <div
          className="notice-attachment-mosaic"
          style={{
            display: "grid",
            gridTemplateColumns: "1fr 1fr",
            gridTemplateRows: "1fr 1fr",
            gap: "3px",
            height: inModal ? "300px" : "250px",
            borderRadius: "12px",
            overflow: "hidden",
            border: "1px solid var(--border)",
          }}
          onClick={(e) => e.stopPropagation()}
        >
          {images.slice(0, 4).map((img, idx) => {
            const extraCount = idx === 3 ? images.length - 4 : 0;
            return (
              <div key={img.id || idx} style={{ position: "relative", overflow: "hidden", cursor: "pointer" }} onClick={() => onImageClick?.(img, idx, images)}>
                <img src={img.url} alt={img.fileName || `Photo ${idx + 1}`} style={{ width: "100%", height: "100%", objectFit: "cover", display: "block" }} loading="lazy" />
                {extraCount > 0 && (
                  <div
                    style={{
                      position: "absolute",
                      inset: 0,
                      background: "rgba(15, 23, 42, 0.56)",
                      display: "grid",
                      placeItems: "center",
                      color: "#fff",
                      fontSize: "22px",
                      fontWeight: 700,
                    }}
                  >
                    +{extraCount}
                  </div>
                )}
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}

const WA_REACTION_EMOJIS = ["👍", "❤️", "😂", "😮", "😢", "🙏", "🎉"] as const;

function EmbeddedTestCard({
  title,
  rawBody,
  onOpen,
}: {
  title: string;
  rawBody: string;
  onOpen: () => void;
}) {
  const rxTopic = rawBody.match(/\*Topic:\*\s*(.+)/i);
  const rxCourse = rawBody.match(/\*Course:\*\s*(.+)/i);
  const rxSchedule = rawBody.match(/\*Schedule:\*\s*(.+)/i);
  const rxDate = rawBody.match(/\*Date:\*\s*(.+)/i);
  const rxTime = rawBody.match(/\*Time:\*\s*(.+)/i);
  const rxRoom = rawBody.match(/\*Room:\*\s*(.+)/i);

  const scheduleLine = (rxSchedule?.[1] || "").trim();
  const scheduleParts = scheduleLine.split(/[•|]/).map((s) => s.trim()).filter(Boolean);
  const dayMonMatch = scheduleLine.match(/\b(\d{1,2})\s+(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)\b/i);
  const timeTokenMatch = scheduleLine.match(/\b(\d{1,2}:\d{2}\s*(?:AM|PM))\b/i);

  const typeLabel = /assignment/i.test(title)
    ? "ASGN"
    : /quiz/i.test(title)
    ? "QUIZ"
    : /lab/i.test(title)
    ? "LAB"
    : /presentation/i.test(title)
    ? "PRES"
    : "CT";

  const topic = (rxTopic?.[1] || "").trim() || title.trim() || "Upcoming Test";
  const course = (rxCourse?.[1] || "").trim() || (title.includes("•") ? title.split("•").slice(1).join("•").trim() : "");
  const dateText = (rxDate?.[1] || "").trim() || dayMonMatch?.[0] || "";
  const timeText = (rxTime?.[1] || "").trim() || timeTokenMatch?.[1] || "";
  const roomText = (rxRoom?.[1] || "").trim() || scheduleParts[1] || "";

  const dateTimeLine = [dateText, timeText].filter(Boolean).join(" · ") || scheduleParts[0] || "Date TBA";

  const countdown = (() => {
    const rawDate = (rxDate?.[1] || "").trim() || dayMonMatch?.[0] || "";
    if (!rawDate) return "Upcoming";
    const year = new Date().getFullYear();
    const candidate = new Date(`${rawDate} ${year} ${timeText || "23:59"}`);
    if (Number.isNaN(candidate.getTime())) return "Upcoming";
    const diffMs = candidate.getTime() - Date.now();
    if (diffMs < -6 * 30 * 86400_000) candidate.setFullYear(year + 1);
    const finalDiffMin = Math.round((candidate.getTime() - Date.now()) / 60_000);
    if (finalDiffMin <= 0) return "Due now";
    if (finalDiffMin < 60) return `In ${finalDiffMin}m`;
    if (finalDiffMin < 1440) return `In ${Math.floor(finalDiffMin / 60)}h`;
    const days = Math.floor(finalDiffMin / 1440);
    const hrs = Math.floor((finalDiffMin % 1440) / 60);
    return hrs > 0 ? `In ${days}d ${hrs}h` : `In ${days}d`;
  })();

  return (
    <div
      role="button"
      tabIndex={0}
      onClick={(e) => {
        e.stopPropagation();
        onOpen();
      }}
      onKeyDown={(e) => {
        if (e.key === "Enter" || e.key === " ") {
          e.preventDefault();
          onOpen();
        }
      }}
      style={{
        marginTop: 4,
        marginBottom: 4,
        borderRadius: 16,
        border: "1px solid color-mix(in srgb, #6366f1 34%, var(--border, #e2e8f0))",
        background: "color-mix(in srgb, #6366f1 6%, var(--surface, #ffffff))",
        padding: 13,
        cursor: "pointer",
        display: "flex",
        flexDirection: "column",
        gap: 8,
      }}
    >
      <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", gap: 8 }}>
        <span
          style={{
            display: "inline-flex",
            alignItems: "center",
            gap: 6,
            padding: "3px 9px",
            borderRadius: 999,
            background: "color-mix(in srgb, #6366f1 14%, transparent)",
            color: "#4f46e5",
            fontSize: 10,
            fontWeight: 700,
            letterSpacing: "0.04em",
          }}
        >
          <span style={{ width: 6, height: 6, borderRadius: 999, background: "#6366f1" }} />
          UPCOMING
        </span>
        <span
          style={{
            display: "inline-flex",
            alignItems: "center",
            gap: 4,
            padding: "3px 9px",
            borderRadius: 999,
            border: "1px solid color-mix(in srgb, #6366f1 30%, transparent)",
            background: "color-mix(in srgb, #6366f1 10%, transparent)",
            color: "#6366f1",
            fontSize: 10.5,
            fontWeight: 700,
          }}
        >
          {typeLabel}
        </span>
      </div>

      <div>
        {course && (
          <div style={{ fontSize: 12, fontWeight: 700, color: "#4338ca", marginBottom: 2 }}>
            {course}
          </div>
        )}
        <div style={{ fontSize: 18, fontWeight: 800, color: "var(--text, #0f172a)", lineHeight: 1.2 }}>
          {topic}
        </div>
      </div>

      <div style={{ display: "flex", flexDirection: "column", gap: 4 }}>
        <div style={{ display: "inline-flex", alignItems: "center", gap: 6, fontSize: 12.5, fontWeight: 600 }}>
          <CalendarClock size={14} style={{ color: "#6366f1", flexShrink: 0 }} />
          <span>{dateTimeLine}</span>
        </div>
        {roomText && (
          <div style={{ fontSize: 12, fontWeight: 600, opacity: 0.78, paddingLeft: 20 }}>
            {/^room\b|^online\b/i.test(roomText) ? roomText : `Room ${roomText}`}
          </div>
        )}
      </div>

      <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", gap: 8, marginTop: 2 }}>
        <span
          style={{
            display: "inline-flex",
            alignItems: "center",
            gap: 5,
            padding: "4px 9px",
            borderRadius: 999,
            border: "1px solid var(--border, #cbd5e1)",
            fontSize: 11,
            fontWeight: 700,
            opacity: 0.85,
          }}
        >
          {countdown}
        </span>
        <span
          style={{
            display: "inline-flex",
            alignItems: "center",
            gap: 5,
            padding: "5px 12px",
            borderRadius: 999,
            background: "color-mix(in srgb, #6366f1 14%, transparent)",
            border: "1px solid color-mix(in srgb, #6366f1 28%, transparent)",
            color: "#4f46e5",
            fontSize: 11.5,
            fontWeight: 700,
          }}
        >
          View Syllabus →
        </span>
      </div>
    </div>
  );
}

function NoticeCard({
  notice: n,
  ctx,
  batch,
  state,
  read,
  previews,
  attachment,
  attachmentsList,
  poll,
  resource,
  onVote,
  editable,
  search,
  onLike,
  onReact,
  onReminder,
  onComments,
  onReaders,
  onOpenDetail,
  onOpenAssessment,
  onEdit,
  onDelete,
  markRead,
}: {
  notice: Row;
  ctx: Context;
  batch: string;
  state: Row;
  read: Row;
  previews: Row[];
  attachment?: { id: string; url: string; fileName: string; sizeBytes: number };
  attachmentsList?: NoticeAttachmentItem[];
  poll?: Row;
  resource?: Row;
  onVote?: (pollId: string, optionId: string) => Promise<void>;
  editable: boolean;
  search: string;
  onLike: (liked: boolean) => Promise<void>;
  onReact?: (emoji: string) => Promise<void>;
  onReminder: () => void;
  onComments: () => void;
  onReaders: (triggerRef?: React.RefObject<HTMLElement | null>) => void;
  onOpenDetail: () => void;
  onOpenAssessment?: (id: string) => void;
  onEdit: () => void;
  onDelete: () => void;
  markRead: () => void;
}) {
  const [lightboxState, setLightboxState] = useState<{
    images: Array<{ url: string; fileName?: string }>;
    initialIndex: number;
  } | null>(null);
  const [copiedShare, setCopiedShare] = useState(false);
  const [expanded, setExpanded] = useState(false),
    [menu, setMenu] = useState(false),
    [liked, setLiked] = useState(!!state.is_liked),
    [myReaction, setMyReaction] = useState<string | null>(
      state.my_reaction ? String(state.my_reaction) : state.is_liked ? "❤️" : null,
    ),
    [reactionPickerOpen, setReactionPickerOpen] = useState(false),
    [pending, setPending] = useState(false),
    [reminderDue, setReminderDue] = useState(false);
  const [translated, setTranslated] = useState<Row | null>(null),
    [showTranslation, setShowTranslation] = useState(false),
    [translating, setTranslating] = useState(false),
    [translationError, setTranslationError] = useState<unknown>(null);
  const translationRequest = useRef<string | null>(null);
  useEffect(() => {
    setTranslated(null);
    setShowTranslation(false);
    setTranslationError(null);
    translationRequest.current = null;
  }, [n.id, n.title, n.body, batch]);
  const ref = useRef<HTMLElement>(null);
  const seenBtnRef = useRef<HTMLButtonElement>(null);
  const canViewReaders = canViewNoticeReaders(n, ctx);
  const seen = useRef(false);
  useEffect(() => {
    setLiked(!!state.is_liked);
    setMyReaction(state.my_reaction ? String(state.my_reaction) : state.is_liked ? "❤️" : null);
  }, [state.is_liked, state.my_reaction]);

  const reactionPills = (() => {
    const serverSummary: Array<{ emoji: string; count: number }> = Array.isArray(state.reaction_summary)
      ? state.reaction_summary
          .map((r: Row) => ({ emoji: String(r.emoji || "❤️"), count: Number(r.count || 0) }))
          .filter((r: { emoji: string; count: number }) => r.count > 0)
      : [];
    const serverMine = state.my_reaction ? String(state.my_reaction) : state.is_liked ? "❤️" : null;
    if (serverMine === myReaction) return serverSummary;
    const map = new Map<string, number>();
    for (const item of serverSummary) map.set(item.emoji, item.count);
    if (serverMine) {
      const prev = (map.get(serverMine) || 0) - 1;
      if (prev > 0) map.set(serverMine, prev);
      else map.delete(serverMine);
    }
    if (myReaction) {
      map.set(myReaction, (map.get(myReaction) || 0) + 1);
    }
    return Array.from(map.entries())
      .map(([emoji, count]) => ({ emoji, count }))
      .sort((a, b) => b.count - a.count);
  })();

  const triggerEmojiReact = async (emoji: string) => {
    if (pending) return;
    setPending(true);
    setReactionPickerOpen(false);
    const prevReaction = myReaction;
    const prevLiked = liked;
    const nextReaction = prevReaction === emoji ? null : emoji;
    setMyReaction(nextReaction);
    setLiked(nextReaction !== null);
    try {
      if (onReact) {
        await onReact(emoji);
      } else {
        await onLike(nextReaction !== null);
      }
    } catch {
      setMyReaction(prevReaction);
      setLiked(prevLiked);
    } finally {
      setPending(false);
    }
  };
  useEffect(() => {
    if (!ref.current || read.read_by_me || n.author_id === ctx.user) return;
    let timer: ReturnType<typeof setTimeout>;
    const observer = new IntersectionObserver(
      (entries) => {
        clearTimeout(timer);
        if (entries[0].isIntersecting && !seen.current)
          timer = setTimeout(() => {
            if (document.visibilityState === "visible" && navigator.onLine) {
              seen.current = true;
              markRead();
            }
          }, 1200);
      },
      { threshold: 0.5 },
    );
    observer.observe(ref.current);
    return () => {
      clearTimeout(timer);
      observer.disconnect();
    };
  }, [read.read_by_me, markRead, n.author_id, ctx.user]);
  useEffect(() => {
    if (!state.reminder_at) return;
    const due = new Date(state.reminder_at).getTime();
    const timer = setInterval(() => {
      if (Date.now() >= due) {
        setReminderDue(true);
        clearInterval(timer);
      }
    }, 15000);
    return () => clearInterval(timer);
  }, [state.reminder_at]);
  const kind = poll
    ? "poll"
    : n.resource_id
      ? "resource"
      : n.class_change_id
        ? "cancelled"
        : "general";
  const rawBody = String((showTranslation ? translated?.body : n.body) || "");
  const assessmentMatch = rawBody.match(/\[assessment_id:([^\]]+)\]/);
  const assessmentId = assessmentMatch ? assessmentMatch[1] : null;
  const body = rawBody
    .replace(/\s*\[assessment_id:[^\]]*\]\s*/g, "")
    .replace(/\n*Tap below to view full syllabus & details\.?/gi, "")
    .trimEnd();
  const rawLines = body.split("\n");
  const hasLineOverflow = rawLines.length > 5;
  const isCharOverflow = body.length > 350;
  const isOverflow = hasLineOverflow || isCharOverflow;
  const text = (() => {
    if (expanded || !isOverflow) return body;
    if (hasLineOverflow) {
      const preview = rawLines.slice(0, 5).join("\n").trimEnd();
      return preview.length > 280 ? truncateSafely(preview, 280) : preview;
    }
    return truncateSafely(body, 280);
  })();

  const handleLinkClick = (e: React.MouseEvent) => {
    e.stopPropagation();
  };

  const handleBodyClick = () => {
    const selection = window.getSelection();
    if (selection && selection.toString().trim().length > 0) {
      return;
    }
    if (isOverflow) {
      setExpanded(!expanded);
    }
  };



  return (
    <article ref={ref} className={`notice-card ${kind}`}>
      <span className="notice-accent" />
      <div className="notice-menu">
        <button
          className="icon"
          aria-label="Notice options"
          aria-expanded={menu}
          onClick={(e) => {
            e.stopPropagation();
            setMenu(!menu);
          }}
        >
          <MoreVertical size={18} />
        </button>
        {menu && (
          <div className="dropdown" onClick={(e) => e.stopPropagation()}>
            <button
              onClick={async () => {
                setMenu(false);
                const bodySlugMatch = n.body ? /https:\/\/classmatebd\.vercel\.app\/r\/([a-zA-Z0-9_\-]+)/.exec(n.body) : null;
                const slug = resource?.slug || (bodySlugMatch ? bodySlugMatch[1] : n.resource_id);
                const shareUrl = n.resource_id
                  ? `https://classmatebd.vercel.app/r/${slug}`
                  : `https://classmatebd.vercel.app/n/${n.id}`;
                const shareTitle = (n.resource_id && resource?.title) ? resource.title : (n.title || "Notice");
                let shareText = n.resource_id ? `${shareTitle}\n${shareUrl}` : (n.title || "Notice");

                if (assessmentId) {
                  try {
                    const { data: a } = await supabase()
                      .schema("classmate")
                      .from("assessments")
                      .select("*")
                      .eq("id", assessmentId)
                      .maybeSingle();
                    if (a) {
                      shareText = `📝 ${n.title || "Upcoming Test"}\n\nTitle: ${a.title}\n📅 Date: ${a.deadline_date}${a.deadline_time ? ` at ${a.deadline_time}` : ""}${a.room ? `\n📍 Venue: ${/^\d+$/.test(a.room.trim()) ? `Room ${a.room.trim()}` : a.room.trim()}` : ""}${a.syllabus ? `\n\n📖 Syllabus:\n${a.syllabus.trim()}` : ""}\n\n🔗 View Notice: ${shareUrl}`;
                    }
                  } catch {
                    // ignore
                  }
                }

                if (typeof navigator !== "undefined" && navigator.share) {
                  try {
                    await navigator.share({ title: shareTitle, text: shareText, url: shareUrl });
                    return;
                  } catch (err: unknown) {
                    if (err instanceof Error && err.name === "AbortError") return;
                  }
                }
                if (typeof navigator !== "undefined" && navigator.clipboard) {
                  await navigator.clipboard.writeText(shareUrl);
                  setCopiedShare(true);
                  setTimeout(() => setCopiedShare(false), 1800);
                }
              }}
            >
              Share
            </button>
            {editable && (
              <>
                <button
                  onClick={() => {
                    setMenu(false);
                    onEdit();
                  }}
                >
                  Edit
                </button>
                <button
                  className="danger"
                  onClick={() => {
                    setMenu(false);
                    onDelete();
                  }}
                >
                  Delete
                </button>
              </>
            )}
          </div>
        )}
      </div>
      <div className="notice-content">
        <h2
          className={`${isOverflow ? "clickable" : ""} ${
            poll ? "poll-title-unfold" : ""
          } ${
            (n.title?.length || 0) > 100
              ? "notice-title-shrink-lg"
              : (n.title?.length || 0) > 50
              ? "notice-title-shrink-md"
              : ""
          }`}
          onClick={() => {
            if (isOverflow) setExpanded(!expanded);
          }}
          title={isOverflow ? "Click to expand or collapse notice" : undefined}
        >
          <Highlight
            text={showTranslation ? translated?.title || n.title : n.title}
            search={search}
          />
        </h2>
        {assessmentId && !showTranslation ? (
          <EmbeddedTestCard
            title={String(n.title || "")}
            rawBody={body}
            onOpen={() => {
              onOpenAssessment ? onOpenAssessment(assessmentId) : (window.location.hash = `#upcoming?id=${assessmentId}`);
            }}
          />
        ) : body.trim().length > 0 ? (
          <div
            className={`notice-body ${expanded ? "expanded" : ""} ${isOverflow ? "clickable" : ""}`}
            onClick={handleBodyClick}
          >
            <WhatsAppText text={text} search={search} />
            {isOverflow && (
              <button
                type="button"
                className="inline accent notice-inline-toggle"
                onClick={(e) => {
                  e.stopPropagation();
                  setExpanded(!expanded);
                }}
              >
                {expanded ? "  see less" : " … see more"}
              </button>
            )}
          </div>
        ) : null}
        {poll && (
          <M3PollView
            poll={poll}
            onVote={(optId) => onVote?.(poll.poll_id || poll.id, optId)}
          />
        )}
        {((attachmentsList && attachmentsList.length > 0) || attachment?.url) && (
          <NoticeAttachmentsView
            attachments={
              attachmentsList && attachmentsList.length > 0
                ? attachmentsList
                : attachment
                ? [{ ...attachment, mimeType: "image/jpeg" }]
                : []
            }
            onImageClick={(item, index, allImages) => {
              setLightboxState({
                images: allImages.map((img) => ({ url: img.url, fileName: img.fileName })),
                initialIndex: index,
              });
            }}
          />
        )}
        {lightboxState && (
          <NoticeImageLightbox
            images={lightboxState.images}
            initialIndex={lightboxState.initialIndex}
            onClose={() => setLightboxState(null)}
          />
        )}
        <div className="timestamp" style={{ marginTop: 6, fontSize: "0.75rem", opacity: 0.72, display: "flex", alignItems: "center", gap: 6 }}>
          <CalendarClock size={12} />
          <span>{formatStamp(n.published_at)}</span>
          {copiedShare && (
            <span style={{ marginLeft: "auto", color: "#10b981", fontWeight: 600 }}>Link copied</span>
          )}
        </div>
        {n.resource_id && (() => {
          const isLink = resource?.file_type === "link" || Boolean(resource?.link_url);
          const isDrive = Boolean(resource?.link_url && /drive\.google\.com|docs\.google\.com/i.test(resource.link_url));
          return (
            <button
              className="quick-file"
              onClick={() => {
                if (isLink && resource?.link_url) {
                  window.open(resource.link_url, "_blank", "noopener,noreferrer");
                  return;
                }
                const bodySlugMatch = n.body ? /https:\/\/classmatebd\.vercel\.app\/r\/([a-zA-Z0-9_\-]+)/.exec(n.body) : null;
                const slug = resource?.slug || (bodySlugMatch ? bodySlugMatch[1] : n.resource_id);
                window.open(`/r/${slug}`, "_blank");
              }}
            >
              {isLink ? <Link size={17} /> : <FileText size={18} />}
              <span>
                {resource?.title ? resource.title : "Open resource"}
                {isDrive ? " · Google Drive" : isLink ? " · External Link" : ""}
              </span>
              <ExternalLink size={14} />
            </button>
          );
        })()}
        {!poll && (
          <img
            className="notice-illustration"
            src={`/notice-${kind}.svg`}
            alt=""
            aria-hidden="true"
          />
        )}
      </div>
    </article>
  );
}
function DoubleCheckIcon({
  size = 15,
  className = "",
}: {
  size?: number;
  className?: string;
}) {
  const width = size;
  const height = Math.round((size * 11) / 16);
  return (
    <svg
      width={width}
      height={height}
      className={`wa-double-check-svg ${className}`}
      viewBox="0 0 20 14"
      fill="none"
      stroke="currentColor"
      strokeWidth="2"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      style={{
        width: `${width}px`,
        height: `${height}px`,
        maxWidth: `${width}px`,
        maxHeight: `${height}px`,
        flexShrink: 0,
        display: "inline-block",
        verticalAlign: "middle",
      }}
    >
      <path d="M1 7.5L5 11.5L14 2.5" />
      <path d="M6 7.5L10 11.5L19 2.5" />
    </svg>
  );
}

const AVATAR_PALETTE = [
  "#00A884",
  "#3B82F6",
  "#8B5CF6",
  "#EC4899",
  "#F59E0B",
  "#10B981",
  "#06B6D4",
  "#F97316",
];

function getAvatarColor(name: string) {
  let hash = 0;
  for (let i = 0; i < name.length; i++) {
    hash = name.charCodeAt(i) + ((hash << 5) - hash);
  }
  return AVATAR_PALETTE[Math.abs(hash) % AVATAR_PALETTE.length];
}

function getInitialLetter(name: string) {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  if (!parts.length) return "C";
  if (parts.length === 1) return parts[0].slice(0, 1).toUpperCase();
  return (parts[0].slice(0, 1) + parts[1].slice(0, 1)).toUpperCase();
}

function ReaderAvatar({
  src,
  name,
}: {
  src?: string | null;
  name: string;
}) {
  const [failed, setFailed] = useState(false);
  const initial = getInitialLetter(name);
  const initialBg = getAvatarColor(name);

  if (!src || !src.startsWith("https://") || failed) {
    return (
      <div
        className="wa-avatar-initial"
        style={{ backgroundColor: initialBg }}
        aria-hidden="true"
      >
        {initial}
      </div>
    );
  }

  return (
    <img
      src={src}
      alt={name}
      className="wa-reader-avatar"
      onError={() => setFailed(true)}
    />
  );
}

function ReaderList({
  notice,
  ctx,
  receiptsEnabled,
  triggerRef,
  close,
}: {
  notice: Row;
  ctx: Context;
  receiptsEnabled: boolean;
  triggerRef?: React.RefObject<HTMLElement | null>;
  close: () => void;
}) {
  const canView = canViewNoticeReaders(notice, ctx);
  const readers = useInfiniteQuery({
    queryKey: [ctx.user, ctx.batch, "readers", notice.id],
    initialPageParam: null as Row | null,
    enabled: canView,
    queryFn: ({ pageParam }) =>
      rpc<Row[]>("notice_readers_page", {
        target_notice: notice.id,
        before_time: pageParam?.read_at || null,
        before_id: pageParam?.profile_id || null,
        page_size: 50,
      }),
    getNextPageParam: (last) => (last.length === 50 ? last.at(-1) : undefined),
  });

  const allReaders = (readers.data?.pages.flat() || []).filter(
    (p) =>
      p.profile_id !== notice.author_id &&
      !(
        ctx.owner &&
        !receiptsEnabled &&
        p.profile_id === ctx.user
      ),
  );

  const seenCount = allReaders.length;

  const bubbleTime = (() => {
    try {
      return formatStamp(notice.published_at || notice.created_at || new Date().toISOString());
    } catch {
      return "—";
    }
  })();

  return (
    <Modal
      className="receipts-modal"
      ariaLabelledBy="receipts-modal-title"
      triggerRef={triggerRef}
      close={close}
    >
      <div className="wa-message-info-shell">
        {/* Header: WhatsApp Message Info */}
        <div className="wa-message-info-header">
          <div className="wa-message-info-header-title">
            <button
              type="button"
              onClick={close}
              className="wa-header-back-btn"
              aria-label="Back"
            >
              <ArrowLeft size={20} />
            </button>
            <span id="receipts-modal-title">Message info</span>
          </div>
          <button
            type="button"
            onClick={close}
            className="wa-header-close-btn"
            aria-label="Close"
          >
            <X size={20} />
          </button>
        </div>

        {/* Pinned Notice Preview Card */}
        <div className="wa-notice-preview-container">
          <div
            className={`wa-notice-preview-card ${
              notice.class_change_id
                ? "cancelled"
                : notice.resource_id
                  ? "resource"
                  : "general"
            }`}
          >
            <div className="wa-notice-preview-tag">
              {notice.class_change_id
                ? "Class Cancellation"
                : notice.resource_id
                  ? "Resource Notice"
                  : "General Notice"}
            </div>
            {notice.title && (
              <div className="wa-notice-preview-title">{notice.title}</div>
            )}
            {notice.body && (
              <div className="wa-notice-preview-body">
                <WhatsAppText
                  text={String(notice.body)
                    .replace(/\s*\[assessment_id:[^\]]*\]\s*/g, "")
                    .trimEnd()}
                />
              </div>
            )}
            <div className="wa-notice-preview-meta">
              <span>{bubbleTime}</span>
              <div className="wa-seen-indicator">
                <DoubleCheckIcon size={15} />
                <span>Seen by {seenCount}</span>
              </div>
            </div>
          </div>
        </div>

        {/* Scrollable Container */}
        <div className="wa-message-info-body">
          {/* "Read by" Section Card */}
          <div className="wa-read-by-section">
            <div className="wa-read-by-header">
              <span>Seen by {seenCount}</span>
              <div className="wa-read-by-badge">
                <DoubleCheckIcon size={15} />
              </div>
            </div>

            <ErrorBox error={readers.error} />

            {readers.isPending ? (
              <div style={{ padding: "20px" }}>
                <Skeleton />
              </div>
            ) : allReaders.length === 0 ? (
              <div className="wa-empty-readers">
                No one has read this notice yet
              </div>
            ) : (
              <div className="wa-readers-list">
                {allReaders.map((p) => {
                  return (
                    <div className="wa-reader-item" key={p.profile_id}>
                      <ReaderAvatar src={p.avatar_url} name={p.reader_name} />
                      <div className="wa-reader-meta">
                        <span className="wa-reader-name truncate" title={p.reader_name}>
                          {p.reader_name}
                        </span>
                        <span className="wa-reader-time">
                          {p.read_at ? formatStamp(p.read_at) : "—"}
                        </span>
                      </div>
                    </div>
                  );
                })}
              </div>
            )}

            {readers.hasNextPage && (
              <div className="wa-load-more">
                <button
                  type="button"
                  disabled={readers.isFetching}
                  onClick={() => readers.fetchNextPage()}
                  className="wa-load-more-btn"
                >
                  {readers.isFetching ? "Loading..." : "Load 50 more"}
                </button>
              </div>
            )}
          </div>
        </div>
      </div>
    </Modal>
  );
}


export function NoticeDetailModal({
  notice,
  resource,
  attachment,
  attachmentsList,
  close,
}: {
  notice: Row;
  resource?: Row;
  attachment?: { id: string; url: string; fileName: string; sizeBytes: number };
  attachmentsList?: NoticeAttachmentItem[];
  close: () => void;
}) {
  const [copied, setCopied] = useState(false);
  const [lightboxState, setLightboxState] = useState<{
    images: Array<{ url: string; fileName?: string }>;
    initialIndex: number;
  } | null>(null);

  useEffect(() => {
    if (notice?.id) {
      trackEvent("notice_detail_view", {
        notice_id: notice.id,
        category: notice.category || "general",
      });
    }
  }, [notice?.id]);

  const copyNotice = async () => {
    let text = `${notice.title || ""}\n\n${notice.body || ""}`.replace(/\s*\[assessment_id:[^\]]*\]\s*/g, "").trim();
    const m = String(notice.body).match(/\[assessment_id:([^\]]+)\]/);
    if (m && m[1]) {
      try {
        const { data: a } = await supabase()
          .schema("classmate")
          .from("assessments")
          .select("*")
          .eq("id", m[1].trim())
          .maybeSingle();
        if (a) {
          text = `📝 ${notice.title || "Upcoming Assessment"}\n\nTitle: ${a.title}\n📅 Deadline: ${a.deadline_date}${a.deadline_time ? ` at ${a.deadline_time}` : ""}${a.room ? `\n📍 Venue: ${/^\d+$/.test(a.room.trim()) ? `Room ${a.room.trim()}` : a.room.trim()}` : ""}${a.syllabus ? `\n\n📖 Syllabus:\n${a.syllabus.trim()}` : ""}\n\n🔗 View Notice: https://classmatebd.vercel.app/n/${notice.id}`;
        }
      } catch {
        // ignore
      }
    }
    navigator.clipboard
      .writeText(text)
      .then(() => {
        setCopied(true);
        setTimeout(() => setCopied(false), 2000);
      })
      .catch(() => {});
  };

  return (
    <Modal title={notice.title || "Notice"} close={close}>
      <div className="notice-detail-modal-shell">
        <div className="notice-detail-header">
          <h2 className="notice-detail-title">{notice.title || "Notice"}</h2>
        </div>

        <div className="notice-detail-body-scroll">
          {notice.body && (() => {
            const raw = String(notice.body);
            const m = raw.match(/\[assessment_id:([^\]]+)\]/);
            const aId = m ? m[1] : null;
            const cleanText = raw.replace(/\s*\[assessment_id:[^\]]*\]\s*/g, "").trimEnd();
            return (
              <div className="notice-detail-content">
                <WhatsAppText text={cleanText} />
                {aId && (
                  <div style={{ marginTop: 12 }}>
                    <button
                      type="button"
                      className="inline accent"
                      style={{
                        display: "inline-flex",
                        alignItems: "center",
                        gap: 6,
                        padding: "6px 14px",
                        borderRadius: 9999,
                        background: "rgba(99, 102, 241, 0.08)",
                        border: "1px solid rgba(99, 102, 241, 0.2)",
                        fontSize: "0.85rem",
                        fontWeight: 600,
                        cursor: "pointer",
                      }}
                      onClick={() => {
                        close();
                        window.location.hash = `#upcoming?id=${aId}`;
                      }}
                    >
                      <CalendarClock size={16} />
                      <span>View Assessment in Upcoming &rarr;</span>
                    </button>
                  </div>
                )}
              </div>
            );
          })()}

          {((attachmentsList && attachmentsList.length > 0) || attachment?.url) && (
            <NoticeAttachmentsView
              attachments={
                attachmentsList && attachmentsList.length > 0
                  ? attachmentsList
                  : attachment
                  ? [{ ...attachment, mimeType: "image/jpeg" }]
                  : []
              }
              inModal
              onImageClick={(item, index, allImages) => {
                setLightboxState({
                  images: allImages.map((img) => ({ url: img.url, fileName: img.fileName })),
                  initialIndex: index,
                });
              }}
            />
          )}

          {notice.resource_id && (() => {
            const isLink = resource?.file_type === "link" || Boolean(resource?.link_url);
            const isDrive = Boolean(resource?.link_url && /drive\.google\.com|docs\.google\.com/i.test(resource.link_url));
            return (
              <div className="notice-detail-resource-card">
                <div style={{ display: "flex", alignItems: "center", gap: 10 }}>
                  {isLink ? <Link size={22} style={{ color: "var(--primary)" }} /> : <FileText size={22} style={{ color: "var(--primary)" }} />}
                  <div>
                    <div style={{ fontWeight: 600, fontSize: "0.9rem" }}>
                      {resource?.title || "Attached Resource"}
                    </div>
                    <small style={{ color: "var(--muted)", fontSize: "0.75rem" }}>
                      {resource?.course_code ? `${resource.course_code} · ` : ""}
                      {isDrive ? "Google Drive Link" : isLink ? "External Link" : (resource?.file_type ? resource.file_type.toUpperCase() : "Resource")}
                      {!isLink && resource?.size_bytes ? ` · ${Math.ceil(resource.size_bytes / 1024)} KB` : ""}
                    </small>
                  </div>
                </div>
                <button
                  type="button"
                  className="secondary"
                  style={{ padding: "6px 14px", fontSize: "0.8rem" }}
                  onClick={() => {
                    if (isLink && resource?.link_url) {
                      window.open(resource.link_url, "_blank", "noopener,noreferrer");
                      return;
                    }
                    const bodySlugMatch = notice.body ? /https:\/\/classmatebd\.vercel\.app\/r\/([a-zA-Z0-9_\-]+)/.exec(notice.body) : null;
                    const slug = resource?.slug || (bodySlugMatch ? bodySlugMatch[1] : notice.resource_id);
                    window.open(`/r/${slug}`, "_blank");
                  }}
                >
                  {isLink ? "Open Link" : "View Resource"} <ExternalLink size={14} style={{ marginLeft: 4 }} />
                </button>
              </div>
            );
          })()}
        </div>

        <div className="notice-detail-footer">
          <button
            type="button"
            className="notice-detail-dismiss-btn"
            onClick={close}
          >
            Close
          </button>
          <button
            type="button"
            className="notice-detail-copy-btn"
            onClick={async () => {
              const bodySlugMatch = notice.body ? /https:\/\/classmatebd\.vercel\.app\/r\/([a-zA-Z0-9_\-]+)/.exec(notice.body) : null;
              const slug = resource?.slug || (bodySlugMatch ? bodySlugMatch[1] : notice.resource_id);
              const shareUrl = notice.resource_id
                ? `https://classmatebd.vercel.app/r/${slug}`
                : `https://classmatebd.vercel.app/n/${notice.id}`;
              const shareTitle = (notice.resource_id && resource?.title) ? resource.title : (notice.title || "Notice");
              let shareText = notice.resource_id
                ? `${shareTitle}\n${shareUrl}`
                : (notice.title || "Notice");

              const aMatch = String(notice.body).match(/\[assessment_id:([^\]]+)\]/);
              if (aMatch && aMatch[1]) {
                try {
                  const { data: a } = await supabase()
                    .schema("classmate")
                    .from("assessments")
                    .select("*")
                    .eq("id", aMatch[1].trim())
                    .maybeSingle();
                  if (a) {
                    shareText = `📝 ${notice.title || "Upcoming Assessment"}\n\nTitle: ${a.title}\n📅 Deadline: ${a.deadline_date}${a.deadline_time ? ` at ${a.deadline_time}` : ""}${a.room ? `\n📍 Venue: ${/^\d+$/.test(a.room.trim()) ? `Room ${a.room.trim()}` : a.room.trim()}` : ""}${a.syllabus ? `\n\n📖 Syllabus:\n${a.syllabus.trim()}` : ""}\n\n🔗 View Notice: ${shareUrl}`;
                  }
                } catch {
                  // ignore
                }
              }

              if (typeof navigator !== "undefined" && navigator.share) {
                try {
                  await navigator.share({
                    title: shareTitle,
                    text: shareText,
                    url: shareUrl,
                  });
                  return;
                } catch (err: unknown) {
                  if (err instanceof Error && err.name === "AbortError") {
                    return;
                  }
                  // Fallback
                }
              }
              if (typeof navigator !== "undefined" && navigator.clipboard) {
                await navigator.clipboard.writeText(shareUrl);
                setCopied(true);
                setTimeout(() => setCopied(false), 2000);
              }
            }}
          >
            {copied ? <Check size={16} /> : <Share2 size={16} />}
            <span>{copied ? "Link Copied!" : "Share Link"}</span>
          </button>
          <button
            type="button"
            className={`notice-detail-copy-btn ${copied ? "copied" : ""}`}
            onClick={copyNotice}
          >
            {copied ? <Check size={16} /> : <Copy size={16} />}
            <span>{copied ? "Copied!" : "Copy Text"}</span>
          </button>
        </div>
      </div>
      {lightboxState && (
        <NoticeImageLightbox
          images={lightboxState.images}
          initialIndex={lightboxState.initialIndex}
          onClose={() => setLightboxState(null)}
        />
      )}
    </Modal>
  );
}


/* ==========================================================================
   Material 3 Expressive Poll Component & Composer
   ========================================================================== */

function M3PollView({
  poll,
  onVote,
}: {
  poll: Row;
  onVote: (optionId: string) => Promise<void> | void;
}) {
  const [optimisticPoll, setOptimisticPoll] = useState<Row | null>(null);
  const activePoll = optimisticPoll || poll;

  useEffect(() => {
    setOptimisticPoll(null);
  }, [poll]);

  const totalVotes = Number(activePoll.total_votes || 0);
  const totalVoters = Number(activePoll.total_voters || 0);
  const isClosed = Boolean(activePoll.is_closed);
  const isMultiple = Boolean(activePoll.is_multiple_choice);
  const isAnonymous = Boolean(activePoll.is_anonymous);

  const handleOptionClick = async (optionId: string) => {
    if (isClosed) return;

    const currentOptions: Row[] = activePoll.options || [];
    const currentVotedIds = currentOptions.filter((o) => o.is_my_vote).map((o) => o.id);
    const newSelectedIds = isMultiple
      ? currentVotedIds.includes(optionId)
        ? currentVotedIds.filter((id) => id !== optionId)
        : [...currentVotedIds, optionId]
      : [optionId];

    if (!isMultiple && currentVotedIds.length === 1 && currentVotedIds[0] === optionId) {
      return;
    }

    let optTotalVotes = 0;
    const newOptions = currentOptions.map((opt) => {
      const wasVoted = Boolean(opt.is_my_vote);
      const isNowVoted = newSelectedIds.includes(opt.id);
      let count = Number(opt.votes_count || 0);
      if (!wasVoted && isNowVoted) count += 1;
      else if (wasVoted && !isNowVoted) count = Math.max(0, count - 1);
      optTotalVotes += count;
      return { ...opt, is_my_vote: isNowVoted, votes_count: count };
    });

    let optTotalVoters = Number(activePoll.total_voters || 0);
    const hadVotes = currentVotedIds.length > 0;
    const hasVotes = newSelectedIds.length > 0;
    if (!hadVotes && hasVotes) optTotalVoters += 1;
    else if (hadVotes && !hasVotes) optTotalVoters = Math.max(0, optTotalVoters - 1);

    setOptimisticPoll({
      ...activePoll,
      options: newOptions,
      total_votes: optTotalVotes,
      total_voters: optTotalVoters,
    });

    try {
      await onVote(optionId);
    } catch {
      setOptimisticPoll(null);
    }
  };

  const formatCountdown = (expiresAtStr?: string) => {
    if (!expiresAtStr) return "";
    const diff = new Date(expiresAtStr).getTime() - Date.now();
    if (diff <= 0) return "Closed";
    const hours = Math.floor(diff / (1000 * 60 * 60));
    if (hours < 24) return `Closes in ${hours}h`;
    const days = Math.floor(hours / 24);
    return `Closes in ${days}d`;
  };

  return (
    <div className="m3-poll-container">
      <div className="m3-poll-badge-row">
        <span className="m3-poll-chip">
          <BarChart2 size={12} /> POLL
        </span>
        <span className="m3-poll-subtext">
          {isMultiple ? "Multiple choice" : "Single choice"} • {isAnonymous ? "Anonymous" : "Public"}
        </span>
      </div>

      <div className="m3-poll-options">
        {(activePoll.options || []).map((opt: Row) => {
          const votesCount = Number(opt.votes_count || 0);
          const pct = totalVotes > 0 ? Math.round((votesCount / totalVotes) * 100) : 0;
          const isSelected = Boolean(opt.is_my_vote);

          return (
            <button
              key={opt.id}
              type="button"
              className={`m3-poll-option-btn ${isSelected ? "selected" : ""}`}
              disabled={isClosed}
              onClick={() => handleOptionClick(opt.id)}
            >
              <div className="m3-poll-track" style={{ width: `${pct}%` }} />
              <div className="m3-poll-content-inner">
                <div className={`m3-poll-indicator ${isMultiple ? "square" : ""}`}>
                  {isMultiple ? (
                    isSelected ? <Check size={13} strokeWidth={3} /> : null
                  ) : (
                    isSelected ? <div className="m3-poll-dot" /> : null
                  )}
                </div>
                <span className="m3-poll-text">{opt.option_text}</span>
                <div className="m3-poll-stat">
                  <span className="m3-poll-percentage">{pct}%</span>
                  <span className="m3-poll-count">
                    {votesCount} {votesCount === 1 ? "vote" : "votes"}
                  </span>
                </div>
              </div>
            </button>
          );
        })}
      </div>

      <div className="m3-poll-footer-row">
        <div className="m3-poll-voter-summary">
          <span>
            {totalVoters} {totalVoters === 1 ? "person voted" : "people voted"}
          </span>
          {totalVotes > totalVoters && (
            <span>({totalVotes} total votes)</span>
          )}
        </div>
        <div>
          {isClosed ? (
            <span className="m3-poll-closed-chip">Final Results</span>
          ) : poll.expires_at ? (
            <span>{formatCountdown(poll.expires_at)}</span>
          ) : (
            <span>Open</span>
          )}
        </div>
      </div>
    </div>
  );
}

function PollComposeForm({
  ctx,
  onCancel,
  onCreated,
}: {
  ctx: Context;
  onCancel: () => void;
  onCreated: (created?: Row) => void;
}) {
  const [question, setQuestion] = useState("");
  const [description, setDescription] = useState("");
  const [options, setOptions] = useState<string[]>(["", ""]);
  const [isMultipleChoice, setIsMultipleChoice] = useState(false);
  const [isAnonymous, setIsAnonymous] = useState(false);
  const [durationHours, setDurationHours] = useState(72);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleOptionChange = (index: number, val: string) => {
    const next = [...options];
    next[index] = val;
    setOptions(next);
  };

  const addOption = () => {
    if (options.length < 10) {
      setOptions([...options, ""]);
    }
  };

  const removeOption = (index: number) => {
    if (options.length > 2) {
      setOptions(options.filter((_, i) => i !== index));
    }
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (busy) return;
    const cleanQ = question.trim();
    if (cleanQ.length < 2) {
      setError("Please enter a question for the poll.");
      return;
    }
    const cleanOpts = options.map((o) => o.trim()).filter(Boolean);
    if (cleanOpts.length < 2) {
      setError("Please provide at least 2 options.");
      return;
    }

    setBusy(true);
    setError(null);
    try {
      const res = await rpc<Row>("publish_batch_poll", {
        target_batch: ctx.batch,
        poll_question: cleanQ,
        poll_options: cleanOpts,
        poll_description: description.trim(),
        is_multiple_choice: isMultipleChoice,
        is_anonymous: isAnonymous,
        duration_hours: durationHours > 0 ? durationHours : null,
      });
      onCreated(
        res
          ? {
              ...res,
              id: res.notice_id || res.id,
              title: res.question || cleanQ,
              body: description.trim(),
              type: "poll",
              created_at: new Date().toISOString(),
              author_id: ctx.user,
            }
          : undefined,
      );
    } catch (err: any) {
      setError(err?.message || "Failed to publish poll.");
      setBusy(false);
    }
  };

  const [showDesc, setShowDesc] = useState(false);

  return (
    <form onSubmit={handleSubmit} className="cm-poll-form">
      <label className="cm-post-notice-field">
        <span>Question *</span>
        <input
          type="text"
          className="cm-poll-input"
          required
          placeholder="e.g. Which date works best for the makeup lab?"
          value={question}
          onChange={(e) => setQuestion(e.target.value)}
          maxLength={300}
        />
      </label>

      <div className="cm-ai-title-row">
        <button
          type="button"
          className={`cm-ai-title-toggle ${showDesc ? "active" : ""}`}
          onClick={() => {
            setShowDesc((v) => {
              if (v) setDescription("");
              return !v;
            });
          }}
        >
          <span>{showDesc ? "Hide note" : "+ Add note (optional)"}</span>
        </button>
      </div>

      {showDesc && (
        <label className="cm-post-notice-field">
          <textarea
            className="cm-poll-textarea"
            placeholder="Optional context or instructions…"
            value={description}
            onChange={(e) => setDescription(e.target.value)}
            rows={2}
            maxLength={2000}
            autoFocus
          />
        </label>
      )}

      <div className="cm-post-notice-field">
        <span>Options</span>
        <div className="cm-poll-options">
          {options.map((opt, idx) => (
            <div key={idx} className="cm-poll-option-row">
              <span className="cm-poll-option-badge" aria-hidden="true">
                {idx + 1}
              </span>
              <input
                type="text"
                className="cm-poll-input"
                placeholder={`Option ${idx + 1}`}
                value={opt}
                required
                onChange={(e) => handleOptionChange(idx, e.target.value)}
                maxLength={200}
              />
              {options.length > 2 && (
                <button
                  type="button"
                  className="cm-poll-option-remove"
                  title="Remove option"
                  aria-label={`Remove option ${idx + 1}`}
                  onClick={() => removeOption(idx)}
                >
                  <X size={14} />
                </button>
              )}
            </div>
          ))}
        </div>
        {options.length < 10 && (
          <button
            type="button"
            className="cm-poll-add-option"
            onClick={addOption}
          >
            <Plus size={14} />
            <span>Add option</span>
          </button>
        )}
      </div>

      <div className="cm-poll-settings">
        <button
          type="button"
          role="switch"
          aria-checked={isMultipleChoice}
          className="cm-poll-setting-row"
          onClick={() => setIsMultipleChoice((v) => !v)}
        >
          <span>Allow multiple answers</span>
          <span className={`cm-ios-switch ${isMultipleChoice ? "on" : ""}`} aria-hidden="true">
            <span className="cm-ios-thumb" />
          </span>
        </button>
        <button
          type="button"
          role="switch"
          aria-checked={isAnonymous}
          className="cm-poll-setting-row"
          onClick={() => setIsAnonymous((v) => !v)}
        >
          <span>Anonymous voting</span>
          <span className={`cm-ios-switch ${isAnonymous ? "on" : ""}`} aria-hidden="true">
            <span className="cm-ios-thumb" />
          </span>
        </button>
        <div className="cm-poll-setting-row is-select">
          <span>Duration</span>
          <select
            className="cm-styled-select cm-poll-duration-select"
            aria-label="Poll duration"
            value={durationHours}
            onChange={(e) => setDurationHours(Number(e.target.value))}
          >
            <option value={24}>24 hours</option>
            <option value={72}>3 days</option>
            <option value={168}>7 days</option>
            <option value={0}>No expiry</option>
          </select>
        </div>
      </div>

      {error && <div className="cm-post-notice-error">{error}</div>}

      <button type="submit" className="android-publish-btn" disabled={busy}>
        {busy ? (
          <>
            <LoaderCircle size={15} className="spin" />
            <span>Publishing poll…</span>
          </>
        ) : (
          "Publish Poll"
        )}
      </button>
    </form>
  );
}
