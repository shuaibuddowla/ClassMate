import type { Row } from "@/lib/api";

function getOrigin(): string {
  return typeof window !== "undefined" && window.location?.origin
    ? window.location.origin
    : "https://classmatebd.vercel.app";
}

export function buildProtectedShareUrl(file: Row): string {
  return `${getOrigin()}/share/${encodeURIComponent(String(file.id))}`;
}

export interface FolderShareTarget {
  tab: "question-bank" | "archive";
  term?: number | string | null;
  course?: string | null;
  courseTitle?: string | null;
  batch?: string | null;
}

export function buildProtectedFolderUrl(target: FolderShareTarget): string {
  const qs = new URLSearchParams();
  qs.set("tab", target.tab);
  if (target.term !== undefined && target.term !== null && String(target.term).trim()) {
    qs.set("term", String(target.term));
  }
  if (target.course && String(target.course).trim()) {
    qs.set("course", String(target.course).trim());
  }
  if (target.courseTitle && String(target.courseTitle).trim()) {
    qs.set("title", String(target.courseTitle).trim());
  }
  if (target.batch && String(target.batch).trim()) {
    qs.set("batch", String(target.batch).trim());
  }
  return `${getOrigin()}/share/folder?${qs.toString()}`;
}

async function copyOrShare(title: string, text: string, url: string): Promise<"shared" | "copied"> {
  if (typeof navigator !== "undefined" && typeof navigator.share === "function") {
    try {
      await navigator.share({ title, text, url });
      return "shared";
    } catch (err: any) {
      if (err?.name === "AbortError") {
        return "shared";
      }
    }
  }

  if (typeof navigator !== "undefined" && navigator.clipboard?.writeText) {
    await navigator.clipboard.writeText(url);
    return "copied";
  }

  const ta = document.createElement("textarea");
  ta.value = url;
  ta.style.position = "fixed";
  ta.style.opacity = "0";
  document.body.appendChild(ta);
  ta.select();
  document.execCommand("copy");
  document.body.removeChild(ta);
  return "copied";
}

export async function shareProtectedFile(file: Row): Promise<"shared" | "copied"> {
  const url = buildProtectedShareUrl(file);
  const title = String(file.title || "ClassMate Resource");
  return copyOrShare(title, `${title} — Sign in to ClassMate to view or download this file.`, url);
}

export async function shareProtectedFolder(
  target: FolderShareTarget,
  label: string,
): Promise<"shared" | "copied"> {
  const url = buildProtectedFolderUrl(target);
  return copyOrShare(
    label,
    `${label} — Sign in to ClassMate to open this folder.`,
    url,
  );
}
