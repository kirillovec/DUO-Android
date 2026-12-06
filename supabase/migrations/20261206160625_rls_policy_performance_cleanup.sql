-- Reduce repeated RLS work without widening access.
-- Exact duplicate policies from migrations 0003/0008 are removed; the
-- effective pair-membership and author checks remain unchanged.
-- Auth helpers are wrapped in scalar subqueries so PostgreSQL can evaluate
-- them once per statement rather than once per candidate row.

-- Remove the duplicate policy set introduced by the historical shared-content
-- migrations. Keep the newer pair-members policies and their column grants.
drop policy if exists "members add events" on public.duo_events;
drop policy if exists "members update events" on public.duo_events;
drop policy if exists "members delete events" on public.duo_events;

drop policy if exists "members add shopping" on public.duo_shopping_items;
drop policy if exists "members update shopping" on public.duo_shopping_items;
drop policy if exists "members delete shopping" on public.duo_shopping_items;

drop policy if exists "members add tasks" on public.duo_tasks;
drop policy if exists "members update tasks" on public.duo_tasks;
drop policy if exists "members delete tasks" on public.duo_tasks;

drop policy if exists "members add wishes" on public.duo_wishes;
drop policy if exists "members update wishes" on public.duo_wishes;
drop policy if exists "members delete wishes" on public.duo_wishes;

-- Recreate the remaining INSERT policies with init-plan friendly auth.uid().
drop policy if exists "pair members insert events" on public.duo_events;
create policy "pair members insert events" on public.duo_events
for insert to authenticated
with check (public.duo_is_member(pair_id) and created_by = (select auth.uid()));

drop policy if exists "pair members insert shopping" on public.duo_shopping_items;
create policy "pair members insert shopping" on public.duo_shopping_items
for insert to authenticated
with check (public.duo_is_member(pair_id) and created_by = (select auth.uid()));

drop policy if exists "pair members insert tasks" on public.duo_tasks;
create policy "pair members insert tasks" on public.duo_tasks
for insert to authenticated
with check (public.duo_is_member(pair_id) and created_by = (select auth.uid()));

drop policy if exists "pair members insert wishes" on public.duo_wishes;
create policy "pair members insert wishes" on public.duo_wishes
for insert to authenticated
with check (public.duo_is_member(pair_id) and created_by = (select auth.uid()));

-- Expenses are read by both pair members and inserted by the author.
-- The old ALL policy exceeded the actual table grants and duplicated SELECT.
drop policy if exists "members manage expenses" on public.duo_expenses;
create policy "members add expenses" on public.duo_expenses
for insert to authenticated
with check (public.duo_is_member(pair_id) and created_by = (select auth.uid()));

-- Answers: both partners can read; each user can insert/update only their own.
-- DELETE was never granted to authenticated and is intentionally not exposed.
drop policy if exists "users manage own answers" on public.duo_answers;
create policy "users add own answers" on public.duo_answers
for insert to authenticated
with check (public.duo_is_member(pair_id) and user_id = (select auth.uid()));
create policy "users update own answers" on public.duo_answers
for update to authenticated
using (public.duo_is_member(pair_id) and user_id = (select auth.uid()))
with check (public.duo_is_member(pair_id) and user_id = (select auth.uid()));

-- Moods: both partners can read; authenticated clients may insert only their
-- own mood. The app grants no UPDATE/DELETE privilege on this table.
drop policy if exists "users manage own moods" on public.duo_moods;
create policy "users add own moods" on public.duo_moods
for insert to authenticated
with check (public.duo_is_member(pair_id) and user_id = (select auth.uid()));

-- Preserve author ownership checks while avoiding per-row auth.uid() calls.
drop policy if exists "authors edit memories" on public.duo_memories;
create policy "authors edit memories" on public.duo_memories
for update to authenticated
using (public.duo_is_member(pair_id) and created_by = (select auth.uid()))
with check (public.duo_is_member(pair_id) and created_by = (select auth.uid()));

drop policy if exists "members add memories" on public.duo_memories;
create policy "members add memories" on public.duo_memories
for insert to authenticated
with check (public.duo_is_member(pair_id) and created_by = (select auth.uid()));

drop policy if exists "members send messages" on public.duo_messages;
create policy "members send messages" on public.duo_messages
for insert to authenticated
with check (public.duo_is_member(pair_id) and sender_id = (select auth.uid()));

drop policy if exists "sender edits own messages" on public.duo_messages;
create policy "sender edits own messages" on public.duo_messages
for update to authenticated
using (public.duo_is_member(pair_id) and sender_id = (select auth.uid()))
with check (public.duo_is_member(pair_id) and sender_id = (select auth.uid()));

drop policy if exists "creator creates pair" on public.duo_pairs;
create policy "creator creates pair" on public.duo_pairs
for insert to authenticated
with check (created_by = (select auth.uid()));

-- Storage ownership remains restricted to the authenticated user's own
-- folder, within a pair they belong to.
drop policy if exists "pair members upload own folder" on storage.objects;
create policy "pair members upload own folder" on storage.objects
for insert to authenticated
with check (
  bucket_id = 'duo-private'
  and public.duo_is_member(((storage.foldername(name))[1])::uuid)
  and (storage.foldername(name))[2] = (select auth.uid())::text
);

drop policy if exists "owners delete own media" on storage.objects;
create policy "owners delete own media" on storage.objects
for delete to authenticated
using (
  bucket_id = 'duo-private'
  and public.duo_is_member(((storage.foldername(name))[1])::uuid)
  and (storage.foldername(name))[2] = (select auth.uid())::text
);

drop policy if exists "owners update own media" on storage.objects;
create policy "owners update own media" on storage.objects
for update to authenticated
using (
  bucket_id = 'duo-private'
  and public.duo_is_member(((storage.foldername(name))[1])::uuid)
  and (storage.foldername(name))[2] = (select auth.uid())::text
)
with check (
  bucket_id = 'duo-private'
  and public.duo_is_member(((storage.foldername(name))[1])::uuid)
  and (storage.foldername(name))[2] = (select auth.uid())::text
);

-- Add indexes for foreign keys currently lacking a covering index.
create index if not exists duo_answers_user_id_idx on public.duo_answers(user_id);
create index if not exists duo_events_created_by_idx on public.duo_events(created_by);
create index if not exists duo_expenses_created_by_idx on public.duo_expenses(created_by);
create index if not exists duo_invites_created_by_idx on public.duo_invites(created_by);
create index if not exists duo_invites_pair_id_idx on public.duo_invites(pair_id);
create index if not exists duo_memories_created_by_idx on public.duo_memories(created_by);
create index if not exists duo_messages_sender_id_idx on public.duo_messages(sender_id);
create index if not exists duo_moods_pair_id_idx on public.duo_moods(pair_id);
create index if not exists duo_moods_user_id_idx on public.duo_moods(user_id);
create index if not exists duo_pairs_created_by_idx on public.duo_pairs(created_by);
create index if not exists duo_shopping_items_created_by_idx on public.duo_shopping_items(created_by);
create index if not exists duo_shopping_items_pair_id_idx on public.duo_shopping_items(pair_id);
create index if not exists duo_tasks_assigned_to_idx on public.duo_tasks(assigned_to);
create index if not exists duo_tasks_created_by_idx on public.duo_tasks(created_by);
create index if not exists duo_wishes_created_by_idx on public.duo_wishes(created_by);
create index if not exists duo_wishes_pair_id_idx on public.duo_wishes(pair_id);
