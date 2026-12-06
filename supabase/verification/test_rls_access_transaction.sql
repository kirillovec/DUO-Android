-- Rollback-only RLS behavior test for the shared DUO model.
-- Run only against a disposable/staging project with a privileged SQL role.
-- Fixed fixture UUIDs are safe because the transaction is always rolled back.
begin;

insert into auth.users(
  id, aud, role, email, encrypted_password, email_confirmed_at,
  raw_app_meta_data, raw_user_meta_data, created_at, updated_at
) values
  ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','authenticated','authenticated','rls-a@example.invalid','',now(),'{}'::jsonb,'{}'::jsonb,now(),now()),
  ('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb','authenticated','authenticated','rls-b@example.invalid','',now(),'{}'::jsonb,'{}'::jsonb,now(),now()),
  ('cccccccc-cccc-4ccc-8ccc-cccccccccccc','authenticated','authenticated','rls-c@example.invalid','',now(),'{}'::jsonb,'{}'::jsonb,now(),now());

insert into public.duo_pairs(id,name,created_by)
values ('dddddddd-dddd-4ddd-8ddd-dddddddddddd','rls-test','aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa');

insert into public.duo_pair_members(pair_id,user_id,role) values
  ('dddddddd-dddd-4ddd-8ddd-dddddddddddd','aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','owner'),
  ('dddddddd-dddd-4ddd-8ddd-dddddddddddd','bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb','member');

insert into public.duo_answers(pair_id,user_id,question_key,answer) values
  ('dddddddd-dddd-4ddd-8ddd-dddddddddddd','aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','a','A answer'),
  ('dddddddd-dddd-4ddd-8ddd-dddddddddddd','bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb','b','B answer');

insert into public.duo_tasks(pair_id,created_by,title)
values ('dddddddd-dddd-4ddd-8ddd-dddddddddddd','bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb','B task');

set local role authenticated;
select set_config('request.jwt.claim.sub','aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',true);

do $$
declare
  affected integer;
begin
  if (select count(*) from public.duo_answers where pair_id='dddddddd-dddd-4ddd-8ddd-dddddddddddd') <> 2 then
    raise exception 'pair member cannot read shared answers';
  end if;

  insert into public.duo_answers(pair_id,user_id,question_key,answer)
  values ('dddddddd-dddd-4ddd-8ddd-dddddddddddd','aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','a2','A second answer');

  begin
    insert into public.duo_answers(pair_id,user_id,question_key,answer)
    values ('dddddddd-dddd-4ddd-8ddd-dddddddddddd','bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb','spoof','spoofed answer');
    raise exception 'RLS allowed inserting an answer for the other partner';
  exception when insufficient_privilege then
    null;
  end;

  update public.duo_answers set answer='A edited'
  where pair_id='dddddddd-dddd-4ddd-8ddd-dddddddddddd'
    and user_id='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa' and question_key='a';
  get diagnostics affected = row_count;
  if affected <> 1 then raise exception 'owner could not update own answer'; end if;

  update public.duo_answers set answer='tampered'
  where pair_id='dddddddd-dddd-4ddd-8ddd-dddddddddddd'
    and user_id='bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb';
  get diagnostics affected = row_count;
  if affected <> 0 then raise exception 'RLS allowed updating the other partner answer'; end if;

  insert into public.duo_moods(pair_id,user_id,mood)
  values ('dddddddd-dddd-4ddd-8ddd-dddddddddddd','aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',4);

  begin
    insert into public.duo_moods(pair_id,user_id,mood)
    values ('dddddddd-dddd-4ddd-8ddd-dddddddddddd','bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb',5);
    raise exception 'RLS allowed inserting a mood for the other partner';
  exception when insufficient_privilege then
    null;
  end;

  -- Both partners can update shared tasks, regardless of original creator.
  update public.duo_tasks set title='A edited shared task'
  where pair_id='dddddddd-dddd-4ddd-8ddd-dddddddddddd';
  get diagnostics affected = row_count;
  if affected <> 1 then raise exception 'pair member could not update shared task'; end if;
end;
$$;

select set_config('request.jwt.claim.sub','cccccccc-cccc-4ccc-8ccc-cccccccccccc',true);

do $$
declare
  affected integer;
begin
  if (select count(*) from public.duo_tasks where pair_id='dddddddd-dddd-4ddd-8ddd-dddddddddddd') <> 0 then
    raise exception 'non-member can read pair tasks';
  end if;

  begin
    insert into public.duo_tasks(pair_id,created_by,title)
    values ('dddddddd-dddd-4ddd-8ddd-dddddddddddd','cccccccc-cccc-4ccc-8ccc-cccccccccccc','outsider task');
    raise exception 'RLS allowed non-member task insert';
  exception when insufficient_privilege then
    null;
  end;
end;
$$;

rollback;
