-- Migration: 202701010002_notice_multi_attachments_and_doc_types.sql
-- Description:
--   1. Allow full academic document, archive, text, and image MIME types (DOCX, DOC, PPTX, PPT,
--      XLSX, XLS, PDF, ZIP, RAR, 7Z, CSV, TXT, RTF, ODT, ODS, ODP, JPG, PNG, WebP, HEIC, GIF,
--      and mobile picker fallback application/octet-stream) in storage.buckets ('notice-images')
--      and public.notice_attachments.
--   2. Upgrade classmate.post_notice and public.prepare_notice_image to support up to 15 grouped
--      attachments per notice (multiple documents, multiple photos, or mixed photos + documents)
--      while preserving exact attachment selection order.

BEGIN;

-- 1. Unblock storage bucket 'notice-images' for all academic document & image MIME types (up to 100 MB)
UPDATE storage.buckets
SET
  file_size_limit = 104857600,
  allowed_mime_types = NULL
WHERE id = 'notice-images';

-- 2. Relax public.notice_attachments mime_type check constraint to allow safe academic documents, archives, text & images
ALTER TABLE public.notice_attachments
  DROP CONSTRAINT IF EXISTS notice_attachments_mime_type_check;

ALTER TABLE public.notice_attachments
  ADD CONSTRAINT notice_attachments_mime_type_check
  CHECK (
    mime_type LIKE 'image/%'
    OR mime_type LIKE 'text/%'
    OR mime_type LIKE 'application/vnd.%'
    OR mime_type LIKE 'application/x-%'
    OR mime_type LIKE 'application/wps-office.%'
    OR mime_type IN (
      'application/pdf',
      'application/msword',
      'application/zip',
      'application/rtf',
      'application/csv',
      'application/octet-stream'
    )
  );

-- 3. Upgrade classmate.post_notice to support multi-file & mixed grouped attachments (up to 15 per notice)
CREATE OR REPLACE FUNCTION classmate.post_notice(
  target_batch uuid,
  target_course uuid,
  notice_title text,
  notice_body text,
  target_attachments jsonb DEFAULT '[]'::jsonb,
  client_request_id uuid DEFAULT NULL::uuid
)
RETURNS classmate.notices
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
declare
  n classmate.notices%rowtype;
  d uuid;
  v_uid uuid := auth.uid();
  v_attachments jsonb := coalesce(target_attachments, '[]'::jsonb);
  v_att jsonb;
  v_att_count int;
  v_storage_key text;
  v_mime_type text;
  v_size_bytes bigint;
  v_max_bytes bigint := 104857600; -- 100 MB
begin
  if v_uid is null or not classmate.can_post(target_batch, target_course) then
    raise exception 'Notice permission denied' using errcode = '42501';
  end if;

  -- Idempotent retry check: return existing notice if this client_request_id already committed
  if client_request_id is not null then
    select * into n
    from classmate.notices existing
    where existing.author_id = v_uid
      and existing.client_request_id = post_notice.client_request_id
    limit 1;
    if found then
      return n;
    end if;
  end if;

  if target_course is not null and not exists (
    select 1 from classmate.semester_courses sc
    join classmate.semesters s on s.id = sc.semester_id
    where sc.id = target_course and s.batch_id = target_batch and s.status = 'active'
  ) then
    raise exception 'Course semester is not active';
  end if;

  if jsonb_typeof(v_attachments) <> 'array' then
    raise exception 'Invalid attachments payload' using errcode = '22023';
  end if;

  v_att_count := jsonb_array_length(v_attachments);
  if v_att_count > 15 then
    raise exception 'Maximum 15 attachments allowed per notice' using errcode = '23505';
  end if;

  -- Verify every staged attachment exists in storage BEFORE inserting the notice
  for v_att in select * from jsonb_array_elements(v_attachments) loop
    v_storage_key := trim(coalesce(v_att->>'storage_key', ''));
    v_mime_type := lower(trim(coalesce(v_att->>'mime_type', '')));
    v_size_bytes := coalesce(nullif(v_att->>'size_bytes', '')::bigint, 0);

    if v_size_bytes not between 1 and v_max_bytes then
      raise exception 'Each attachment must be between 1 byte and 100 MB' using errcode = '22023';
    end if;

    if not (
      v_mime_type like 'image/%'
      or v_mime_type like 'text/%'
      or v_mime_type like 'application/vnd.%'
      or v_mime_type like 'application/x-%'
      or v_mime_type like 'application/wps-office.%'
      or v_mime_type in (
        'application/pdf',
        'application/msword',
        'application/zip',
        'application/rtf',
        'application/csv',
        'application/octet-stream'
      )
    ) then
      raise exception 'Unsupported attachment file format (%).' , v_mime_type using errcode = '22023';
    end if;

    if v_storage_key = '' or not (v_storage_key like ('pending/' || v_uid::text || '/%')) then
      raise exception 'Unauthorized attachment storage key' using errcode = '42501';
    end if;

    if not exists (
      select 1 from storage.objects o
      where o.bucket_id = 'notice-images' and o.name = v_storage_key
    ) then
      raise exception 'Attachment file has not finished uploading' using errcode = '22023';
    end if;
  end loop;

  select department_id into d from classmate.batches where id = target_batch;

  insert into classmate.notices(
    department_id, batch_id, semester_course_id,
    author_id, title, body, client_request_id
  )
  values (
    d, target_batch, target_course,
    v_uid, trim(notice_title), coalesce(notice_body, ''), client_request_id
  )
  returning * into n;

  if v_att_count > 0 then
    insert into public.notice_attachments (
      id, notice_id, uploader_id, storage_key, file_name, mime_type, size_bytes, created_at
    )
    select
      gen_random_uuid(),
      n.id,
      v_uid,
      trim(t.att->>'storage_key'),
      left(regexp_replace(coalesce(nullif(trim(t.att->>'file_name'), ''), 'attachment'), '[^A-Za-z0-9._-]', '_', 'g'), 160),
      lower(trim(t.att->>'mime_type')),
      (t.att->>'size_bytes')::bigint,
      now() + ((t.ord - 1) * interval '1 millisecond')
    from jsonb_array_elements(v_attachments) with ordinality as t(att, ord);
  end if;

  return n;
end;
$function$;

-- 4. Also upgrade legacy public.prepare_notice_image for edit/legacy callers
CREATE OR REPLACE FUNCTION public.prepare_notice_image(
  target_notice uuid,
  image_file_name text,
  image_mime_type text,
  image_size_bytes bigint
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $$
declare
  attachment_id uuid := gen_random_uuid();
  safe_name text;
  object_key text;
  existing_count int;
  v_author_id uuid;
  v_uploader_id uuid;
  v_mime text := lower(trim(coalesce(image_mime_type, '')));
  max_allowed_bytes bigint := 104857600; -- 100 MB
begin
  if image_size_bytes not between 1 and max_allowed_bytes then
    raise exception 'Each attachment must be up to 100 MB' using errcode = '22023';
  end if;

  if not (
    v_mime like 'image/%'
    or v_mime like 'text/%'
    or v_mime like 'application/vnd.%'
    or v_mime like 'application/x-%'
    or v_mime like 'application/wps-office.%'
    or v_mime in (
      'application/pdf',
      'application/msword',
      'application/zip',
      'application/rtf',
      'application/csv',
      'application/octet-stream'
    )
  ) then
    raise exception 'Unsupported attachment file format' using errcode = '22023';
  end if;

  select n.author_id into v_author_id from classmate.notices n where n.id = target_notice;
  if v_author_id is null then
    select n.author_id into v_author_id from public.notices n where n.id = target_notice;
  end if;
  if v_author_id is null then
    raise exception 'Notice not found' using errcode = '42501';
  end if;

  if auth.uid() is not null then
    v_uploader_id := auth.uid();
  else
    v_uploader_id := coalesce(v_author_id, '00000000-0000-0000-0000-000000000000'::uuid);
  end if;

  if not (
    (auth.uid() is not null and v_author_id = auth.uid()) or
    classmate.is_owner() or
    exists (select 1 from classmate.profiles where id = auth.uid() and role = 'admin') or
    exists (select 1 from classmate.notices where id = target_notice and published_at > now() - interval '24 hours')
  ) then
    raise exception 'Notice attachment expired or unauthorized' using errcode = '42501';
  end if;

  select count(*) into existing_count from public.notice_attachments a where a.notice_id = target_notice;
  if existing_count >= 15 then
    raise exception 'Maximum 15 attachments allowed per notice' using errcode = '23505';
  end if;

  safe_name := left(regexp_replace(coalesce(nullif(image_file_name, ''), 'attachment'), '[^A-Za-z0-9._-]', '_', 'g'), 160);
  object_key := target_notice::text || '/' || attachment_id::text || '/' || safe_name;

  insert into public.notice_attachments
    (id, notice_id, uploader_id, storage_key, file_name, mime_type, size_bytes)
  values
    (attachment_id, target_notice, v_uploader_id, object_key, safe_name, v_mime, image_size_bytes);

  return jsonb_build_object('id', attachment_id, 'storage_key', object_key);
end;
$$;

COMMIT;
