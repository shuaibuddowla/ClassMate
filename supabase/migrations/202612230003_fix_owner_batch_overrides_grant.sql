-- 202612230003_fix_owner_batch_overrides_grant.sql
-- Restore EXECUTE privilege on batch override RPCs for authenticated users.
-- 202611070006 dropped and recreated classmate.owner_batch_overrides() without
-- re-granting EXECUTE to authenticated, and 202611250001 revoked from anon/public.
-- Access remains strictly gated inside each function via classmate.can_manage_batch().

begin;

revoke all on function classmate.owner_batch_overrides() from public, anon;
grant execute on function classmate.owner_batch_overrides() to authenticated;

revoke all on function classmate.set_batch_override(text, uuid, text) from public, anon;
grant execute on function classmate.set_batch_override(text, uuid, text) to authenticated;

revoke all on function classmate.delete_batch_override(text, uuid) from public, anon;
grant execute on function classmate.delete_batch_override(text, uuid) to authenticated;

notify pgrst, 'reload schema';

commit;
