-- Allow Admin/Owner to add a batch override for a batch number that doesn't exist yet
-- in classmate.batches (digits-only batch number). Automatically creates the real batch row
-- using the department's session_offset and syncs the override so readmitted students
-- automatically land in that batch when they sign in.

begin;

create or replace function classmate.ensure_department_batch(
  target_department uuid,
  target_batch_number smallint
)
returns classmate.batches
language plpgsql
security definer
set search_path to ''
as $$
declare
  v_dept classmate.departments%rowtype;
  v_batch classmate.batches%rowtype;
  v_session smallint;
begin
  if not (
    classmate.is_owner()
    or exists (
      select 1 from classmate.profiles p
      where p.id = auth.uid()
        and p.verification_status = 'active'
        and p.role = 'admin'
    )
  ) then
    raise exception 'Only admins or owners can create a new batch.' using errcode = '42501';
  end if;

  if target_batch_number is null or target_batch_number not between 1 and 99 then
    raise exception 'Batch number must be digits only between 1 and 99.' using errcode = '22023';
  end if;

  select * into v_dept
  from classmate.departments
  where id = target_department and is_active;

  if v_dept.id is null then
    raise exception 'Department not found or inactive.' using errcode = '22023';
  end if;

  select * into v_batch
  from classmate.batches
  where department_id = v_dept.id
    and batch_number = target_batch_number
  limit 1;

  if v_batch.id is not null then
    if not v_batch.is_active then
      update classmate.batches
      set is_active = true
      where id = v_batch.id
      returning * into v_batch;
    end if;
    return v_batch;
  end if;

  v_session := (target_batch_number + coalesce(v_dept.session_offset, 0))::smallint;

  insert into classmate.batches (
    department_id,
    batch_number,
    academic_session,
    is_active
  )
  values (
    v_dept.id,
    target_batch_number,
    v_session,
    true
  )
  returning * into v_batch;

  return v_batch;
end;
$$;

revoke all on function classmate.ensure_department_batch(uuid, smallint) from public, anon;
grant execute on function classmate.ensure_department_batch(uuid, smallint) to authenticated;

create or replace function classmate.set_batch_override_by_number(
  target_student_id text,
  target_department uuid,
  target_batch_number smallint,
  target_reason text default null
)
returns jsonb
language plpgsql
security definer
set search_path to ''
as $$
declare
  v_batch classmate.batches%rowtype;
begin
  v_batch := classmate.ensure_department_batch(target_department, target_batch_number);
  return classmate.set_batch_override(target_student_id, v_batch.id, target_reason);
end;
$$;

revoke all on function classmate.set_batch_override_by_number(text, uuid, smallint, text) from public, anon;
grant execute on function classmate.set_batch_override_by_number(text, uuid, smallint, text) to authenticated;

notify pgrst, 'reload schema';

commit;
