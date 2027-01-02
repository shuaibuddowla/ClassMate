-- 202701020002_enrich_notice_ai_rpc.sql
-- Adds classmate.enrich_notice_ai(...) so two-phase notice posting can let ClassMate AI
-- finish with full response time in the background and silently update the notice title/body
-- WITHOUT sending a duplicate 'notice_updated' push notification to students.

BEGIN;

CREATE OR REPLACE FUNCTION classmate.enrich_notice_ai(
  target_id uuid,
  target_title text,
  target_body text
)
RETURNS classmate.notices
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
declare
  notice_row classmate.notices%rowtype;
begin
  select * into notice_row from classmate.notices where id = target_id;
  if notice_row.id is null or not (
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

  -- Only allow silent AI enrichment within 30 minutes of creation to avoid masking later edits
  if notice_row.published_at < now() - interval '30 minutes' then
    return notice_row;
  end if;

  update classmate.notices
  set
    title = coalesce(nullif(trim(target_title), ''), title),
    body = coalesce(nullif(target_body, ''), body)
  where id = target_id
  returning * into notice_row;

  return notice_row;
end;
$function$;

REVOKE ALL ON FUNCTION classmate.enrich_notice_ai(uuid, text, text) FROM public, anon;
GRANT EXECUTE ON FUNCTION classmate.enrich_notice_ai(uuid, text, text) TO authenticated, service_role;

COMMIT;
