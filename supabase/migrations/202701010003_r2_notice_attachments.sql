-- Migration: 202701010003_r2_notice_attachments.sql
-- Description:
--   1. Add classmate.resolve_notice_attachment_url(storage_key) supporting both dedicated
--      Cloudflare R2 notice attachments ('r2_notice:*') and legacy Supabase 'notice-images' keys.
--   2. Update classmate.post_notice to accept 'r2_notice:notices/<uid>/*' keys directly alongside
--      legacy 'pending/<uid>/*' keys.
--   3. Update classmate.notice_feed_details and classmate.get_public_notice to resolve R2 URLs
--      seamlessly while keeping 100% backwards compatibility for older notices.
--   4. Add AFTER DELETE trigger on public.notice_attachments to enqueue 'r2_notice:*' keys into
--      classmate.resource_cleanup_jobs so deleted notices automatically free Cloudflare R2 storage.
--   5. Enrich classmate.get_r2_storage_stats() with per-bucket breakdown (Storage 1, Storage 2,
--      and Notice Attachments R2 bucket) for accurate global 9.90 GB free-tier monitoring.

BEGIN;

-- 1. URL resolver for both R2 ('r2_notice:*') and legacy Supabase ('notice-images') notice attachments
CREATE OR REPLACE FUNCTION classmate.resolve_notice_attachment_url(p_storage_key text)
RETURNS text
LANGUAGE sql
IMMUTABLE
SET search_path TO ''
AS $function$
  SELECT CASE
    WHEN p_storage_key LIKE 'r2_notice:%' THEN
      'https://cbskpifgbdbgdmnnxfrh.supabase.co/functions/v1/notice-attachment?key='
      || replace(replace(replace(p_storage_key, '%', '%25'), ':', '%3A'), '/', '%2F')
    ELSE
      'https://cbskpifgbdbgdmnnxfrh.supabase.co/storage/v1/object/public/notice-images/'
      || p_storage_key
  END;
$function$;

-- 2. Upgrade classmate.post_notice to accept 'r2_notice:notices/<uid>/*' keys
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

    if v_storage_key like ('r2_notice:notices/' || v_uid::text || '/%') and position('..' in v_storage_key) = 0 then
      -- Stored directly in dedicated Cloudflare R2 notice attachments bucket
      null;
    elsif v_storage_key like ('pending/' || v_uid::text || '/%') then
      -- Legacy Supabase storage verification
      if not exists (
        select 1 from storage.objects o
        where o.bucket_id = 'notice-images' and o.name = v_storage_key
      ) then
        raise exception 'Attachment file has not finished uploading' using errcode = '22023';
      end if;
    else
      raise exception 'Unauthorized attachment storage key' using errcode = '42501';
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

-- 3. Update classmate.notice_feed_details to resolve R2 & legacy notice attachment URLs
CREATE OR REPLACE FUNCTION classmate.notice_feed_details(target_ids uuid[])
RETURNS jsonb
LANGUAGE sql
STABLE SECURITY DEFINER
SET search_path TO ''
AS $function$
with permitted as materialized (
 select n.id, n.author_id, n.resource_id from classmate.notices n
 where n.id = any(target_ids[1:100])
   and (
     auth.uid() is null
     or classmate.is_owner()
     or n.author_id = auth.uid()
     or classmate.can_read_notice(n.id)
     or exists (select 1 from classmate.profiles p where p.id = auth.uid() and p.role = 'admin')
   )
), engagement as (
 select n.id notice_id,
 (select count(*) from classmate.notice_reactions r
  where r.notice_id=n.id and (r.liked or nullif(trim(r.reaction_emoji),'') is not null)) like_count,
 (select count(*) from classmate.notice_comments c where c.notice_id=n.id and c.deleted_at is null) comment_count,
 (coalesce(own.liked,false) or nullif(trim(own.reaction_emoji),'') is not null) is_liked,
 case
   when nullif(trim(own.reaction_emoji),'') is not null then own.reaction_emoji
   when coalesce(own.liked,false) then '❤️'
   else null
 end as my_reaction,
 coalesce((
   select jsonb_agg(
     jsonb_build_object('emoji', agg.emoji, 'count', agg.cnt)
     order by agg.cnt desc, agg.emoji asc
   )
   from (
     select coalesce(nullif(trim(r.reaction_emoji),''), '❤️') as emoji, count(*) as cnt
     from classmate.notice_reactions r
     where r.notice_id = n.id
       and (r.liked or nullif(trim(r.reaction_emoji),'') is not null)
     group by 1
   ) agg
 ), '[]'::jsonb) as reaction_summary,
 coalesce(own.pinned,false) is_pinned,
 own.reminder_at
 from permitted n left join classmate.notice_reactions own on own.notice_id=n.id and own.profile_id=(select auth.uid())
), authors as (
 select n.id notice_id,coalesce(nullif(trim(p.full_name),''),'ClassMate member') author_name,
 coalesce(
   nullif(trim(p.avatar_url), ''),
   case when left(coalesce(u.raw_user_meta_data->>'avatar_url',u.raw_user_meta_data->>'picture',''),8)='https://' then coalesce(u.raw_user_meta_data->>'avatar_url',u.raw_user_meta_data->>'picture') end
 ) as avatar_url
 from permitted n join classmate.profiles p on p.id=n.author_id left join auth.users u on u.id=p.id
), reads as (
 select n.id notice_id,
 (select count(*) from classmate.notice_reads r where r.notice_id=n.id and not exists (
   select 1 from classmate.owner_preferences op where op.profile_id = r.profile_id and op.read_receipts_enabled = false
 )) read_count,
 exists(select 1 from classmate.notice_reads r where r.notice_id=n.id and r.profile_id=(select auth.uid())) read_by_me from permitted n
), previews as (
 select n.id notice_id,r.profile_id,coalesce(nullif(trim(p.full_name),''),'ClassMate member') reader_name,
 coalesce(
   nullif(trim(p.avatar_url), ''),
   case when left(coalesce(u.raw_user_meta_data->>'avatar_url',u.raw_user_meta_data->>'picture',''),8)='https://' then coalesce(u.raw_user_meta_data->>'avatar_url',u.raw_user_meta_data->>'picture') end
 ) as avatar_url,r.read_at
 from permitted n cross join lateral (
   select profile_id,read_at from classmate.notice_reads r0
   where r0.notice_id=n.id
     and not exists (
       select 1 from classmate.owner_preferences op where op.profile_id = r0.profile_id and op.read_receipts_enabled = false
     )
   order by r0.read_at desc,r0.profile_id limit 4
 ) r
 join classmate.profiles p on p.id=r.profile_id left join auth.users u on u.id=p.id
), polls as (
  select
    p.notice_id,
    p.id as poll_id,
    p.question,
    p.is_multiple_choice,
    p.is_anonymous,
    p.expires_at,
    (p.expires_at is not null and p.expires_at < now()) as is_closed,
    (select count(distinct voter_id) from classmate.poll_votes pv where pv.poll_id = p.id) as total_voters,
    (select count(*) from classmate.poll_votes pv where pv.poll_id = p.id) as total_votes,
    (
      select jsonb_agg(
        jsonb_build_object(
          'id', opt.id,
          'option_text', opt.option_text,
          'position', opt.position,
          'votes_count', opt.votes_count,
          'is_my_vote', exists(
            select 1 from classmate.poll_votes pv
            where pv.poll_id = p.id and pv.option_id = opt.id and pv.voter_id = (select auth.uid())
          )
        ) order by opt.position asc
      )
      from classmate.poll_options opt
      where opt.poll_id = p.id
    ) as options
  from permitted n
  join classmate.polls p on p.notice_id = n.id
), attachments as (
  select
    a.notice_id,
    a.id,
    a.storage_key,
    a.file_name,
    a.mime_type,
    a.size_bytes,
    a.created_at,
    classmate.resolve_notice_attachment_url(a.storage_key) as url
  from permitted n
  join public.notice_attachments a on a.notice_id = n.id
  order by a.created_at asc
), resources as (
  select
    n.id as notice_id,
    f.id as resource_id,
    f.slug,
    f.title,
    f.file_type,
    f.size_bytes,
    f.mime_type,
    f.link_url,
    coalesce(sc.title_override, c.course_title) as course_title,
    coalesce(sc.code_override, c.course_code) as course_code
  from permitted n
  join classmate.file_metadata f on f.id = n.resource_id
  left join classmate.semester_courses sc on sc.id = f.semester_course_id
  left join classmate.courses c on c.id = sc.course_id
  where f.status = 'active'
)
select jsonb_build_object(
 'engagement',coalesce((select jsonb_agg(to_jsonb(e)) from engagement e),'[]'::jsonb),
 'authors',coalesce((select jsonb_agg(to_jsonb(a)) from authors a),'[]'::jsonb),
 'reads',coalesce((select jsonb_agg(to_jsonb(r)) from reads r),'[]'::jsonb),
 'previews',coalesce((select jsonb_agg(to_jsonb(p)) from previews p),'[]'::jsonb),
 'polls',coalesce((select jsonb_agg(to_jsonb(pl)) from polls pl),'[]'::jsonb),
 'attachments',coalesce((select jsonb_agg(to_jsonb(att)) from attachments att),'[]'::jsonb),
 'resources',coalesce((select jsonb_agg(to_jsonb(res)) from resources res),'[]'::jsonb)
);
$function$;

-- 4. Update classmate.get_public_notice to include resolved attachments (R2 + legacy) directly
CREATE OR REPLACE FUNCTION classmate.get_public_notice(target_identifier text)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
declare
  as_uuid uuid;
  res record;
begin
  if target_identifier is null or trim(target_identifier) = '' then
    return null;
  end if;

  begin
    as_uuid := target_identifier::uuid;
  exception when others then
    return null;
  end;

  select
    n.id,
    n.title,
    n.body,
    n.published_at,
    b.id as batch_id,
    b.batch_number,
    b.academic_session,
    d.id as department_id,
    d.name as department_name,
    d.code as department_code,
    p.id as author_id,
    p.full_name as author_name,
    p.role as author_role,
    p.is_cr as author_is_cr,
    null::text as author_avatar_url,
    coalesce(sc.title_override, c.course_title) as course_title,
    coalesce(sc.code_override, c.course_code) as course_code,
    (cc.id is not null) as is_cancelled,
    cc.kind as class_change_kind,
    cc.effective_date as class_change_date,
    cc.details as class_change_details,
    fm.id as resource_id,
    fm.slug as resource_slug,
    fm.title as resource_title,
    fm.file_type as resource_file_type,
    fm.size_bytes as resource_size_bytes,
    fm.mime_type as resource_mime_type,
    fm.link_url as resource_link_url,
    (fm.link_url is not null and fm.link_url <> '') as resource_is_link
  into res
  from classmate.notices n
  join classmate.batches b on b.id = n.batch_id
  join classmate.departments d on d.id = b.department_id
  left join classmate.profiles p on p.id = n.author_id
  left join classmate.semester_courses sc on sc.id = n.semester_course_id
  left join classmate.courses c on c.id = sc.course_id
  left join classmate.class_changes cc on cc.id = n.class_change_id
  left join classmate.file_metadata fm on fm.id = (
    select id from classmate.file_metadata f
    where f.batch_id = n.batch_id
      and (f.semester_course_id = sc.id or f.uploaded_by = n.author_id)
      and abs(extract(epoch from (f.created_at - n.published_at))) < 120
    order by abs(extract(epoch from (f.created_at - n.published_at))) asc
    limit 1
  )
  where n.id = as_uuid
  limit 1;

  if res.id is null then
    return null;
  end if;

  return jsonb_build_object(
    'id', res.id,
    'title', res.title,
    'body', res.body,
    'published_at', res.published_at,
    'department_id', res.department_id,
    'department_name', res.department_name,
    'department_code', res.department_code,
    'batch_id', res.batch_id,
    'batch_number', res.batch_number,
    'academic_session', res.academic_session,
    'author_id', res.author_id,
    'author_name', res.author_name,
    'author_role', res.author_role,
    'author_is_cr', res.author_is_cr,
    'author_avatar_url', res.author_avatar_url,
    'course_title', res.course_title,
    'course_code', res.course_code,
    'is_cancelled', res.is_cancelled,
    'class_change_kind', res.class_change_kind,
    'class_change_date', res.class_change_date,
    'class_change_details', res.class_change_details,
    'resource_id', res.resource_id,
    'resource_slug', res.resource_slug,
    'resource_title', res.resource_title,
    'resource_file_type', res.resource_file_type,
    'resource_size_bytes', res.resource_size_bytes,
    'resource_mime_type', res.resource_mime_type,
    'resource_link_url', res.resource_link_url,
    'resource_is_link', res.resource_is_link,
    'attachments', coalesce((
      select jsonb_agg(
        jsonb_build_object(
          'id', att.id,
          'storage_key', att.storage_key,
          'file_name', att.file_name,
          'mime_type', att.mime_type,
          'size_bytes', att.size_bytes,
          'url', classmate.resolve_notice_attachment_url(att.storage_key)
        ) order by att.created_at asc
      )
      from public.notice_attachments att
      where att.notice_id = res.id
    ), '[]'::jsonb),
    'poll', (
      select jsonb_build_object(
        'id', p.id,
        'question', p.question,
        'is_multiple_choice', p.is_multiple_choice,
        'is_anonymous', p.is_anonymous,
        'expires_at', p.expires_at,
        'is_closed', (p.expires_at is not null and p.expires_at < now()),
        'total_voters', (select count(distinct voter_id) from classmate.poll_votes pv where pv.poll_id = p.id),
        'total_votes', (select count(*) from classmate.poll_votes pv where pv.poll_id = p.id),
        'options', coalesce((
          select jsonb_agg(
            jsonb_build_object(
              'id', po.id,
              'option_text', po.option_text,
              'position', po.position,
              'votes_count', po.votes_count
            ) order by po.position asc
          ) from classmate.poll_options po where po.poll_id = p.id
        ), '[]'::jsonb)
      )
      from classmate.polls p
      where p.notice_id = res.id
      limit 1
    ),
    'assessment', (
      select jsonb_build_object(
        'id', a.id,
        'title', a.title,
        'type', a.type,
        'course_code', a.course_code,
        'course_title', a.course_title,
        'deadline_date', a.deadline_date::text,
        'deadline_time', a.deadline_time,
        'room', a.room,
        'syllabus', a.syllabus,
        'posted_by', a.posted_by
      )
      from classmate.assessments a
      where a.notice_id = res.id
         or a.id = substring(res.body from '\[assessment_id:([^\]]+)\]')
      limit 1
    )
  );
end;
$function$;

-- 5. Enqueue deleted 'r2_notice:*' objects into classmate.resource_cleanup_jobs automatically
CREATE OR REPLACE FUNCTION classmate.enqueue_deleted_r2_notice_attachment()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
begin
  if old.storage_key is not null and old.storage_key like 'r2_notice:%' then
    insert into classmate.resource_cleanup_jobs(object_key, not_before)
    values (old.storage_key, now())
    on conflict (object_key) do nothing;
  end if;
  return old;
end;
$function$;

DROP TRIGGER IF EXISTS trg_cleanup_r2_notice_attachment ON public.notice_attachments;
CREATE TRIGGER trg_cleanup_r2_notice_attachment
AFTER DELETE ON public.notice_attachments
FOR EACH ROW
EXECUTE FUNCTION classmate.enqueue_deleted_r2_notice_attachment();

-- 6. Enrich classmate.get_r2_storage_stats() with global per-bucket metrics (Storage 1, Storage 2, Notice R2)
CREATE OR REPLACE FUNCTION classmate.get_r2_storage_stats()
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'classmate', 'public'
AS $function$
declare
  v_uid uuid;
  v_role classmate.user_role;
  v_is_cr boolean;
  v_total_bytes bigint;
  v_total_files bigint;
  v_s1_bytes bigint;
  v_s1_files bigint;
  v_s2_bytes bigint;
  v_s2_files bigint;
  v_notice_r2_bytes bigint;
  v_notice_r2_files bigint;
  v_legacy_notice_bytes bigint;
  v_legacy_notice_files bigint;
  v_quota_bytes bigint := 10737418240; -- 10 GB in bytes (10 * 1024^3)
  v_limit_bytes bigint := 10630044057; -- 9.9 GB in bytes (9.9 * 1024^3)
  v_warning_bytes bigint := 8589934592; -- 8.0 GB in bytes (8.0 * 1024^3)
  v_status text;
  v_courses jsonb;
  v_uploaders jsonb;
begin
  v_uid := auth.uid();
  if v_uid is null then
    if current_user in ('postgres', 'service_role') or auth.role() = 'service_role' then
      null;
    else
      raise exception 'Unauthorized';
    end if;
  else
    select role, is_cr into v_role, v_is_cr
    from classmate.profiles
    where id = v_uid;

    if v_role::text not in ('admin', 'superadmin', 'owner', 'teacher') and not coalesce(v_is_cr, false) then
      raise exception 'Forbidden: Insufficient privileges';
    end if;
  end if;

  select
    coalesce(sum(size_bytes), 0),
    count(*),
    coalesce(sum(size_bytes) filter (where r2_object_key not like 'r2_2:%'), 0),
    count(*) filter (where r2_object_key not like 'r2_2:%'),
    coalesce(sum(size_bytes) filter (where r2_object_key like 'r2_2:%'), 0),
    count(*) filter (where r2_object_key like 'r2_2:%')
  into v_total_bytes, v_total_files, v_s1_bytes, v_s1_files, v_s2_bytes, v_s2_files
  from classmate.file_metadata
  where status = 'active'
    and r2_object_key is not null;

  select
    coalesce(sum(size_bytes) filter (where storage_key like 'r2_notice:%'), 0),
    count(*) filter (where storage_key like 'r2_notice:%'),
    coalesce(sum(size_bytes) filter (where storage_key not like 'r2_notice:%'), 0),
    count(*) filter (where storage_key not like 'r2_notice:%')
  into v_notice_r2_bytes, v_notice_r2_files, v_legacy_notice_bytes, v_legacy_notice_files
  from public.notice_attachments;

  if v_s1_bytes >= v_limit_bytes then
    v_status := 'exceeded';
  elsif v_s1_bytes >= v_warning_bytes then
    v_status := 'warning';
  else
    v_status := 'normal';
  end if;

  select coalesce(jsonb_agg(c_row), '[]'::jsonb)
  into v_courses
  from (
    select
      coalesce(sc.title_override, c.course_title, 'General Resources') as course_title,
      coalesce(sc.code_override, c.course_code, 'GEN') as course_code,
      count(f.id)::int as file_count,
      coalesce(sum(f.size_bytes), 0)::bigint as total_bytes
    from classmate.file_metadata f
    left join classmate.semester_courses sc on f.semester_course_id = sc.id
    left join classmate.courses c on sc.course_id = c.id
    where f.status = 'active'
      and f.r2_object_key is not null
    group by coalesce(sc.title_override, c.course_title, 'General Resources'),
             coalesce(sc.code_override, c.course_code, 'GEN')
    order by total_bytes desc
    limit 15
  ) c_row;

  select coalesce(jsonb_agg(u_row), '[]'::jsonb)
  into v_uploaders
  from (
    select
      coalesce(nullif(trim(p.full_name), ''), 'ClassMate Contributor') as full_name,
      coalesce(p.role::text, 'member') as role,
      count(f.id)::int as file_count,
      coalesce(sum(f.size_bytes), 0)::bigint as total_bytes
    from classmate.file_metadata f
    left join classmate.profiles p on f.uploaded_by = p.id
    where f.status = 'active'
      and f.r2_object_key is not null
    group by p.id, p.full_name, p.role
    order by total_bytes desc
    limit 15
  ) u_row;

  return jsonb_build_object(
    'total_bytes', v_total_bytes + v_notice_r2_bytes,
    'total_files', v_total_files + v_notice_r2_files,
    'storage_1_bytes', v_s1_bytes,
    'storage_1_files', v_s1_files,
    'storage_2_bytes', v_s2_bytes,
    'storage_2_files', v_s2_files,
    'notice_r2_bytes', v_notice_r2_bytes,
    'notice_r2_files', v_notice_r2_files,
    'legacy_supabase_notice_bytes', v_legacy_notice_bytes,
    'legacy_supabase_notice_files', v_legacy_notice_files,
    'quota_bytes', v_quota_bytes,
    'limit_bytes', v_limit_bytes,
    'warning_bytes', v_warning_bytes,
    'status', v_status,
    'courses', v_courses,
    'uploaders', v_uploaders
  );
end;
$function$;

COMMIT;
