import type { Row } from "@/lib/api";

export function buildProtectedShareUrl(file: Row): string {
  const origin =
    typeof window !== "undefined" && window.location?.origin
      ? window.location.origin
      : "https://classmatebd.vercel.app";
  return `${origin}/share/${encodeURIComponent(String(file.id))}`;
}

export async function shareProtectedFile(file: Row): Promise<"shared" | "copied"> {
  const url = buildProtectedShareUrl(file);
  const title = String(file.title || "ClassMate Resource");
  const text = `${title} — Sign in to ClassMate to view or download this file.`;

  if (typeof navigator !== "undefined" && typeof navigator.share === "function") {
    try {
      await navigator.share({ title, text, url });
      return "shared";
    } catch (err: any) {
      // User cancelled share sheet — don't throw an error, fall through to clipboard? No, only ignore AbortError
      if (err?.name === "AbortError") {
        return "shared";
      }
    }
  }

  if (typeof navigator !== "undefined" && navigator.clipboard?.writeText) {
    await navigator.clipboard.writeText(url);
    return "copied";
  }

  // Legacy clipboard fallback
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
