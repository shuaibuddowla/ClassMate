-- 202701020004_realtime_notice_tables.sql
-- Ensure public.notice_attachments and classmate.notice_reactions publish realtime changes
-- so the Notices tab updates instantaneously via WebSocket without periodic polling.

BEGIN;

DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_publication_tables
    WHERE pubname = 'supabase_realtime' AND schemaname = 'public' AND tablename = 'notice_attachments'
  ) THEN
    ALTER PUBLICATION supabase_realtime ADD TABLE public.notice_attachments;
  END IF;

  IF EXISTS (
    SELECT 1 FROM information_schema.tables
    WHERE table_schema = 'classmate' AND table_name = 'notice_reactions'
  ) AND NOT EXISTS (
    SELECT 1 FROM pg_publication_tables
    WHERE pubname = 'supabase_realtime' AND schemaname = 'classmate' AND tablename = 'notice_reactions'
  ) THEN
    ALTER PUBLICATION supabase_realtime ADD TABLE classmate.notice_reactions;
  END IF;
END $$;

COMMIT;
