-- Rollback-only SQL test of private Storage object metadata RLS.
-- This does not upload bytes through the Storage HTTP API; it verifies the
-- database policy boundary only. Run only on a disposable/staging project.
begin;

insert into auth.users(
  id, aud, role, email, encrypted_password, email_confirmed_at,
  raw_app_meta_data, raw_user_meta_data, created_at, updated_at
) values
  ('11111111-1111-4111-8111-111111111111','authenticated','authenticated','storage-a@example.invalid','',now(),'{}'::jsonb,'{}'::jsonb,now(),now()),
  ('22222222-2222-4222-8222-222222222222','authenticated','authenticated','storage-b@example.invalid','',now(),'{}'::jsonb,'{}'::jsonb,now(),now()),
  ('33333333-3333-4333-8333-333333333333','authenticated','authenticated','storage-c@example.invalid','',now(),'{}'::jsonb,'{}'::jsonb,now(),now());

insert into public.duo_pairs(id,name,created_by)
values ('44444444-4444-4444-8444-444444444444','storage-rls-test','11111111-1111-4111-8111-111111111111');

insert into public.duo_pair_members(pair_id,user_id,role) values
  ('44444444-4444-4444-8444-444444444444','11111111-1111-4111-8111-111111111111','owner'),
  ('44444444-4444-4444-8444-444444444444','22222222-2222-4222-8222-222222222222','member');

set local role authenticated;

do $$
declare
  affected integer;
  object_name text := '44444444-4444-4444-8444-444444444444/11111111-1111-4111-8111-111111111111/test.jpg';
begin
  perform set_config('request.jwt.claim.sub','11111111-1111-4111-8111-111111111111',true);

  insert into storage.objects(bucket_id,name,owner,owner_id,metadata)
  values (
    'duo-private',
    object_name,
    '11111111-1111-4111-8111-111111111111',
    '11111111-1111-4111-8111-111111111111',
    '{"mimetype":"image/jpeg","size":1}'::jsonb
  );

  begin
    insert into storage.objects(bucket_id,name,owner,owner_id,metadata)
    values (
      'duo-private',
      '44444444-4444-4444-8444-444444444444/22222222-2222-4222-8222-222222222222/spoof.jpg',
      '11111111-1111-4111-8111-111111111111',
      '11111111-1111-4111-8111-111111111111',
      '{"mimetype":"image/jpeg","size":1}'::jsonb
    );
    raise exception 'RLS allowed upload into another member folder';
  exception when insufficient_privilege then
    null;
  end;

  perform set_config('request.jwt.claim.sub','22222222-2222-4222-8222-222222222222',true);

  if (select count(*) from storage.objects where bucket_id='duo-private' and name=object_name) <> 1 then
    raise exception 'paired member cannot read private media metadata';
  end if;

  update storage.objects set metadata='{"mimetype":"image/jpeg","size":2}'::jsonb
  where bucket_id='duo-private' and name=object_name;
  get diagnostics affected = row_count;
  if affected <> 0 then raise exception 'non-owner pair member updated another user media'; end if;

  -- Direct SQL DELETE is guarded by Storage's protect_delete trigger before
  -- RLS can be observed; deletion is tested through the Storage HTTP API separately.

  perform set_config('request.jwt.claim.sub','33333333-3333-4333-8333-333333333333',true);

  if (select count(*) from storage.objects where bucket_id='duo-private' and name=object_name) <> 0 then
    raise exception 'unrelated account can read pair private media metadata';
  end if;

  begin
    insert into storage.objects(bucket_id,name,owner,owner_id,metadata)
    values (
      'duo-private',
      '44444444-4444-4444-8444-444444444444/33333333-3333-4333-8333-333333333333/outsider.jpg',
      '33333333-3333-4333-8333-333333333333',
      '33333333-3333-4333-8333-333333333333',
      '{"mimetype":"image/jpeg","size":1}'::jsonb
    );
    raise exception 'RLS allowed unrelated account upload into pair folder';
  exception when insufficient_privilege then
    null;
  end;

  perform set_config('request.jwt.claim.sub','11111111-1111-4111-8111-111111111111',true);

  update storage.objects set metadata='{"mimetype":"image/jpeg","size":2}'::jsonb
  where bucket_id='duo-private' and name=object_name;
  get diagnostics affected = row_count;
  if affected <> 1 then raise exception 'owner cannot update own private media metadata'; end if;

  -- Storage installs a protect_delete trigger that intentionally rejects direct
  -- SQL deletes. Actual object deletion must go through the Storage HTTP API.
end;
$$;

rollback;
