-- Rollback-only integration fixture for duo_prepare_account_deletion.
-- Run only against a disposable/staging Supabase project as a privileged SQL
-- operator. Every fixture user and row is rolled back at the end.
begin;

do $$
declare
  user_a uuid := gen_random_uuid();
  user_b uuid := gen_random_uuid();
  user_c uuid := gen_random_uuid();
  pair_shared uuid := gen_random_uuid();
  pair_solo uuid := gen_random_uuid();
  result_pair uuid;
  retained boolean;
begin
  insert into auth.users(
    id, aud, role, email, encrypted_password, email_confirmed_at,
    raw_app_meta_data, raw_user_meta_data, created_at, updated_at
  ) values
    (user_a, 'authenticated', 'authenticated', user_a::text || '@example.invalid', '', now(), '{}'::jsonb, '{}'::jsonb, now(), now()),
    (user_b, 'authenticated', 'authenticated', user_b::text || '@example.invalid', '', now(), '{}'::jsonb, '{}'::jsonb, now(), now()),
    (user_c, 'authenticated', 'authenticated', user_c::text || '@example.invalid', '', now(), '{}'::jsonb, '{}'::jsonb, now(), now());

  insert into public.duo_pairs(id, name, created_by)
  values (pair_shared, 'test-shared', user_a);
  insert into public.duo_pair_members(pair_id, user_id, role)
  values (pair_shared, user_a, 'owner'), (pair_shared, user_b, 'member');

  insert into public.duo_messages(id, pair_id, sender_id, body)
  values (gen_random_uuid(), pair_shared, user_a, 'test message');
  insert into public.duo_memories(id, pair_id, created_by, title, note)
  values (gen_random_uuid(), pair_shared, user_a, 'test memory', '');
  insert into public.duo_tasks(id, pair_id, created_by, title)
  values (gen_random_uuid(), pair_shared, user_a, 'test task');
  insert into public.duo_events(id, pair_id, created_by, title, starts_at)
  values (gen_random_uuid(), pair_shared, user_a, 'test event', now());
  insert into public.duo_shopping_items(id, pair_id, created_by, title)
  values (gen_random_uuid(), pair_shared, user_a, 'test item');
  insert into public.duo_expenses(id, pair_id, created_by, title, amount_minor)
  values (gen_random_uuid(), pair_shared, user_a, 'test expense', 100);
  insert into public.duo_moods(id, pair_id, user_id, mood)
  values (gen_random_uuid(), pair_shared, user_a, 3);
  insert into public.duo_wishes(id, pair_id, created_by, title)
  values (gen_random_uuid(), pair_shared, user_a, 'test wish');
  insert into public.duo_answers(id, pair_id, user_id, question_key, answer)
  values (gen_random_uuid(), pair_shared, user_a, 'test', 'answer');
  insert into public.duo_invites(id, pair_id, code_hash, created_by, expires_at)
  values (
    gen_random_uuid(), pair_shared,
    encode(extensions.digest(gen_random_uuid()::text, 'sha256'), 'hex'),
    user_a, now() + interval '1 day'
  );

  select d.pair_id, d.retained_for_partner into result_pair, retained
  from public.duo_prepare_account_deletion(user_a) d;

  if result_pair <> pair_shared or retained is distinct from true then
    raise exception 'shared deletion result incorrect';
  end if;
  if (select created_by from public.duo_pairs where id = pair_shared) <> user_b then
    raise exception 'pair owner not transferred';
  end if;
  if (select role from public.duo_pair_members where pair_id = pair_shared and user_id = user_b) <> 'owner' then
    raise exception 'remaining member not promoted';
  end if;
  if exists (select 1 from public.duo_pair_members where pair_id = pair_shared and user_id = user_a) then
    raise exception 'departing membership remains';
  end if;
  if exists (select 1 from public.duo_messages where pair_id = pair_shared and sender_id is not null)
    or exists (select 1 from public.duo_memories where pair_id = pair_shared and created_by is not null)
    or exists (select 1 from public.duo_tasks where pair_id = pair_shared and created_by is not null)
    or exists (select 1 from public.duo_events where pair_id = pair_shared and created_by is not null)
    or exists (select 1 from public.duo_shopping_items where pair_id = pair_shared and created_by is not null)
    or exists (select 1 from public.duo_expenses where pair_id = pair_shared and created_by is not null)
    or exists (select 1 from public.duo_wishes where pair_id = pair_shared and created_by is not null)
    or exists (select 1 from public.duo_moods where pair_id = pair_shared and user_id is not null)
    or exists (select 1 from public.duo_answers where pair_id = pair_shared and user_id is not null) then
    raise exception 'author anonymization incomplete';
  end if;
  if exists (select 1 from public.duo_invites where pair_id = pair_shared and created_by = user_a) then
    raise exception 'departing invite remains';
  end if;

  insert into public.duo_pairs(id, name, created_by)
  values (pair_solo, 'test-solo', user_c);
  insert into public.duo_pair_members(pair_id, user_id, role)
  values (pair_solo, user_c, 'owner');
  insert into public.duo_messages(id, pair_id, sender_id, body)
  values (gen_random_uuid(), pair_solo, user_c, 'solo message');

  select d.pair_id, d.retained_for_partner into result_pair, retained
  from public.duo_prepare_account_deletion(user_c) d;

  if result_pair <> pair_solo or retained is distinct from false then
    raise exception 'final deletion result incorrect';
  end if;
  if exists (select 1 from public.duo_pairs where id = pair_solo) then
    raise exception 'final pair remains';
  end if;
  if not exists (
    select 1 from public.duo_storage_cleanup
    where requested_user_id = user_c and pair_id = pair_solo
  ) then
    raise exception 'durable Storage cleanup task missing';
  end if;
end;
$$;

rollback;
