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

  // Sweep orphaned R2 notice attachments older than 24h not referenced in public.notice_attachments
  let r2OrphansRemoved = 0;
  if (credsNotice && Date.now() < deadline - 10_000) {
    try {
      const listRes = await signedR2Fetch({
        creds: credsNotice,
        method: "GET",
        bucket: noticeBucket,
        queryParams: { "list-type": "2", prefix: "notices/", "max-keys": "60" },
        timeoutMs: 8_000,
      });
      if (listRes.ok) {
        const xml = await listRes.text();
        const cutoffMs = Date.now() - 24 * 60 * 60 * 1000;
        const contentsRegex = /<Contents>([\s\S]*?)<\/Contents>/g;
        const candidates: string[] = [];
        let m: RegExpExecArray | null;
        while ((m = contentsRegex.exec(xml)) !== null) {
          const block = m[1];
          const keyMatch = /<Key>(.*?)<\/Key>/.exec(block);
          const dateMatch = /<LastModified>(.*?)<\/LastModified>/.exec(block);
          if (!keyMatch || !dateMatch) continue;
          const modifiedMs = Date.parse(dateMatch[1]);
          if (Number.isFinite(modifiedMs) && modifiedMs < cutoffMs) {
            candidates.push(keyMatch[1]);
          }
        }
        if (candidates.length > 0) {
          const storedKeys = candidates.map((k) => `${NOTICE_PREFIX}${k}`);
          const { data: activeAtts } = await adminClient
            .schema("public")
            .from("notice_attachments")
            .select("storage_key")
            .in("storage_key", storedKeys);
          const activeSet = new Set((activeAtts ?? []).map((r: any) => String(r.storage_key)));
          for (const rawKey of candidates) {
            if (!activeSet.has(`${NOTICE_PREFIX}${rawKey}`)) {
              const delRes = await signedR2Fetch({
                creds: credsNotice,
                method: "DELETE",
                bucket: noticeBucket,
                key: rawKey,
                timeoutMs: 6_000,
              });
              await delRes.text().catch(() => "");
              if (delRes.ok || delRes.status === 404) r2OrphansRemoved++;
            }
          }
        }
      }
    } catch {}
  }

  return Response.json({ removed, stagedRemoved, r2OrphansRemoved });
});
