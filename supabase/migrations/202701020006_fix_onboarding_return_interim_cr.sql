-- Fix complete_student_onboarding returning stale profile BEFORE auto_assign_first_batch_cr AFTER trigger runs.
-- Re-selecting classmate.profiles right before RETURN ensures the very first student in a new batch
-- immediately receives is_cr=true, is_interim_cr=true, and cr_valid_until on their very first login.

begin;

create or replace function classmate.complete_student_onboarding(
  selected_department uuid,
  entered_student_id text default null::text,
  entered_batch_number smallint default null::smallint,
  entered_session smallint default null::smallint
)
returns classmate.profiles
language plpgsql
security definer
set search_path = ''
as $$
declare
  p classmate.profiles%rowtype;
  d classmate.departments%rowtype;
  matched text[];
  derived_session smallint;
  derived_batch smallint;
  resolved_batch uuid;
begin
  p := classmate.create_or_initialize_profile();
  if p.role <> 'student' then raise exception 'Student onboarding only' using errcode = '42501'; end if;
  if p.department_id is not null and p.verification_status = 'active' then return p; end if;

  select * into d from classmate.departments where id = selected_department and is_active;
  if d.id is null then raise exception 'Department unavailable'; end if;

  if d.email_prefix is not null then
    matched := regexp_match(p.email, '^([a-z]+)([0-9]{2})([0-9]{3,4})@mbstu[.]ac[.]bd$');
    if matched is null or matched[1] <> d.email_prefix then
      raise exception 'Institutional email does not match department';
    end if;
    derived_session := matched[2]::smallint;
    derived_batch := derived_session - d.session_offset;
    if derived_batch < 0 then raise exception 'Invalid department session offset'; end if;
    insert into classmate.batches(department_id, batch_number, academic_session)
    values (d.id, derived_batch, derived_session)
    on conflict (department_id, batch_number) do nothing;
    select id into resolved_batch from classmate.batches
      where department_id = d.id and batch_number = derived_batch
        and academic_session = derived_session and is_active;
    if resolved_batch is null then raise exception 'Batch/session conflict'; end if;
    update classmate.profiles set department_id = d.id, batch_id = resolved_batch,
      student_id = upper(matched[1] || matched[2] || matched[3]),
      academic_session = derived_session, requested_batch_number = null,
      profile_source = 'auto', verification_status = 'active', rejection_reason = null,
      updated_at = now() where id = p.id;
    -- Re-fetch after AFTER UPDATE trigger (auto_assign_first_batch_cr) has promoted the first student
    select * into p from classmate.profiles where id = p.id;
  else
    if entered_student_id is null or trim(entered_student_id) !~ '^[A-Za-z0-9-]{4,30}$'
      or entered_batch_number is null or entered_batch_number not between 0 and 99
      or entered_session is null or entered_session not between 0 and 99 then
      raise exception 'Student ID, batch, and session are required';
    end if;
    update classmate.profiles set department_id = d.id, batch_id = null,
      student_id = upper(trim(entered_student_id)), academic_session = entered_session,
      requested_batch_number = entered_batch_number, profile_source = 'manual',
      verification_status = 'pending', rejection_reason = null, updated_at = now()
    where id = p.id returning * into p;
  end if;
  return p;
end;
$$;

commit;
