import { createClient } from "npm:@supabase/supabase-js@2.57.0";
import { S3Client, PutObjectCommand, GetObjectCommand, DeleteObjectCommand } from "npm:@aws-sdk/client-s3@3.893.0";
import { getSignedUrl } from "npm:@aws-sdk/s3-request-presigner@3.893.0";
import { withWebCors } from "../_shared/web-cors.ts";

Deno.serve(request => withWebCors(request, async (request) => {
  try {
  if (request.method !== "POST") return new Response("Method not allowed", { status: 405 });
  const authorization = request.headers.get("authorization") ?? "";
  const jwt = authorization.replace(/^Bearer /i, "").trim();
  if (!jwt) return new Response("Unauthorized", { status: 401 });

  const url = Deno.env.get("SUPABASE_URL") ?? "";
  const anonKey = Deno.env.get("SB_PUBLISHABLE_KEY") || Deno.env.get("SUPABASE_ANON_KEY") || "";
  const serviceKey = Deno.env.get("SB_SECRET_KEY") || Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") || "";
  const accountId = Deno.env.get("R2_ACCOUNT_ID") ?? "";
  const accessKeyId = Deno.env.get("R2_ACCESS_KEY_ID") ?? "";
  const secretAccessKey = Deno.env.get("R2_SECRET_ACCESS_KEY") ?? "";
  const bucket = Deno.env.get("R2_BUCKET") ?? "";
  if (![url, anonKey, serviceKey, accountId, accessKeyId, secretAccessKey, bucket].every(Boolean)) {
    return new Response(JSON.stringify({ error: "Server configuration incomplete" }), {
      status: 503,
      headers: { "Content-Type": "application/json" }
    });
  }

  // Optional secondary (failover) Cloudflare R2 bucket — activates automatically
  // once Storage 1 reaches the 9.90 GB border limit.
  const accountId2 = Deno.env.get("R2_2_ACCOUNT_ID") ?? "";
  const accessKeyId2 = Deno.env.get("R2_2_ACCESS_KEY_ID") ?? "";
  const secretAccessKey2 =
    Deno.env.get("R2_2_SECRET_ACCESS_KEY") || Deno.env.get("R2_SECRET_ACCESS_KEY_2") || "";
  const bucket2 = Deno.env.get("R2_2_BUCKET") ?? "";
  const hasSecondaryR2 = [accountId2, accessKeyId2, secretAccessKey2, bucket2].every(Boolean);
  const SECONDARY_PREFIX = "r2_2:";

  const adminClient = createClient(url, serviceKey, { auth: { persistSession: false } });
  const admin = adminClient.schema("classmate");
  const caller = createClient(url, anonKey, {
    global: { headers: { Authorization: authorization } },
    auth: { persistSession: false },
  }).schema("classmate");

  // Resolve user identity
  let userId: string | null = null;
  try {
    const { data: adminUserData, error: adminErr } = await adminClient.auth.getUser(jwt);
    if (!adminErr && adminUserData?.user?.id) {
      userId = adminUserData.user.id;
    }
  } catch {
    // Admin auth lookup fallback
  }

  if (!userId) {
    try {
      const callerAuth = createClient(url, anonKey, {
        global: { headers: { Authorization: authorization } },
        auth: { persistSession: false },
      });
      const { data: callerUserData, error: callerErr } = await callerAuth.auth.getUser();
      if (!callerErr && callerUserData?.user?.id) {
        userId = callerUserData.user.id;
      }
    } catch {
      // Caller auth lookup fallback
    }
  }

  if (!userId) return new Response(JSON.stringify({ error: "Unauthorized session" }), {
    status: 401,
    headers: { "Content-Type": "application/json" }
  });

  const s3Primary = new S3Client({
    region: "auto",
    endpoint: `https://${accountId}.r2.cloudflarestorage.com`,
    credentials: { accessKeyId, secretAccessKey }
  });
  const s3Secondary = hasSecondaryR2
    ? new S3Client({
        region: "auto",
        endpoint: `https://${accountId2}.r2.cloudflarestorage.com`,
        credentials: { accessKeyId: accessKeyId2, secretAccessKey: secretAccessKey2 }
      })
    : null;
  const resolveBucketTarget = (storedKey: string) => {
    if (storedKey.startsWith(SECONDARY_PREFIX)) {
      if (!s3Secondary || !bucket2) {
        throw new Error("Secondary R2 storage (r2_2:*) is not configured");
      }
      return {
        s3: s3Secondary,
        bucket: bucket2,
        key: storedKey.slice(SECONDARY_PREFIX.length),
        isSecondary: true,
      };
    }
    return { s3: s3Primary, bucket, key: storedKey, isSecondary: false };
  };
  const body = await request.json().catch(() => ({}));

  if (body.action === "start") {
    const {
      batch_id,
      semester_course_id,
      title,
      file_type,
      mime_type,
      size_bytes,
      is_archive,
      semester_number,
      archive_batch_number,
      archive_course_code,
      archive_course_title,
      question_type,
      exam_year,
    } = body;
    const allowedCategories = new Set(["notes", "slides", "questions", "syllabus", "other"]);
    const category = allowedCategories.has(body.category) ? body.category : "other";
    if (typeof batch_id !== "string" || typeof title !== "string" || !title.trim()
      || typeof file_type !== "string" || typeof mime_type !== "string"
      || !Number.isSafeInteger(size_bytes) || size_bytes < 1 || size_bytes > 500_000_000) {
      return new Response(JSON.stringify({ error: "Invalid upload metadata" }), {
        status: 400,
        headers: { "Content-Type": "application/json" }
      });
    }

    // Enforce 9.9 GB border limit per R2 account (10,630,044,057 bytes) with
    // automatic failover to Storage 2 (r2_2:* prefix) when configured.
    // Include r2_notice:* usage on whichever Cloudflare account hosts notice attachments.
    const LIMIT_BYTES = 10_630_044_057;
    let useSecondary = false;
    let s1Bytes = 0;
    let s2Bytes = 0;
    const { data: activeRows, error: rowsError } = await admin
      .from("file_metadata")
      .select("size_bytes,r2_object_key")
      .eq("status", "active")
      .not("r2_object_key", "is", null);
    if (!rowsError && Array.isArray(activeRows)) {
      for (const row of activeRows) {
        const b = Number(row.size_bytes || 0);
        const k = String(row.r2_object_key || "");
        if (k.startsWith(SECONDARY_PREFIX)) s2Bytes += b;
        else s1Bytes += b;
      }
    } else {
      const { data: statsData, error: statsError } = await admin.rpc("get_r2_storage_stats");
      if (!statsError && statsData && typeof statsData.total_bytes === "number") {
        s1Bytes = statsData.total_bytes;
      }
    }
    const noticeAccountId =
      Deno.env.get("R2_NOTICE_ACCOUNT_ID") || accountId2 || accountId;
    if (noticeAccountId === accountId || (hasSecondaryR2 && noticeAccountId === accountId2)) {
      const { data: noticeAttRows } = await adminClient
        .schema("public")
        .from("notice_attachments")
        .select("size_bytes")
        .like("storage_key", "r2_notice:%");
      let noticeR2Bytes = 0;
      for (const row of noticeAttRows || []) {
        noticeR2Bytes += Number(row.size_bytes || 0);
      }
      if (hasSecondaryR2 && noticeAccountId === accountId2) {
        s2Bytes += noticeR2Bytes;
      } else if (noticeAccountId === accountId) {
        s1Bytes += noticeR2Bytes;
      }
    }
    if (s1Bytes + size_bytes > LIMIT_BYTES) {
      if (hasSecondaryR2 && s3Secondary && s2Bytes + size_bytes <= LIMIT_BYTES) {
        useSecondary = true;
      } else {
        return new Response(JSON.stringify({
          error: hasSecondaryR2
            ? "Both Cloudflare R2 buckets have reached their 9.9 GB border limit. File uploads are paused."
            : "Cloudflare R2 Storage 1 quota reached (9.9 GB border limit). Add Storage 2 secrets to continue uploading.",
          total_bytes: s1Bytes + s2Bytes,
          storage_1_bytes: s1Bytes,
          storage_2_bytes: s2Bytes,
          limit_bytes: LIMIT_BYTES,
        }), { status: 400, headers: { "Content-Type": "application/json" } });
      }
    }

    const { data: batch } = await admin.from("batches").select("department_id")
      .eq("id", batch_id).single();
    if (!batch) return new Response(JSON.stringify({ error: "Batch not found" }), {
      status: 404,
      headers: { "Content-Type": "application/json" }
    });

    const courseId = typeof semester_course_id === "string" && semester_course_id.length > 10 ? semester_course_id : null;
    if (courseId && !is_archive) {
      const { data: course } = await admin.from("semester_courses")
        .select("semester_id").eq("id", courseId).single();
      const { data: semester } = course
        ? await admin.from("semesters").select("batch_id,status")
          .eq("id", course.semester_id).single()
        : { data: null };
      if (!semester || semester.batch_id !== batch_id || semester.status !== "active") {
        return new Response(JSON.stringify({ error: "Course semester is not active in batch" }), {
          status: 409,
          headers: { "Content-Type": "application/json" }
        });
      }
    }

    // Check permissions
    let isAllowed = false;
    if (is_archive === true) {
      // Only Owner, active Admin, active CR, or active Teacher may upload to the archive
      const { data: isOwner } = await caller.rpc("is_owner");
      if (isOwner === true) {
        isAllowed = true;
      } else {
        const { data: archiveAllowed } = await caller.rpc("can_access_archive_department", {
          target_department: batch.department_id,
        });
        const { data: profile } = await admin.from("profiles")
          .select("role,is_cr,verification_status")
          .eq("id", userId).maybeSingle();
        const isContributor = Boolean(
          profile &&
            profile.verification_status === "active" &&
            (profile.role === "admin" ||
              profile.role === "teacher" ||
              profile.is_cr === true),
        );
        if (isContributor && (archiveAllowed === true || profile?.role === "admin" || profile?.role === "teacher")) {
          isAllowed = true;
        }
      }
    } else {
      const { data: allowed, error: permissionError } = await caller.rpc("can_post", {
        target_batch: batch_id, target_course: courseId,
      });
      if (!permissionError && allowed === true) {
        isAllowed = true;
      } else {
        // Direct database verification fallback for active Admin or CR of this batch
        const { data: profile } = await admin.from("profiles")
          .select("role,is_cr,batch_id,cr_batch_id,verification_status")
          .eq("id", userId).maybeSingle();
        if (profile && profile.verification_status === "active") {
          if (profile.role === "admin") {
            isAllowed = true;
          } else if (profile.role === "student" && profile.is_cr && (profile.batch_id === batch_id || profile.cr_batch_id === batch_id)) {
            isAllowed = true;
          }
        }
      }
    }

    if (!isAllowed) {
      return new Response(JSON.stringify({ error: "You do not have permission to post files here." }), {
        status: 403,
        headers: { "Content-Type": "application/json" }
      });
    }

    const parsedSemNum = Number.isInteger(semester_number) && semester_number >= 1 && semester_number <= 8
      ? semester_number
      : null;
    if (is_archive === true && parsedSemNum === null) {
      return new Response(JSON.stringify({ error: "Please select a valid semester (1–8)." }), {
        status: 400,
        headers: { "Content-Type": "application/json" }
      });
    }
    const rawKey = `academic/${batch.department_id}/${batch_id}/${crypto.randomUUID()}`;
    const storedKey = useSecondary ? `${SECONDARY_PREFIX}${rawKey}` : rawKey;
    const target = resolveBucketTarget(storedKey);
    const insertPayload: Record<string, unknown> = {
      department_id: batch.department_id,
      batch_id,
      semester_course_id: courseId,
      uploaded_by: userId,
      title: title.trim(),
      category,
      file_type,
      r2_object_key: storedKey,
      mime_type,
      size_bytes,
      status: "pending",
    };
    if (is_archive === true) {
      if (parsedSemNum !== null) insertPayload.semester_number = parsedSemNum;
      const parsedArchiveBatch =
        archive_batch_number !== undefined && archive_batch_number !== null && String(archive_batch_number).trim() !== ""
          ? Number(archive_batch_number)
          : null;
      if (parsedArchiveBatch !== null && Number.isInteger(parsedArchiveBatch) && parsedArchiveBatch >= 1 && parsedArchiveBatch <= 99) {
        insertPayload.archive_batch_number = parsedArchiveBatch;
        insertPayload.semester_course_id = null;
      }
      if (typeof archive_course_code === "string" && archive_course_code.trim()) {
        insertPayload.archive_course_code = archive_course_code.trim().toUpperCase().slice(0, 32);
      }
      if (typeof archive_course_title === "string" && archive_course_title.trim()) {
        insertPayload.archive_course_title = archive_course_title.trim().slice(0, 160);
      }
      if (category === "questions" && (question_type === "ct" || question_type === "final")) {
        insertPayload.question_type = question_type;
      }
      if (typeof exam_year === "string" && exam_year.trim()) {
        insertPayload.exam_year = exam_year.trim().slice(0, 32);
      }
    }
    const { data: resource, error: insertError } = await admin.from("file_metadata")
      .insert(insertPayload).select("id").single();

    if (insertError || !resource) {
      return new Response(JSON.stringify({ error: insertError?.message || "Metadata creation failed" }), {
        status: 400,
        headers: { "Content-Type": "application/json" }
      });
    }

    const signedUrl = await getSignedUrl(target.s3, new PutObjectCommand({
      Bucket: target.bucket, Key: target.key, ContentType: mime_type,
    }), { expiresIn: 900 });

    return Response.json({
      resource_id: resource.id,
      upload_url: signedUrl,
      expires_in: 900,
      storage_slot: target.isSecondary ? 2 : 1,
    }, { headers: { "Cache-Control": "no-store" } });
  }

  if (body.action === "finish" && typeof body.resource_id === "string") {
    const { data: resource } = await admin.from("file_metadata")
      .select("id,r2_object_key,size_bytes,mime_type,uploaded_by,batch_id,semester_course_id,status")
      .eq("id", body.resource_id).single();
    if (!resource || resource.uploaded_by !== userId || resource.status !== "pending") {
      return new Response(JSON.stringify({ error: "Pending file not found" }), {
        status: 404,
        headers: { "Content-Type": "application/json" }
      });
    }

    let contentLength = 0;
    try {
      const target = resolveBucketTarget(resource.r2_object_key);
      const signedGetUrl = await getSignedUrl(target.s3, new GetObjectCommand({
        Bucket: target.bucket,
        Key: target.key,
      }), { expiresIn: 60 });
      const getRes = await fetch(signedGetUrl, {
        method: "GET",
        headers: { Range: "bytes=0-0" },
      });
      if (!getRes.ok && getRes.status !== 206) {
        return new Response(JSON.stringify({ error: "Uploaded object not found in storage", storage_status: getRes.status }), {
          status: 409,
          headers: { "Content-Type": "application/json" }
        });
      }
      const contentRange = getRes.headers.get("content-range") || "";
      const totalMatch = contentRange.match(/\/(\d+)$/);
      contentLength = totalMatch ? Number(totalMatch[1]) : Number(getRes.headers.get("content-length") || 0);
    } catch (storageErr: any) {
      return new Response(JSON.stringify({ error: "Could not verify storage object", details: storageErr?.message }), {
        status: 502,
        headers: { "Content-Type": "application/json" }
      });
    }

    if (contentLength > 0 && contentLength !== Number(resource.size_bytes)) {
      return new Response(JSON.stringify({
        error: "Uploaded object size does not match metadata",
        expected_bytes: resource.size_bytes,
        actual_bytes: contentLength,
      }), {
        status: 409,
        headers: { "Content-Type": "application/json" }
      });
    }

    const { error: updateError } = await admin.from("file_metadata").update({ status: "active" })
      .eq("id", resource.id).eq("status", "pending");
    if (updateError) {
      console.error("file_metadata activation error:", updateError);
      return new Response(JSON.stringify({ error: updateError.message || "Activation failed", details: updateError }), {
        status: 503,
        headers: { "Content-Type": "application/json" }
      });
    }
    // Return the auto-created notice row (if any) so the sender's feed updates instantly with zero polling
    let createdNotice: Record<string, unknown> | null = null;
    try {
      const { data: noticeRow } = await admin
        .from("notices")
        .select("id,title,body,published_at,updated_at,semester_course_id,author_id,resource_id,class_change_id,poll_id")
        .eq("resource_id", resource.id)
        .order("published_at", { ascending: false })
        .limit(1)
        .maybeSingle();
      if (noticeRow) createdNotice = noticeRow;
    } catch {
      // Non-fatal: client falls back to delta sync
    }
    return Response.json({
      resource_id: resource.id,
      status: "active",
      notice: createdNotice,
    });
  }

  if (body.action === "abort" && typeof body.resource_id === "string") {
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(body.resource_id)) {
      return new Response("Invalid resource ID", { status: 400 });
    }
    const { data: resource } = await admin.from("file_metadata")
      .select("id,r2_object_key,uploaded_by,status")
      .eq("id", body.resource_id).maybeSingle();
    if (!resource || resource.status !== "pending") {
      return Response.json({ resource_id: body.resource_id, status: "ignored" });
    }
    if (resource.uploaded_by !== userId) {
      return new Response("Forbidden", { status: 403 });
    }
    if (resource.r2_object_key && !resource.r2_object_key.startsWith("link")) {
      try {
        const target = resolveBucketTarget(resource.r2_object_key);
        const signedDeleteUrl = await getSignedUrl(
          target.s3,
          new DeleteObjectCommand({ Bucket: target.bucket, Key: target.key }),
          { expiresIn: 60 }
        );
        await fetch(signedDeleteUrl, { method: "DELETE" });
      } catch {
        // Best-effort cleanup of orphaned pending R2 object
      }
    }
    await admin.from("file_metadata")
      .delete()
      .eq("id", resource.id)
      .eq("status", "pending")
      .eq("uploaded_by", userId);
    return Response.json({ resource_id: resource.id, status: "aborted" });
  }

  if (body.action === "delete" && typeof body.resource_id === "string") {
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(body.resource_id)) {
      return new Response("Invalid resource ID", { status: 400 });
    }
    const { data: resource, error: lookupError } = await admin.from("file_metadata")
      .select("id,r2_object_key,batch_id,semester_course_id,status")
      .eq("id", body.resource_id).maybeSingle();
    if (lookupError) return new Response("Could not check resource", { status: 503 });
    if (!resource) return Response.json({ resource_id: body.resource_id, status: "deleted" });
    if (!["active", "deleting", "archived"].includes(resource.status))
      return new Response("Resource cannot be deleted", { status: 409 });

    let isAllowed = false;
    const { data: isOwner } = await caller.rpc("is_owner");
    if (isOwner === true) {
      isAllowed = true;
    } else {
      const { data: allowed } = await caller.rpc("can_post", {
        target_batch: resource.batch_id, target_course: resource.semester_course_id,
      });
      if (allowed === true) {
        isAllowed = true;
      } else {
        const { data: profile } = await admin.from("profiles")
          .select("role,is_cr,batch_id,cr_batch_id,verification_status")
          .eq("id", userId).maybeSingle();
        if (profile && profile.verification_status === "active") {
          if (profile.role === "admin" || profile.role === "teacher") isAllowed = true;
          else if (profile.role === "student" && profile.is_cr && (profile.batch_id === resource.batch_id || profile.cr_batch_id === resource.batch_id)) isAllowed = true;
        }
      }
    }

    if (!isAllowed) return new Response("Forbidden", { status: 403 });

    if (resource.status === "active") {
      const { error } = await admin.from("file_metadata")
        .update({ status: "deleting" }).eq("id", resource.id).eq("status", "active");
      if (error) return new Response("Could not begin deletion", { status: 503 });
    }
    try {
      if (resource.r2_object_key && !resource.r2_object_key.startsWith("link")) {
        const target = resolveBucketTarget(resource.r2_object_key);
        const signedDeleteUrl = await getSignedUrl(target.s3, new DeleteObjectCommand({ Bucket: target.bucket, Key: target.key }), { expiresIn: 60 });
        await fetch(signedDeleteUrl, { method: "DELETE" });
      }
    } catch {
      if (resource.status === "active") await admin.from("file_metadata")
        .update({ status: "active" }).eq("id", resource.id).eq("status", "deleting");
      return new Response("Could not delete protected file", { status: 503 });
    }
    const { error } = await admin.rpc("finalize_resource_deletion", {
      target_resource: resource.id,
    });
    if (error) return new Response("Could not finish permanent deletion; retry", { status: 503 });
    return Response.json({ resource_id: resource.id, status: "deleted" });
  }

  return new Response("Unknown action", { status: 400 });
  } catch (err: any) {
    console.error("upload-classmate-resource error:", err);
    return Response.json({
      error: err?.message || "Unexpected upload error",
    }, { status: 500 });
  }
}));
