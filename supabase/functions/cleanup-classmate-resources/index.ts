import { createClient } from "npm:@supabase/supabase-js@2.57.0";
import { signedR2Fetch, type R2Credentials } from "../_shared/r2-sigv4.ts";

const SECONDARY_PREFIX = "r2_2:";
const NOTICE_PREFIX = "r2_notice:";
const DEFAULT_NOTICE_BUCKET = "classmate-notice-attachments";

Deno.serve(async (request) => {
  const secret = Deno.env.get("CLASSMATE_DISPATCH_SECRET") ?? "";
  const supplied = request.headers.get("x-dispatch-secret") ?? "";
  let diff = secret.length ^ supplied.length;
  for (let i = 0; i < secret.length; i++) {
    diff |= secret.charCodeAt(i) ^ (supplied.charCodeAt(i) || 0);
  }
  if (request.method !== "POST" || !secret || diff) {
    return new Response("Forbidden", { status: 403 });
  }

  const supabaseUrl = Deno.env.get("SUPABASE_URL")!;
  const serviceKey = Deno.env.get("SB_SECRET_KEY") || Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
  const adminClient = createClient(supabaseUrl, serviceKey, { auth: { persistSession: false } });
  const db = adminClient.schema("classmate");

  const accountId1 = Deno.env.get("R2_ACCOUNT_ID") ?? "";
  const accessKeyId1 = Deno.env.get("R2_ACCESS_KEY_ID") ?? "";
  const secretAccessKey1 = Deno.env.get("R2_SECRET_ACCESS_KEY") ?? "";
  const bucket1 = Deno.env.get("R2_BUCKET") ?? "";

  const accountId2 = Deno.env.get("R2_2_ACCOUNT_ID") ?? "";
  const accessKeyId2 = Deno.env.get("R2_2_ACCESS_KEY_ID") ?? "";
  const secretAccessKey2 =
    Deno.env.get("R2_2_SECRET_ACCESS_KEY") || Deno.env.get("R2_SECRET_ACCESS_KEY_2") || "";
  const bucket2 = Deno.env.get("R2_2_BUCKET") ?? "";

  const noticeAccountId = Deno.env.get("R2_NOTICE_ACCOUNT_ID") || accountId2 || accountId1;
  const noticeAccessKeyId =
    Deno.env.get("R2_NOTICE_ACCESS_KEY_ID") || accessKeyId2 || accessKeyId1;
  const noticeSecretAccessKey =
    Deno.env.get("R2_NOTICE_SECRET_ACCESS_KEY") || secretAccessKey2 || secretAccessKey1;
  const noticeBucket = (Deno.env.get("R2_NOTICE_BUCKET") || DEFAULT_NOTICE_BUCKET).trim();

  const creds1: R2Credentials | null = [accountId1, accessKeyId1, secretAccessKey1, bucket1].every(Boolean)
    ? { accountId: accountId1, accessKeyId: accessKeyId1, secretAccessKey: secretAccessKey1 }
    : null;
  const creds2: R2Credentials | null = [accountId2, accessKeyId2, secretAccessKey2, bucket2].every(Boolean)
    ? { accountId: accountId2, accessKeyId: accessKeyId2, secretAccessKey: secretAccessKey2 }
    : null;
  const credsNotice: R2Credentials | null = [noticeAccountId, noticeAccessKeyId, noticeSecretAccessKey, noticeBucket].every(Boolean)
    ? { accountId: noticeAccountId, accessKeyId: noticeAccessKeyId, secretAccessKey: noticeSecretAccessKey }
    : null;

  const resolveDeleteTarget = (storedKey: string) => {
    if (storedKey.startsWith(NOTICE_PREFIX)) {
      if (!credsNotice) throw new Error("Notice R2 credentials unavailable");
      return { creds: credsNotice, bucket: noticeBucket, key: storedKey.slice(NOTICE_PREFIX.length) };
    }
    if (storedKey.startsWith(SECONDARY_PREFIX)) {
      if (!creds2) throw new Error("Secondary R2 credentials unavailable");
      return { creds: creds2, bucket: bucket2, key: storedKey.slice(SECONDARY_PREFIX.length) };
    }
    if (!creds1) throw new Error("Primary R2 credentials unavailable");
    return { creds: creds1, bucket: bucket1, key: storedKey };
  };

  const jobs = await db
    .from("resource_cleanup_jobs")
    .select("object_key,attempts")
    .lte("not_before", new Date().toISOString())
    .order("created_at")
    .limit(30);
  if (jobs.error) return new Response("Cleanup unavailable", { status: 503 });

  let removed = 0;
  const deadline = Date.now() + 50_000;
  for (const job of jobs.data ?? []) {
    if (Date.now() > deadline - 12_000) break;
    try {
      const target = resolveDeleteTarget(job.object_key);
      const delRes = await signedR2Fetch({
        creds: target.creds,
        method: "DELETE",
        bucket: target.bucket,
        key: target.key,
        timeoutMs: 10_000,
      });
      await delRes.text().catch(() => "");
      if (!delRes.ok && delRes.status !== 404) {
        throw new Error(`R2 DELETE failed (${delRes.status})`);
      }
      const result = await db.from("resource_cleanup_jobs").delete().eq("object_key", job.object_key);
      if (!result.error) removed++;
    } catch {
      await db
        .from("resource_cleanup_jobs")
        .update({ attempts: job.attempts + 1, last_error: "Protected object removal pending" })
        .eq("object_key", job.object_key);
    }
  }

  // Sweep orphaned staged notice-images/pending/* uploads older than 24h (legacy Supabase bucket)
  let stagedRemoved = 0;
  try {
    const { data: orphans } = await db.rpc("list_orphaned_pending_notice_media");
    if (Array.isArray(orphans) && orphans.length > 0) {
      const del = await adminClient.storage.from("notice-images").remove(orphans);
      if (!del.error) stagedRemoved += del.data?.length ?? orphans.length;
    }
  } catch {}

  return Response.json({ removed, stagedRemoved });
});
