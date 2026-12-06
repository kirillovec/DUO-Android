-- 0013: allow idempotent retries of a user's own private photo upload.
-- The Android outbox replays uncertain uploads with x-upsert=true. Storage
-- UPDATE remains limited to the uploader's own folder inside their pair.
create policy "owners update own media" on storage.objects
for update to authenticated
using (
  bucket_id = 'duo-private'
  and public.duo_is_member(((storage.foldername(name))[1])::uuid)
  and (storage.foldername(name))[2] = auth.uid()::text
)
with check (
  bucket_id = 'duo-private'
  and public.duo_is_member(((storage.foldername(name))[1])::uuid)
  and (storage.foldername(name))[2] = auth.uid()::text
);
