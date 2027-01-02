-- Make delete_notice idempotent for admins/owners so deleting an already-deleted notice
-- never raises a misleading 'Notice permission denied' error.

begin;

create or replace function classmate.delete_notice(target_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  notice_row classmate.notices%rowtype;
begin
  select * into notice_row from classmate.notices where id = target_id;
  if notice_row.id is null then
    if classmate.is_owner() or exists (select 1 from classmate.profiles p where p.id = auth.uid() and p.role = 'admin') then
      return;
    end if;
    raise exception 'Notice permission denied' using errcode = '42501';
  end if;

  if not (
    classmate.is_owner()
    or exists (
      select 1 from classmate.profiles p
      join classmate.batches b on b.id = notice_row.batch_id
      join classmate.departments d on d.id = b.department_id
      where p.id = auth.uid()
        and p.role = 'admin'
        and (p.institution_id is null or p.institution_id = d.institution_id)
    )
    or (notice_row.author_id = auth.uid() and classmate.can_post(notice_row.batch_id, notice_row.semester_course_id))
  ) then
    raise exception 'Notice permission denied' using errcode = '42501';
  end if;

  delete from classmate.notification_outbox
  where kind in ('notice', 'notice_updated', 'notice_deleted') and record_id = target_id;

  delete from classmate.notices where id = target_id;

  if notice_row.class_change_id is not null then
    delete from classmate.notification_outbox
    where kind = 'class_change' and record_id = notice_row.class_change_id;
    delete from classmate.class_changes where id = notice_row.class_change_id;
  end if;

  if not notice_row.silent then
    insert into classmate.notification_outbox(
      kind, record_id, department_id, batch_id, semester_course_id, routing_label
    ) values (
      'notice_deleted',
      notice_row.id,
      notice_row.department_id,
      notice_row.batch_id,
      notice_row.semester_course_id,
      classmate.routing_label(notice_row.batch_id, notice_row.semester_course_id)
    );
  end if;

  insert into classmate.audit_log(actor_id, action, target_id)
  values (auth.uid(), 'delete_notice', target_id);
end;
$$;

commit;
