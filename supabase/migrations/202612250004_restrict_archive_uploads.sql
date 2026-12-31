-- Restrict Department Archive uploads & link additions to Owner, Admin, CR, and Teachers only.
-- Regular students retain full read/open/download access.

create or replace function classmate.can_contribute_archive(target_department uuid)
returns boolean
language sql
stable security definer
set search_path to ''
as $$
  select classmate.is_owner()
    or exists (
      select 1
      from classmate.profiles p
      where p.id = auth.uid()
        and p.verification_status = 'active'
        and (
          p.role in ('admin', 'teacher')
          or (
            p.is_cr = true
            and classmate.can_access_archive_department(target_department)
          )
        )
    );
$$;

revoke all on function classmate.can_contribute_archive(uuid) from public, anon;
grant execute on function classmate.can_contribute_archive(uuid) to authenticated;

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
  if v_dept is null or not classmate.can_contribute_archive(v_dept) then
    raise exception 'Only admins, class representatives, and teachers can add files to this archive.' using errcode = '42501';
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
