-- 202612250001_department_archive_and_question_bank.sql
-- Dynamic Department Archive (e.g. "CSE Archive") & Question Bank across batches & semesters.
-- Safe, additive, non-destructive migration.

begin;

-- ============================================================================
-- 1. Extend classmate.file_metadata with archive & Question Bank metadata
-- ============================================================================
alter table classmate.file_metadata
  add column if not exists semester_number smallint check (semester_number between 1 and 8),
  add column if not exists archive_course_code text,
  add column if not exists archive_course_title text,
  add column if not exists question_type text check (question_type in ('ct', 'final')),
  add column if not exists exam_year text;

create index if not exists idx_file_metadata_archive
  on classmate.file_metadata (department_id, batch_id, semester_number, category, status)
  where status = 'active';

-- Backfill semester_number & course code/title for existing course-linked files
update classmate.file_metadata fm
set
  semester_number = coalesce(fm.semester_number, s.semester_number),
  archive_course_code = coalesce(fm.archive_course_code, upper(trim(coalesce(sc.code_override, c.course_code)))),
  archive_course_title = coalesce(fm.archive_course_title, coalesce(sc.title_override, c.course_title))
from classmate.semester_courses sc
join classmate.semesters s on s.id = sc.semester_id
join classmate.courses c on c.id = sc.course_id
where fm.semester_course_id = sc.id
  and (fm.semester_number is null or fm.archive_course_code is null or fm.archive_course_title is null);

-- Auto-populate semester_number & course labels on insert/update when linked to a semester_course
create or replace function classmate.sync_file_archive_metadata()
returns trigger
language plpgsql
security definer
set search_path to ''
as $$
declare
  v_sem_num smallint;
  v_code text;
  v_title text;
begin
  if new.semester_course_id is not null then
    select
      s.semester_number,
      upper(trim(coalesce(sc.code_override, c.course_code))),
      coalesce(sc.title_override, c.course_title)
    into v_sem_num, v_code, v_title
    from classmate.semester_courses sc
    join classmate.semesters s on s.id = sc.semester_id
    join classmate.courses c on c.id = sc.course_id
    where sc.id = new.semester_course_id;

    new.semester_number := coalesce(new.semester_number, v_sem_num);
    new.archive_course_code := coalesce(nullif(upper(trim(new.archive_course_code)), ''), v_code);
    new.archive_course_title := coalesce(nullif(trim(new.archive_course_title), ''), v_title);
  else
    if new.archive_course_code is not null then
      new.archive_course_code := nullif(upper(trim(new.archive_course_code)), '');
    end if;
    if new.archive_course_title is not null then
      new.archive_course_title := nullif(trim(new.archive_course_title), '');
    end if;
  end if;

  if new.category <> 'questions' then
    new.question_type := null;
  end if;

  return new;
end;
$$;

drop trigger if exists trg_sync_file_archive_metadata on classmate.file_metadata;
create trigger trg_sync_file_archive_metadata
  before insert or update on classmate.file_metadata
  for each row
  execute function classmate.sync_file_archive_metadata();

-- ============================================================================
-- 2. Helper: caller_department_id() — resolves the caller's department safely
-- ============================================================================
create or replace function classmate.caller_department_id()
returns uuid
language sql
stable security definer
set search_path to ''
as $$
  select coalesce(
    p.department_id,
    (select b.department_id from classmate.batches b where b.id = coalesce(p.effective_batch_id, p.batch_id) limit 1)
  )
  from classmate.profiles p
  where p.id = (select auth.uid())
    and p.verification_status = 'active';
$$;

revoke all on function classmate.caller_department_id() from public, anon;
grant execute on function classmate.caller_department_id() to authenticated;

-- Helper: can_access_archive_department(target_department uuid)
create or replace function classmate.can_access_archive_department(target_department uuid)
returns boolean
language sql
stable security definer
set search_path to ''
as $$
  select classmate.is_owner()
    or (
      not classmate.is_teacher_only()
      and classmate.is_active()
      and exists (
        select 1 from classmate.profiles p
        join classmate.departments d on d.id = target_department
        where p.id = (select auth.uid())
          and p.verification_status = 'active'
          and (
            (p.role = 'admin' and (p.institution_id is null or p.institution_id = d.institution_id))
            or classmate.caller_department_id() = target_department
          )
      )
    );
$$;

revoke all on function classmate.can_access_archive_department(uuid) from public, anon;
grant execute on function classmate.can_access_archive_department(uuid) to authenticated;

-- ============================================================================
-- 3. RLS policy so active department users can open & download archive files
--    via signed-classmate-resource across all batches in their department
-- ============================================================================
drop policy if exists department_archive_files on classmate.file_metadata;
create policy department_archive_files on classmate.file_metadata
  for select to authenticated
  using (
    status = 'active'
    and classmate.can_access_archive_department(department_id)
  );

-- ============================================================================
-- 4. RPC: department_archive_batches()
--    Lists all active batches in the caller's department with real-time counts
-- ============================================================================
create or replace function classmate.department_archive_batches()
returns jsonb
language plpgsql
stable security definer
set search_path to ''
as $$
declare
  v_dept uuid;
begin
  if not classmate.is_active() then
    raise exception 'Active account required' using errcode = '42501';
  end if;

  if classmate.is_teacher_only() then
    return '[]'::jsonb;
  end if;

  v_dept := classmate.caller_department_id();
  if v_dept is null and not classmate.is_owner() then
    return '[]'::jsonb;
  end if;

  return coalesce((
    select jsonb_agg(to_jsonb(q) order by q.batch_number desc)
    from (
      select
        b.id,
        b.department_id,
        d.code as department_code,
        d.name as department_name,
        b.batch_number,
        b.academic_session,
        (select s.semester_number from classmate.semesters s where s.batch_id = b.id and s.status = 'active' limit 1) as active_semester_number,
        (
          select count(distinct fm.semester_number)
          from classmate.file_metadata fm
          where fm.batch_id = b.id and fm.status = 'active' and fm.semester_number is not null
        )::int as semesters_with_data,
        (
          select count(*)
          from classmate.file_metadata fm
          where fm.batch_id = b.id and fm.status = 'active' and fm.category <> 'questions'
        )::int as materials_count,
        (
          select count(*)
          from classmate.file_metadata fm
          where fm.batch_id = b.id and fm.status = 'active' and fm.category = 'questions'
        )::int as questions_count
      from classmate.batches b
      join classmate.departments d on d.id = b.department_id
      where b.is_active
        and (
          (v_dept is not null and b.department_id = v_dept)
          or (v_dept is null and classmate.is_owner())
        )
    ) q
  ), '[]'::jsonb);
end;
$$;

revoke all on function classmate.department_archive_batches() from public, anon;
grant execute on function classmate.department_archive_batches() to authenticated;

-- ============================================================================
-- 5. RPC: department_archive_semesters(target_batch uuid)
--    Returns ONLY semesters that actually have files (skips empty past semesters)
-- ============================================================================
create or replace function classmate.department_archive_semesters(target_batch uuid)
returns jsonb
language plpgsql
stable security definer
set search_path to ''
as $$
declare
  v_dept uuid;
begin
  select department_id into v_dept from classmate.batches where id = target_batch and is_active;
  if v_dept is null or not classmate.can_access_archive_department(v_dept) then
    raise exception 'Archive access denied' using errcode = '42501';
  end if;

  return coalesce((
    select jsonb_agg(to_jsonb(q) order by q.semester_number desc)
    from (
      select
        fm.semester_number,
        coalesce((select s.status::text from classmate.semesters s where s.batch_id = target_batch and s.semester_number = fm.semester_number limit 1), 'completed') as status,
        count(distinct coalesce(fm.archive_course_code, fm.semester_course_id::text, 'GENERAL'))::int as courses_count,
        count(*) filter (where fm.category <> 'questions')::int as materials_count,
        count(*) filter (where fm.category = 'questions')::int as questions_count,
        count(*)::int as total_files
      from classmate.file_metadata fm
      where fm.batch_id = target_batch
        and fm.status = 'active'
        and fm.semester_number is not null
      group by fm.semester_number
      having count(*) > 0
    ) q
  ), '[]'::jsonb);
end;
$$;

revoke all on function classmate.department_archive_semesters(uuid) from public, anon;
grant execute on function classmate.department_archive_semesters(uuid) to authenticated;

-- ============================================================================
-- 6. RPC: department_archive_courses(target_batch uuid, target_semester_number smallint)
--    Returns unified courses with study material & question bank counts
-- ============================================================================
create or replace function classmate.department_archive_courses(
  target_batch uuid,
  target_semester_number smallint
)
returns jsonb
language plpgsql
stable security definer
set search_path to ''
as $$
declare
  v_dept uuid;
begin
  select department_id into v_dept from classmate.batches where id = target_batch and is_active;
  if v_dept is null or not classmate.can_access_archive_department(v_dept) then
    raise exception 'Archive access denied' using errcode = '42501';
  end if;

  return coalesce((
    select jsonb_agg(to_jsonb(q) order by q.course_code)
    from (
      select
        coalesce(nullif(upper(trim(fm.archive_course_code)), ''), 'GENERAL') as course_code,
        max(coalesce(nullif(trim(fm.archive_course_title), ''), 'General Resources')) as course_title,
        (array_agg(fm.semester_course_id) filter (where fm.semester_course_id is not null))[1] as semester_course_id,
        count(*) filter (where fm.category <> 'questions')::int as materials_count,
        count(*) filter (where fm.category = 'questions')::int as questions_count,
        count(*)::int as total_files
      from classmate.file_metadata fm
      where fm.batch_id = target_batch
        and fm.semester_number = target_semester_number
        and fm.status = 'active'
      group by coalesce(nullif(upper(trim(fm.archive_course_code)), ''), 'GENERAL')
    ) q
  ), '[]'::jsonb);
end;
$$;

revoke all on function classmate.department_archive_courses(uuid, smallint) from public, anon;
grant execute on function classmate.department_archive_courses(uuid, smallint) to authenticated;

-- ============================================================================
-- 7. RPC: department_archive_files(...)
--    Unified query & global search across batches, semesters, courses & Question Banks
-- ============================================================================
create or replace function classmate.department_archive_files(
  target_batch uuid default null,
  target_semester_number smallint default null,
  target_course_code text default null,
  target_section text default 'all',       -- 'all' | 'materials' | 'questions'
  target_question_type text default null,  -- 'ct' | 'final' | null
  target_exam_year text default null,
  target_search text default null,
  page_limit integer default 100
)
returns jsonb
language plpgsql
stable security definer
set search_path to ''
as $$
declare
  v_dept uuid;
  v_q text := nullif(trim(coalesce(target_search, '')), '');
  v_code text := nullif(upper(trim(coalesce(target_course_code, ''))), '');
begin
  if not classmate.is_active() or classmate.is_teacher_only() then
    return '[]'::jsonb;
  end if;

  if target_batch is not null then
    select department_id into v_dept from classmate.batches where id = target_batch and is_active;
    if v_dept is null or not classmate.can_access_archive_department(v_dept) then
      raise exception 'Archive access denied' using errcode = '42501';
    end if;
  else
    v_dept := classmate.caller_department_id();
    if v_dept is null and not classmate.is_owner() then
      return '[]'::jsonb;
    end if;
  end if;

  return coalesce((
    select jsonb_agg(to_jsonb(q))
    from (
      select
        fm.id,
        fm.department_id,
        fm.batch_id,
        b.batch_number,
        d.code as department_code,
        fm.semester_course_id,
        fm.semester_number,
        coalesce(nullif(upper(trim(fm.archive_course_code)), ''), 'GENERAL') as course_code,
        coalesce(nullif(trim(fm.archive_course_title), ''), 'General Resources') as course_title,
        fm.uploaded_by,
        p.full_name as uploader_name,
        fm.title,
        fm.description,
        fm.category,
        fm.question_type,
        fm.exam_year,
        fm.file_type,
        fm.mime_type,
        fm.size_bytes,
        fm.link_url,
        case
          when fm.link_url ~* '(drive\.google\.com|docs\.google\.com|google\.com/drive)' then 'drive'
          when fm.link_url is not null then 'external'
          else 'r2'
        end as provider,
        fm.created_at
      from classmate.file_metadata fm
      join classmate.batches b on b.id = fm.batch_id
      join classmate.departments d on d.id = fm.department_id
      left join classmate.profiles p on p.id = fm.uploaded_by
      where fm.status = 'active'
        and (
          (target_batch is not null and fm.batch_id = target_batch)
          or (target_batch is null and (v_dept is null or fm.department_id = v_dept))
        )
        and (target_semester_number is null or fm.semester_number = target_semester_number)
        and (v_code is null or coalesce(nullif(upper(trim(fm.archive_course_code)), ''), 'GENERAL') = v_code)
        and (
          target_section = 'all'
          or (target_section = 'questions' and fm.category = 'questions')
          or (target_section = 'materials' and fm.category <> 'questions')
        )
        and (target_question_type is null or fm.question_type = target_question_type)
        and (target_exam_year is null or fm.exam_year = target_exam_year)
        and (
          v_q is null
          or fm.title ilike '%' || v_q || '%'
          or coalesce(fm.archive_course_code, '') ilike '%' || v_q || '%'
          or coalesce(fm.archive_course_title, '') ilike '%' || v_q || '%'
          or coalesce(fm.exam_year, '') ilike '%' || v_q || '%'
          or ('batch ' || b.batch_number::text) ilike '%' || v_q || '%'
        )
      order by fm.created_at desc
      limit least(greatest(coalesce(page_limit, 100), 1), 200)
    ) q
  ), '[]'::jsonb);
end;
$$;

revoke all on function classmate.department_archive_files(uuid, smallint, text, text, text, text, text, integer) from public, anon;
grant execute on function classmate.department_archive_files(uuid, smallint, text, text, text, text, text, integer) to authenticated;

-- ============================================================================
-- 8. RPC: add_archive_link(...) — allows ANY active dept user to contribute links
-- ============================================================================
create or replace function classmate.add_archive_link(
  target_batch uuid,
  target_semester_number smallint,
  target_course_code text,
  target_course_title text,
  target_title text,
  target_link_url text,
  target_category text default 'notes',
  target_question_type text default null,
  target_exam_year text default null,
  target_semester_course uuid default null
)
returns jsonb
language plpgsql
security definer
set search_path to ''
as $$
declare
  v_dept uuid;
  v_url text := trim(coalesce(target_link_url, ''));
  v_provider text := 'external';
  v_category text := case when target_category = 'questions' then 'questions' else 'notes' end;
  v_qtype text := case when v_category = 'questions' and target_question_type in ('ct', 'final') then target_question_type else null end;
  v_row classmate.file_metadata%rowtype;
begin
  select department_id into v_dept from classmate.batches where id = target_batch and is_active;
  if v_dept is null or not classmate.can_access_archive_department(v_dept) then
    raise exception 'You do not have permission to contribute to this archive.' using errcode = '42501';
  end if;

  if target_semester_number is null or target_semester_number not between 1 and 8 then
    raise exception 'Please select a valid semester (1–8).';
  end if;

  if trim(coalesce(target_title, '')) = '' then
    raise exception 'Resource title is required.';
  end if;

  if not (v_url ~* '^https?://') then
    raise exception 'Please provide a valid http:// or https:// link.';
  end if;

  if v_url ~* '(drive\.google\.com|docs\.google\.com|google\.com/drive)' then
    v_provider := 'drive';
  end if;

  insert into classmate.file_metadata (
    department_id,
    batch_id,
    semester_course_id,
    semester_number,
    archive_course_code,
    archive_course_title,
    uploaded_by,
    title,
    category,
    question_type,
    exam_year,
    file_type,
    r2_object_key,
    mime_type,
    size_bytes,
    link_url,
    status
  ) values (
    v_dept,
    target_batch,
    target_semester_course,
    target_semester_number,
    nullif(upper(trim(coalesce(target_course_code, ''))), ''),
    nullif(trim(coalesce(target_course_title, '')), ''),
    auth.uid(),
    trim(target_title),
    v_category,
    v_qtype,
    nullif(trim(coalesce(target_exam_year, '')), ''),
    'link',
    'link/' || gen_random_uuid()::text,
    'text/uri-list',
    0,
    v_url,
    'active'
  ) returning * into v_row;

  return to_jsonb(v_row);
end;
$$;

revoke all on function classmate.add_archive_link(uuid, smallint, text, text, text, text, text, text, text, uuid) from public, anon;
grant execute on function classmate.add_archive_link(uuid, smallint, text, text, text, text, text, text, text, uuid) to authenticated;

-- ============================================================================
-- 9. RPC: update_archive_file & delete_archive_file
--    Uploader can manage own uploads; CR (of batch), Admin, and Owner manage any
-- ============================================================================
create or replace function classmate.update_archive_file(
  target_file uuid,
  target_title text,
  target_category text default null,
  target_question_type text default null,
  target_exam_year text default null,
  target_link_url text default null
)
returns jsonb
language plpgsql
security definer
set search_path to ''
as $$
declare
  v_row classmate.file_metadata%rowtype;
  v_cat text;
  v_qtype text;
begin
  select * into v_row from classmate.file_metadata where id = target_file and status = 'active';
  if v_row.id is null then
    raise exception 'File not found' using errcode = 'P0002';
  end if;

  if not (
    v_row.uploaded_by = auth.uid()
    or classmate.is_owner()
    or classmate.can_manage_batch(v_row.batch_id)
  ) then
    raise exception 'You do not have permission to edit this file.' using errcode = '42501';
  end if;

  v_cat := coalesce(case when target_category = 'questions' then 'questions' when target_category is not null then 'notes' else null end, v_row.category);
  v_qtype := case when v_cat = 'questions' and target_question_type in ('ct', 'final') then target_question_type else case when v_cat = 'questions' then v_row.question_type else null end end;

  update classmate.file_metadata
  set
    title = coalesce(nullif(trim(target_title), ''), v_row.title),
    category = v_cat,
    question_type = v_qtype,
    exam_year = case when target_exam_year is not null then nullif(trim(target_exam_year), '') else v_row.exam_year end,
    link_url = case when target_link_url is not null and v_row.link_url is not null then trim(target_link_url) else v_row.link_url end
  where id = target_file
  returning * into v_row;

  return to_jsonb(v_row);
end;
$$;

revoke all on function classmate.update_archive_file(uuid, text, text, text, text, text) from public, anon;
grant execute on function classmate.update_archive_file(uuid, text, text, text, text, text) to authenticated;

create or replace function classmate.delete_archive_file(target_file uuid)
returns jsonb
language plpgsql
security definer
set search_path to ''
as $$
declare
  v_row classmate.file_metadata%rowtype;
begin
  select * into v_row from classmate.file_metadata where id = target_file and status = 'active';
  if v_row.id is null then
    raise exception 'File not found' using errcode = 'P0002';
  end if;

  if not (
    v_row.uploaded_by = auth.uid()
    or classmate.is_owner()
    or classmate.can_manage_batch(v_row.batch_id)
  ) then
    raise exception 'You do not have permission to delete this file.' using errcode = '42501';
  end if;

  update classmate.file_metadata
  set status = 'archived'
  where id = target_file;

  return jsonb_build_object('id', target_file, 'archived', true);
end;
$$;

revoke all on function classmate.delete_archive_file(uuid) from public, anon;
grant execute on function classmate.delete_archive_file(uuid) to authenticated;

-- ============================================================================
-- 10. RPC: department_archive_course_options(target_batch uuid, target_semester_number smallint)
--     Returns known courses for a batch+semester so the Upload modal can offer autocomplete
-- ============================================================================
create or replace function classmate.department_archive_course_options(
  target_batch uuid,
  target_semester_number smallint
)
returns jsonb
language plpgsql
stable security definer
set search_path to ''
as $$
declare
  v_dept uuid;
begin
  select department_id into v_dept from classmate.batches where id = target_batch and is_active;
  if v_dept is null or not classmate.can_access_archive_department(v_dept) then
    return '[]'::jsonb;
  end if;

  return coalesce((
    select jsonb_agg(to_jsonb(q) order by q.course_code)
    from (
      select distinct on (course_code)
        course_code,
        course_title,
        semester_course_id
      from (
        select
          upper(trim(coalesce(sc.code_override, c.course_code))) as course_code,
          coalesce(sc.title_override, c.course_title) as course_title,
          sc.id as semester_course_id
        from classmate.semester_courses sc
        join classmate.semesters s on s.id = sc.semester_id
        join classmate.courses c on c.id = sc.course_id
        where s.batch_id = target_batch and s.semester_number = target_semester_number
        union all
        select
          upper(trim(fm.archive_course_code)) as course_code,
          fm.archive_course_title as course_title,
          fm.semester_course_id
        from classmate.file_metadata fm
        where fm.batch_id = target_batch
          and fm.semester_number = target_semester_number
          and fm.status = 'active'
          and fm.archive_course_code is not null
      ) combined
      where course_code is not null and course_code <> ''
    ) q
  ), '[]'::jsonb);
end;
$$;

revoke all on function classmate.department_archive_course_options(uuid, smallint) from public, anon;
grant execute on function classmate.department_archive_course_options(uuid, smallint) to authenticated;

notify pgrst, 'reload schema';

commit;
