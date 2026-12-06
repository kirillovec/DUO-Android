-- Rollback-only integration test for public invoker wrappers and private
-- SECURITY DEFINER implementations. Run only on a disposable/staging project.
begin;

insert into auth.users(
  id, aud, role, email, encrypted_password, email_confirmed_at,
  raw_app_meta_data, raw_user_meta_data, created_at, updated_at
) values
  ('eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee','authenticated','authenticated','rpc-a@example.invalid','',now(),'{}'::jsonb,'{}'::jsonb,now(),now()),
  ('ffffffff-ffff-4fff-8fff-ffffffffffff','authenticated','authenticated','rpc-b@example.invalid','',now(),'{}'::jsonb,'{}'::jsonb,now(),now());

set local role authenticated;

do $$
declare
  invite record;
  accepted_pair uuid;
begin
  perform set_config('request.jwt.claim.sub','eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee',true);

  if public.duo_is_member('dddddddd-dddd-4ddd-8ddd-dddddddddddd'::uuid) then
    raise exception 'non-member unexpectedly passed membership check';
  end if;

  select * into invite from public.duo_create_pair_invite();
  if invite.pair_id is null or invite.invite_code !~ '^[A-F0-9]{10}$' then
    raise exception 'public create-invite RPC returned invalid data';
  end if;

  perform set_config('request.jwt.claim.sub','ffffffff-ffff-4fff-8fff-ffffffffffff',true);
  accepted_pair := public.duo_accept_pair_invite(invite.invite_code);

  if accepted_pair is distinct from invite.pair_id then
    raise exception 'public accept-invite RPC returned the wrong pair';
  end if;
  if not public.duo_is_member(accepted_pair) then
    raise exception 'accepted member is not recognized by the membership helper';
  end if;
end;
$$;

reset role;

do $$
declare
  public_definers integer;
begin
  select count(*) into public_definers
  from pg_proc p
  join pg_namespace n on n.oid = p.pronamespace
  where n.nspname = 'public'
    and p.proname in ('duo_is_member','duo_create_pair_invite','duo_accept_pair_invite')
    and p.prosecdef;

  if public_definers <> 0 then
    raise exception 'public RPC wrappers still run as SECURITY DEFINER';
  end if;

  if not has_schema_privilege('authenticated','private','USAGE')
     or has_schema_privilege('anon','private','USAGE') then
    raise exception 'private schema grants are incorrect';
  end if;

  if not has_function_privilege('authenticated','private.duo_is_member(uuid)','EXECUTE')
     or not has_function_privilege('authenticated','private.duo_create_pair_invite()','EXECUTE')
     or not has_function_privilege('authenticated','private.duo_accept_pair_invite(text)','EXECUTE') then
    raise exception 'authenticated role cannot execute private implementation functions';
  end if;

  if has_function_privilege('anon','private.duo_is_member(uuid)','EXECUTE')
     or has_function_privilege('anon','private.duo_create_pair_invite()','EXECUTE')
     or has_function_privilege('anon','private.duo_accept_pair_invite(text)','EXECUTE') then
    raise exception 'anon role has execute access to private implementation functions';
  end if;
end;
$$;

rollback;
