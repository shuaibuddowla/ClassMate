-- Restrict ClassMate strictly to Computer Science and Engineering (CSE), MBSTU.
-- Preserves ALL CSE batches, courses, routines, notices, archive files, and visiting faculty
-- teachers (re-pointing any teacher_directory rows used by CSE to the CSE department first).
-- Deletes all non-CSE departments and non-MBSTU institutions cleanly.

begin;

do $$
declare
  v_cse_id uuid;
  v_mbstu_id uuid;
  v_other_depts uuid[];
  v_other_batches uuid[];
  v_other_semesters uuid[];
  v_other_sc uuid[];
  v_other_profiles uuid[];
begin
  -- 1. Locate CSE department & MBSTU institution
  select id into v_cse_id
  from classmate.departments
  where lower(code) = 'cse'
  limit 1;

  if v_cse_id is null then
    raise exception 'CSE department not found; aborting safely.';
  end if;

  -- Ensure CSE is active and linked to MBSTU (if institution_id column exists)
  update classmate.departments
  set is_active = true
  where id = v_cse_id;

  -- Gather non-CSE department IDs & child IDs
  select coalesce(array_agg(id), '{}'::uuid[]) into v_other_depts
  from classmate.departments
  where id <> v_cse_id;

  if array_length(v_other_depts, 1) is null then
    raise notice 'Already CSE-only; nothing to delete.';
    return;
  end if;

  -- 2. Protect ALL visiting faculty teachers in teacher_directory (Physics, Math, Chem, etc.)
  --    by moving them under CSE before deleting other departments so zero CSE courses break.
  update classmate.teacher_directory td
  set department_id = v_cse_id
  where td.department_id = any(v_other_depts)
    and (
      exists (
        select 1 from classmate.semester_courses sc
        join classmate.semesters s on s.id = sc.semester_id
        join classmate.batches b on b.id = s.batch_id
        where b.department_id = v_cse_id
          and sc.teacher_record_id = td.id
      )
      or td.department_id in (
        select id from classmate.departments
        where lower(code) in ('phy', 'chem', 'math', 'acct', 'eco', 'stat', 'eng', 'hum', 'eee', 'bge')
      )
    );

  -- Also re-point any courses/files attached to CSE batches
  update classmate.courses c
  set department_id = v_cse_id
  where c.department_id = any(v_other_depts)
    and exists (
      select 1 from classmate.semester_courses sc
      join classmate.semesters s on s.id = sc.semester_id
      join classmate.batches b on b.id = s.batch_id
      where b.department_id = v_cse_id
        and sc.course_id = c.id
    );

  update classmate.file_metadata fm
  set department_id = v_cse_id
  where fm.department_id = any(v_other_depts)
    and exists (
      select 1 from classmate.batches b
      where b.id = fm.batch_id and b.department_id = v_cse_id
    );

  -- Gather remaining non-CSE batch/semester/course/profile IDs
  select coalesce(array_agg(id), '{}'::uuid[]) into v_other_batches
  from classmate.batches
  where department_id = any(v_other_depts);

  select coalesce(array_agg(id), '{}'::uuid[]) into v_other_semesters
  from classmate.semesters
  where batch_id = any(v_other_batches);

  select coalesce(array_agg(id), '{}'::uuid[]) into v_other_sc
  from classmate.semester_courses
  where semester_id = any(v_other_semesters);

  select coalesce(array_agg(id), '{}'::uuid[]) into v_other_profiles
  from classmate.profiles
  where department_id = any(v_other_depts)
    and role <> 'admin';

  -- 3. Delete non-CSE child rows in strict foreign-key order
  delete from classmate.notification_outbox where department_id = any(v_other_depts);
  delete from classmate.notices where department_id = any(v_other_depts) or batch_id = any(v_other_batches);
  delete from classmate.class_changes where department_id = any(v_other_depts) or batch_id = any(v_other_batches);
  delete from classmate.assessments where batch_id = any(v_other_batches);
  delete from classmate.routine_slots where semester_course_id = any(v_other_sc);
  delete from classmate.teacher_course_assignments where semester_course_id = any(v_other_sc);
  delete from classmate.file_metadata where department_id = any(v_other_depts) or batch_id = any(v_other_batches);
  delete from classmate.batch_overrides where effective_batch_id = any(v_other_batches);

  -- Clear any auxiliary tables referencing non-CSE batches
  if to_regclass('classmate.ai_requests') is not null then
    delete from classmate.ai_requests where batch_id = any(v_other_batches);
  end if;
  if to_regclass('classmate.polls') is not null then
    delete from classmate.polls where batch_id = any(v_other_batches);
  end if;
  if to_regclass('classmate.blood_requests') is not null then
    delete from classmate.blood_requests where batch_id = any(v_other_batches);
  end if;
  if to_regclass('classmate.attendance_sessions') is not null then
    delete from classmate.attendance_sessions where batch_id = any(v_other_batches);
  end if;
  if to_regclass('classmate.pre_seeded_students') is not null then
    delete from classmate.pre_seeded_students where batch_id = any(v_other_batches);
  end if;
  if to_regclass('classmate.cr_allowlist') is not null then
    delete from classmate.cr_allowlist
    where batch_id = any(v_other_batches) or department_id = any(v_other_depts);
  end if;
  if to_regclass('classmate.student_roster') is not null then
    delete from classmate.student_roster where batch_id = any(v_other_batches);
  end if;
  if to_regclass('classmate.batch_fund_deposits') is not null then
    delete from classmate.batch_fund_deposits where batch_id = any(v_other_batches);
  end if;
  if to_regclass('classmate.batch_fund_expenses') is not null then
    delete from classmate.batch_fund_expenses where batch_id = any(v_other_batches);
  end if;
  if to_regclass('classmate.batch_fund_collections') is not null then
    delete from classmate.batch_fund_collections where batch_id = any(v_other_batches);
  end if;
  if to_regclass('classmate.batch_fund_payers') is not null then
    delete from classmate.batch_fund_payers where batch_id = any(v_other_batches);
  end if;

  -- Delete non-CSE semester_courses, semesters, batches
  delete from classmate.semester_courses where id = any(v_other_sc);
  delete from classmate.semesters where id = any(v_other_semesters);
  delete from classmate.batches where id = any(v_other_batches);

  -- Delete any remaining non-CSE teacher_directory & courses rows
  delete from classmate.teacher_directory where department_id = any(v_other_depts);
  delete from classmate.courses where department_id = any(v_other_depts);

  -- Clear department_id references on any non-CSE profiles before dropping departments
  delete from classmate.profiles where id = any(v_other_profiles);
  update classmate.profiles
  set department_id = v_cse_id
  where department_id = any(v_other_depts);

  -- 4. Delete ALL non-CSE departments
  delete from classmate.departments where id = any(v_other_depts);

  -- 5. Delete non-MBSTU universities (e.g. RU) from public.universities
  if to_regclass('public.universities') is not null then
    delete from public.universities
    where lower(coalesce(code, '')) <> 'mbstu'
      and lower(coalesce(email_domain, '')) <> 'mbstu.ac.bd';
  end if;

  raise notice 'Successfully restricted ClassMate to MBSTU CSE only.';
end $$;

-- 6. Restrict email constraint strictly to @mbstu.ac.bd (plus @gmail.com for verified teachers)
alter table classmate.profiles drop constraint if exists profiles_email_check;
alter table classmate.profiles add constraint profiles_email_check check (
  email = lower(email) and email ~ '^[^[:space:]@]+@[^[:space:]@]+$' and (
    email like '%@mbstu.ac.bd'
    or (role = 'teacher' and email ~ '^[^[:space:]@]+@gmail[.]com$')
  )
);

notify pgrst, 'reload schema';

commit;
