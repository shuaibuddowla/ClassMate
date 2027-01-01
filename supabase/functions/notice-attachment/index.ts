import { createClient } from "npm:@supabase/supabase-js@2.57.0";
import { presignR2Url, signedR2Fetch, type R2Credentials } from "../_shared/r2-sigv4.ts";

const NOTICE_PREFIX = "r2_notice:";
const DEFAULT_NOTICE_BUCKET = "classmate-notice-attachments";
const LIMIT_BYTES = 10_630_044_057; // 9.90 GB strict free-tier border limit
const MAX_FILE_BYTES = 104_857_600; // 100 MB per attachment

let ensuredBucketCache: string | null = null;
let ensuredCorsCache: string | null = null;

const EXT_MIME_MAP: Record<string, string> = {
  jpg: "image/jpeg",
  jpeg: "image/jpeg",
  png: "image/png",
  webp: "image/webp",
  gif: "image/gif",
  heic: "image/heic",
  heif: "image/heif",
  bmp: "image/bmp",
  svg: "image/svg+xml",
  pdf: "application/pdf",
  doc: "application/msword",
  docx: "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
  ppt: "application/vnd.ms-powerpoint",
  pptx: "application/vnd.openxmlformats-officedocument.presentationml.presentation",
  xls: "application/vnd.ms-excel",
  xlsx: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
  odt: "application/vnd.oasis.opendocument.text",
  ods: "application/vnd.oasis.opendocument.spreadsheet",
  odp: "application/vnd.oasis.opendocument.presentation",
  zip: "application/zip",
  rar: "application/x-rar-compressed",
  "7z": "application/x-7z-compressed",
  tar: "application/x-tar",
  gz: "application/x-gzip",
  txt: "text/plain",
  csv: "text/csv",
  md: "text/markdown",
  rtf: "application/rtf",
};

function isAllowedMime(mime: string): boolean {
  return (
    mime.startsWith("image/") ||
    mime.startsWith("text/") ||
    mime.startsWith("application/vnd.") ||
    mime.startsWith("application/x-") ||
    mime.startsWith("application/wps-office.") ||
    mime === "application/pdf" ||
    mime === "application/msword" ||
    mime === "application/zip" ||
    mime === "application/rtf" ||
    mime === "application/csv" ||
    mime === "application/octet-stream"
  );
}

function normalizeMimeType(fileName: string, rawMime: string): string {
  const cleaned = (rawMime || "").split(";")[0].trim().toLowerCase();
  const ext = fileName.includes(".")
    ? fileName.split(".").pop()!.trim().toLowerCase()
    : "";
  if (cleaned && cleaned !== "application/octet-stream" && isAllowedMime(cleaned)) {
    return cleaned;
  }
  if (ext && EXT_MIME_MAP[ext]) {
    return EXT_MIME_MAP[ext];
  }
  if (cleaned && isAllowedMime(cleaned)) {
    return cleaned;
  }
  return "application/octet-stream";
}

function sanitizeFileName(raw: string): string {
  const trimmed = (raw || "").trim();
  const safe = trimmed.replace(/[^A-Za-z0-9._-]/g, "_").slice(0, 160);
  return safe || "attachment";
}

function buildCorsHeaders(origin: string | null): Headers {
  const allowedEnv = (Deno.env.get("CLASSMATE_WEB_ORIGINS") || "")
    .split(",")
    .map((v) => v.trim())
    .filter(Boolean);
  const allowed = new Set([
    ...allowedEnv,
    "https://classmatebd.vercel.app",
    "http://localhost:3000",
    "http://127.0.0.1:3000",
  ]);
  const headers = new Headers({
    Vary: "Origin",
    "Access-Control-Allow-Methods": "GET, HEAD, POST, OPTIONS",
    "Access-Control-Allow-Headers": "authorization, apikey, content-type, x-client-info",
    "Access-Control-Max-Age": "600",
  });
  if (origin && allowed.has(origin)) {
    headers.set("Access-Control-Allow-Origin", origin);
  }
  return headers;
}

function buildCorsXml(origins: string[]): string {
  const originTags = origins
    .map((o) => `<AllowedOrigin>${o.replace(/&/g, "&amp;").replace(/</g, "&lt;")}</AllowedOrigin>`)
    .join("");
  return `<?xml version="1.0" encoding="UTF-8"?><CORSConfiguration xmlns="http://s3.amazonaws.com/doc/2006-03-01/"><CORSRule>${originTags}<AllowedMethod>GET</AllowedMethod><AllowedMethod>HEAD</AllowedMethod><AllowedMethod>PUT</AllowedMethod><AllowedHeader>*</AllowedHeader><ExposeHeader>ETag</ExposeHeader><ExposeHeader>Content-Length</ExposeHeader><ExposeHeader>Content-Type</ExposeHeader><MaxAgeSeconds>3600</MaxAgeSeconds></CORSRule></CORSConfiguration>`;
}

async function ensureNoticeBucketAndCors(
  creds: R2Credentials,
  bucketName: string,
  allowedOrigins: string[],
): Promise<{ ready: boolean; created: boolean; corsConfigured: boolean; error?: string }> {
  let created = false;
  if (ensuredBucketCache !== bucketName) {
    const headRes = await signedR2Fetch({
      creds,
      method: "HEAD",
      bucket: bucketName,
    });
    if (headRes.ok) {
      ensuredBucketCache = bucketName;
    } else if (headRes.status === 404) {
      const createRes = await signedR2Fetch({
        creds,
        method: "PUT",
        bucket: bucketName,
      });
      const createBody = await createRes.text().catch(() => "");
      if (createRes.ok || createRes.status === 409) {
        created = createRes.ok;
        ensuredBucketCache = bucketName;
      } else {
        return {
          ready: false,
          created: false,
          corsConfigured: false,
          error: `Could not auto-create R2 bucket '${bucketName}' (HTTP ${createRes.status}): ${createBody.slice(0, 240)}`,
        };
      }
    } else {
      const errBody = await headRes.text().catch(() => "");
      return {
        ready: false,
        created: false,
        corsConfigured: false,
        error: `Cannot access R2 bucket '${bucketName}' (HTTP ${headRes.status}): ${errBody.slice(0, 240)}`,
      };
    }
  }

  let corsConfigured = ensuredCorsCache === bucketName;
  if (!corsConfigured) {
    try {
      const origins = Array.from(
        new Set([
          ...allowedOrigins,
          "https://classmatebd.vercel.app",
          "http://localhost:3000",
          "http://127.0.0.1:3000",
        ]),
      );
      const corsRes = await signedR2Fetch({
        creds,
        method: "PUT",
        bucket: bucketName,
        queryParams: { cors: "" },
        body: buildCorsXml(origins),
        contentType: "application/xml",
      });
      await corsRes.text().catch(() => "");
      if (corsRes.ok) {
        ensuredCorsCache = bucketName;
        corsConfigured = true;
      }
    } catch {
      // Ignore if token doesn't allow PutBucketCors on manually configured bucket
    }
  }

  return { ready: true, created, corsConfigured };
}

Deno.serve(async (request) => {
  const origin = request.headers.get("Origin");
  const corsHeaders = buildCorsHeaders(origin);

  const respond = (body: BodyInit | null, status: number, extraHeaders?: Record<string, string>) => {
    const h = new Headers(corsHeaders);
    if (extraHeaders) {
      for (const [k, v] of Object.entries(extraHeaders)) h.set(k, v);
    }
    return new Response(body, { status, headers: h });
  };

  const respondJson = (payload: unknown, status = 200, extraHeaders?: Record<string, string>) =>
    respond(JSON.stringify(payload), status, {
      "Content-Type": "application/json",
      ...extraHeaders,
    });

  if (request.method === "OPTIONS") {
    return respond(null, 204);
  }

  try {
    const supabaseUrl = (Deno.env.get("SUPABASE_URL") ?? "").replace(/\/$/, "");
    const anonKey = Deno.env.get("SB_PUBLISHABLE_KEY") || Deno.env.get("SUPABASE_ANON_KEY") || "";
    const serviceKey = Deno.env.get("SB_SECRET_KEY") || Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") || "";

    const primaryAccountId = Deno.env.get("R2_ACCOUNT_ID") ?? "";
    const secondaryAccountId = Deno.env.get("R2_2_ACCOUNT_ID") ?? "";

    // Prefer dedicated R2_NOTICE_* secrets; otherwise use Account 2 (R2_2_*) with dedicated bucket 'classmate-notice-attachments'
    const noticeAccountId =
      Deno.env.get("R2_NOTICE_ACCOUNT_ID") || secondaryAccountId || primaryAccountId;
    const noticeAccessKeyId =
      Deno.env.get("R2_NOTICE_ACCESS_KEY_ID") ||
      Deno.env.get("R2_2_ACCESS_KEY_ID") ||
      Deno.env.get("R2_ACCESS_KEY_ID") ||
      "";
    const noticeSecretAccessKey =
      Deno.env.get("R2_NOTICE_SECRET_ACCESS_KEY") ||
      Deno.env.get("R2_2_SECRET_ACCESS_KEY") ||
      Deno.env.get("R2_SECRET_ACCESS_KEY_2") ||
      Deno.env.get("R2_SECRET_ACCESS_KEY") ||
      "";
    const noticeBucket = (Deno.env.get("R2_NOTICE_BUCKET") || DEFAULT_NOTICE_BUCKET).trim();

    if (![supabaseUrl, anonKey, serviceKey, noticeAccountId, noticeAccessKeyId, noticeSecretAccessKey, noticeBucket].every(Boolean)) {
      return respondJson({ error: "Notice R2 storage configuration is incomplete." }, 503);
    }

    const creds: R2Credentials = {
      accountId: noticeAccountId,
      accessKeyId: noticeAccessKeyId,
      secretAccessKey: noticeSecretAccessKey,
    };

    const allowedOrigins = (Deno.env.get("CLASSMATE_WEB_ORIGINS") || "")
      .split(",")
      .map((v) => v.trim())
      .filter(Boolean);

    const reqUrl = new URL(request.url);

    // -------------------------------------------------------------------------
    // GET / HEAD: Stream-free 302 redirect (or HEAD metadata) for r2_notice:*
    // -------------------------------------------------------------------------
    if (request.method === "GET" || request.method === "HEAD") {
      if (reqUrl.searchParams.get("status") === "1") {
        const check = await ensureNoticeBucketAndCors(creds, noticeBucket, allowedOrigins);
        return respondJson(
          {
            ok: check.ready,
            bucket: noticeBucket,
            account_slot:
              Deno.env.get("R2_NOTICE_ACCOUNT_ID")
                ? "dedicated"
                : secondaryAccountId && noticeAccountId === secondaryAccountId
                ? "account_2"
                : "account_1",
            created: check.created,
            cors_configured: check.corsConfigured,
            limit_bytes: LIMIT_BYTES,
            error: check.error,
          },
          check.ready ? 200 : 502,
          { "Cache-Control": "no-store" },
        );
      }

      const key = (reqUrl.searchParams.get("key") || "").trim();
      if (!key.startsWith(`${NOTICE_PREFIX}notices/`) || key.includes("..")) {
        return respondJson({ error: "Invalid notice attachment key" }, 400);
      }

      const rawKey = key.slice(NOTICE_PREFIX.length);
      const adminClient = createClient(supabaseUrl, serviceKey, { auth: { persistSession: false } });
      const { data: attRow } = await adminClient
        .schema("public")
        .from("notice_attachments")
        .select("file_name,mime_type,size_bytes")
        .eq("storage_key", key)
        .maybeSingle();

      const fallbackFileName = sanitizeFileName(rawKey.split("/").pop() || "attachment");
      const fileName = sanitizeFileName(attRow?.file_name || fallbackFileName);
      const mimeType = normalizeMimeType(fileName, attRow?.mime_type || "");

      if (request.method === "HEAD") {
        const headRes = await signedR2Fetch({
          creds,
          method: "HEAD",
          bucket: noticeBucket,
          key: rawKey,
        });
        if (!headRes.ok) {
          return respond(null, headRes.status === 404 ? 404 : 502);
        }
        return respond(null, 200, {
          "Content-Type": headRes.headers.get("content-type") || mimeType,
          "Content-Length": headRes.headers.get("content-length") || String(attRow?.size_bytes ?? 0),
          "Cache-Control": "public, max-age=3000",
        });
      }

      const wantDownload = reqUrl.searchParams.get("download") === "1";
      const dispositionType = wantDownload ? "attachment" : "inline";

      const signedGetUrl = await presignR2Url({
        creds,
        method: "GET",
        bucket: noticeBucket,
        key: rawKey,
        expiresIn: 3600,
        queryParams: {
          "response-content-disposition": `${dispositionType}; filename="${fileName.replace(/"/g, "_")}"`,
          "response-content-type": mimeType,
        },
      });

      return respond(null, 302, {
        Location: signedGetUrl,
        "Cache-Control": "public, max-age=3000",
      });
    }

    if (request.method !== "POST") {
      return respond("Method not allowed", 405);
    }

    // -------------------------------------------------------------------------
    // POST: Authenticated presigned upload preparation (with 9.90 GB cap)
    // -------------------------------------------------------------------------
    const authorization = request.headers.get("authorization") ?? "";
    const jwt = authorization.replace(/^Bearer /i, "").trim();
    if (!jwt) {
      return respondJson({ error: "Unauthorized" }, 401);
    }

    const adminClient = createClient(supabaseUrl, serviceKey, { auth: { persistSession: false } });
    const admin = adminClient.schema("classmate");
    const caller = createClient(supabaseUrl, anonKey, {
      global: { headers: { Authorization: authorization } },
      auth: { persistSession: false },
    }).schema("classmate");

    let userId: string | null = null;
    try {
      const { data: adminUserData, error: adminErr } = await adminClient.auth.getUser(jwt);
      if (!adminErr && adminUserData?.user?.id) {
        userId = adminUserData.user.id;
      }
    } catch {
      // Fallback below
    }

    if (!userId) {
      try {
        const callerAuth = createClient(supabaseUrl, anonKey, {
          global: { headers: { Authorization: authorization } },
          auth: { persistSession: false },
        });
        const { data: callerUserData, error: callerErr } = await callerAuth.auth.getUser();
        if (!callerErr && callerUserData?.user?.id) {
          userId = callerUserData.user.id;
        }
      } catch {
        // Ignore
      }
    }

    if (!userId) {
      return respondJson({ error: "Session expired. Please sign in again." }, 401);
    }

    let isAllowed = false;
    const { data: isOwner } = await caller.rpc("is_owner");
    if (isOwner === true) {
      isAllowed = true;
    } else {
      const { data: profile } = await admin
        .from("profiles")
        .select("role,is_cr,verification_status")
        .eq("id", userId)
        .maybeSingle();
      if (
        profile &&
        profile.verification_status === "active" &&
        (profile.role === "admin" || profile.role === "teacher" || profile.is_cr === true)
      ) {
        isAllowed = true;
      }
    }

    if (!isAllowed) {
      return respondJson({ error: "You do not have permission to upload notice attachments." }, 403);
    }

    const body = await request.json().catch(() => ({}));

    if (body.action === "prepare") {
      const rawFiles = Array.isArray(body.files)
        ? body.files
        : body.file_name
        ? [{ file_name: body.file_name, mime_type: body.mime_type, size_bytes: body.size_bytes }]
        : [];

      if (rawFiles.length < 1 || rawFiles.length > 15) {
        return respondJson({ error: "Between 1 and 15 attachments can be prepared per notice." }, 400);
      }

      let incomingBytes = 0;
      const normalizedFiles: Array<{ fileName: string; mimeType: string; sizeBytes: number }> = [];

      for (const f of rawFiles) {
        const sizeBytes = Number(f?.size_bytes || 0);
        if (!Number.isSafeInteger(sizeBytes) || sizeBytes < 1 || sizeBytes > MAX_FILE_BYTES) {
          return respondJson({ error: "Each attachment must be between 1 byte and 100 MB." }, 400);
        }
        const fileName = sanitizeFileName(String(f?.file_name || "attachment"));
        const mimeType = normalizeMimeType(fileName, String(f?.mime_type || ""));
        incomingBytes += sizeBytes;
        normalizedFiles.push({ fileName, mimeType, sizeBytes });
      }

      const bucketCheck = await ensureNoticeBucketAndCors(creds, noticeBucket, allowedOrigins);
      if (!bucketCheck.ready) {
        return respondJson(
          { error: bucketCheck.error || `Notice R2 bucket '${noticeBucket}' is not ready.` },
          503,
        );
      }

      // Enforce 9.90 GB strict free-tier border limit across all buckets sharing this Cloudflare account
      let noticeBytes = 0;
      const { data: noticeRows } = await adminClient
        .schema("public")
        .from("notice_attachments")
        .select("size_bytes")
        .like("storage_key", `${NOTICE_PREFIX}%`);
      for (const row of noticeRows || []) {
        noticeBytes += Number(row.size_bytes || 0);
      }

      let sharedAcademicBytes = 0;
      const sharesSecondary = Boolean(secondaryAccountId && noticeAccountId === secondaryAccountId);
      const sharesPrimary = Boolean(!sharesSecondary && primaryAccountId && noticeAccountId === primaryAccountId);
      if (sharesSecondary || sharesPrimary) {
        const { data: academicRows } = await admin
          .from("file_metadata")
          .select("size_bytes,r2_object_key")
          .eq("status", "active")
          .not("r2_object_key", "is", null);
        for (const row of academicRows || []) {
          const key = String(row.r2_object_key || "");
          const isSec = key.startsWith("r2_2:");
          if ((sharesSecondary && isSec) || (sharesPrimary && !isSec)) {
            sharedAcademicBytes += Number(row.size_bytes || 0);
          }
        }
      }

      const accountUsedBytes = noticeBytes + sharedAcademicBytes;
      if (accountUsedBytes + incomingBytes > LIMIT_BYTES) {
        return respondJson(
          {
            error:
              "Cloudflare R2 Notice Storage reached its 9.90 GB free-tier border limit. Uploads are paused to guarantee zero charges.",
            notice_bytes: noticeBytes,
            shared_academic_bytes: sharedAcademicBytes,
            account_used_bytes: accountUsedBytes,
            limit_bytes: LIMIT_BYTES,
          },
          400,
        );
      }

      const items = [];
      for (const file of normalizedFiles) {
        const rawKey = `notices/${userId}/${crypto.randomUUID()}/${file.fileName}`;
        const storedKey = `${NOTICE_PREFIX}${rawKey}`;
        const uploadUrl = await presignR2Url({
          creds,
          method: "PUT",
          bucket: noticeBucket,
          key: rawKey,
          expiresIn: 900,
        });
        const publicUrl = `${supabaseUrl}/functions/v1/notice-attachment?key=${encodeURIComponent(storedKey)}`;
        items.push({
          storage_key: storedKey,
          upload_url: uploadUrl,
          public_url: publicUrl,
          file_name: file.fileName,
          mime_type: file.mimeType,
          size_bytes: file.sizeBytes,
          bucket: noticeBucket,
        });
      }

      return respondJson(
        {
          bucket: noticeBucket,
          expires_in: 900,
          notice_bytes: noticeBytes,
          account_used_bytes: accountUsedBytes,
          limit_bytes: LIMIT_BYTES,
          items,
        },
        200,
        { "Cache-Control": "no-store" },
      );
    }

    return respondJson({ error: "Unknown action" }, 400);
  } catch (err: any) {
    console.error("notice-attachment error:", err);
    return respondJson({ error: err?.message || "Unexpected notice attachment error" }, 500);
  }
});
