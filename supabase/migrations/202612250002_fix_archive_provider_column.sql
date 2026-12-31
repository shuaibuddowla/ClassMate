-- 202612250002_fix_archive_provider_column.sql
-- Fix: classmate.file_metadata has no `provider` column, so compute it from `link_url`.

begin;

create or replace function classmate.department_archive_files(
  target_batch uuid default null,
  target_semester_number smallint default null,
  target_course_code text default null,
  target_section text default 'all',
  target_question_type text default null,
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

notify pgrst, 'reload schema';

commit;
