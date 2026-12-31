-- Support archive uploads for senior/junior batches not yet on ClassMate.
-- Zero ghost rows in classmate.batches; stores optional archive_batch_number on file_metadata.

begin;

alter table classmate.file_metadata
  add column if not exists archive_batch_number smallint;

alter table classmate.file_metadata
  drop constraint if exists file_metadata_archive_batch_number_check;

alter table classmate.file_metadata
  add constraint file_metadata_archive_batch_number_check
  check (archive_batch_number is null or archive_batch_number between 1 and 99);

create index if not exists file_metadata_dept_archive_batch_idx
  on classmate.file_metadata (department_id, archive_batch_number)
  where status = 'active' and archive_batch_number is not null;

-- Update department_archive_files to return coalesce(fm.archive_batch_number, b.batch_number)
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
        coalesce(fm.archive_batch_number, b.batch_number) as batch_number,
        (fm.archive_batch_number is not null) as is_external_batch,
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
      left join classmate.batches b on b.id = fm.batch_id
      join classmate.departments d on d.id = fm.department_id
      left join classmate.profiles p on p.id = fm.uploaded_by
      where fm.status = 'active'
        and (
          (target_batch is not null and fm.batch_id = target_batch and fm.archive_batch_number is null)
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
          or ('batch ' || coalesce(fm.archive_batch_number, b.batch_number)::text) ilike '%' || v_q || '%'
        )
      order by fm.created_at desc
      limit least(greatest(coalesce(page_limit, 100), 1), 200)
    ) q
  ), '[]'::jsonb);
end;
$$;

revoke all on function classmate.department_archive_files(uuid, smallint, text, text, text, text, text, integer) from public, anon;
grant execute on function classmate.department_archive_files(uuid, smallint, text, text, text, text, text, integer) to authenticated;

-- Update add_archive_link to accept optional target_archive_batch_number while enforcing can_contribute_archive
drop function if exists classmate.add_archive_link(uuid, smallint, text, text, text, text, text, text, text, uuid);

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
  target_semester_course uuid default null,
  target_archive_batch_number smallint default null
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
  v_ext_batch smallint := case when target_archive_batch_number between 1 and 99 then target_archive_batch_number else null end;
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
    archive_batch_number,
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
    case when v_ext_batch is null then target_semester_course else null end,
    target_semester_number,
    v_ext_batch,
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

revoke all on function classmate.add_archive_link(uuid, smallint, text, text, text, text, text, text, text, uuid, smallint) from public, anon;
grant execute on function classmate.add_archive_link(uuid, smallint, text, text, text, text, text, text, text, uuid, smallint) to authenticated;

-- Never spam batches with Resource notices/pushes for:
--  1. external/non-ClassMate archive batches (archive_batch_number is not null)
--  2. Question Bank uploads (category = 'questions')
--  3. past/different-semester archive uploads (semester_number != batch's active semester)
create or replace function classmate.sync_resource_notice()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  resource_title text;
  v_active_sem smallint;
begin
  if old.status = 'pending' and new.status = 'active' then
    if new.archive_batch_number is not null or new.category = 'questions' then
      return new;
    end if;

    if new.semester_number is not null then
      select s.semester_number into v_active_sem
      from classmate.semesters s
      where s.batch_id = new.batch_id and s.status = 'active'
      limit 1;
      if v_active_sem is not null and new.semester_number <> v_active_sem then
        return new;
      end if;
    end if;

    resource_title := left('Resource: ' || new.title, 200);
    insert into classmate.notices(
      department_id, batch_id, semester_course_id,
      author_id, title, body, resource_id
    )
    values (
      new.department_id, new.batch_id, new.semester_course_id,
      new.uploaded_by, resource_title,
      'A new learning resource has been shared. Open the file below.', new.id
    );
  elsif old.status in ('active', 'deleting') and new.status = 'archived' then
    delete from classmate.notification_outbox o
      using classmate.notices n
      where n.resource_id = new.id and o.kind = 'notice' and o.record_id = n.id;
    delete from classmate.notices where resource_id = new.id;
  end if;
  return new;
end;
$$;

-- Automatically adopt pre-uploaded external-batch archive files when that batch
-- finally joins ClassMate — zero data loss, zero retroactive notifications.
create or replace function classmate.claim_archive_files_for_new_batch()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  if new.department_id is not null and new.batch_number is not null then
    update classmate.file_metadata
    set batch_id = new.id,
        archive_batch_number = null
    where department_id = new.department_id
      and archive_batch_number = new.batch_number
      and status = 'active';
  end if;
  return new;
end;
$$;

drop trigger if exists trg_claim_archive_files_for_new_batch on classmate.batches;
create trigger trg_claim_archive_files_for_new_batch
  after insert on classmate.batches
  for each row
  execute function classmate.claim_archive_files_for_new_batch();

commit;
