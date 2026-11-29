-- LeagueX push: the notifications the database writes also go to phones, through the `push` Edge Function, and
-- followers get a reminder within the hour before kick-off.
--
-- Before running this file (see ../README.md, "Push notifications"):
--   1. deploy functions/push with Verify JWT off, and give it the secrets FIREBASE_SERVICE_ACCOUNT and PUSH_SECRET;
--   2. save the function's address and the same secret in Vault, in a separate query that isn't committed:
--        select vault.create_secret('https://<project>.supabase.co/functions/v1/push', 'push_url');
--        select vault.create_secret('<the PUSH_SECRET value>', 'push_secret');
-- Until both Vault secrets exist, pushes are skipped and everything else works.

create extension if not exists pg_net with schema extensions;
create extension if not exists pg_cron;

-- Sends one push, without waiting for it. A missing setting or a failed call never undoes the change that caused it.
create or replace function private.push(p_topic text, p_title text, p_body text, p_data jsonb default '{}')
returns void language plpgsql security definer set search_path = '' as $$
declare
  v_url text;
  v_secret text;
begin
  select decrypted_secret into v_url from vault.decrypted_secrets where name = 'push_url';
  select decrypted_secret into v_secret from vault.decrypted_secrets where name = 'push_secret';
  if v_url is null or v_secret is null then
    return;
  end if;
  perform net.http_post(
    url := v_url,
    body := jsonb_build_object('topic', p_topic, 'title', p_title, 'body', coalesce(p_body, ''), 'data', coalesce(p_data, '{}'::jsonb)),
    headers := jsonb_build_object('Content-Type', 'application/json', 'x-push-secret', v_secret),
    timeout_milliseconds := 5000
  );
exception when others then
  raise warning 'push to % failed: %', p_topic, sqlerrm;
end;
$$;

revoke all on function private.push(text, text, text, jsonb) from public, anon, authenticated;

-- Reminds each competition's followers (who want reminders) of matches kicking off within the hour, once a match.
create or replace function private.send_reminders() returns void
language plpgsql security definer set search_path = '' as $$
declare
  m record;
begin
  for m in
    select x.id, x.competition_id, x.kickoff_at, x.venue,
           coalesce(h.short_code, '?') || ' vs ' || coalesce(a.short_code, '?') as teams
    from public.matches x
      left join public.teams h on h.id = x.home_team_id
      left join public.teams a on a.id = x.away_team_id
    where x.status = 'scheduled'
      and x.reminder_sent_at is null
      and x.home_team_id is not null and x.away_team_id is not null
      and x.kickoff_at between now() and now() + interval '60 minutes'
    for update of x skip locked
  loop
    perform private.tell_followers(
      m.competition_id, 'reminder', 'reminders', 'Kick-off within the hour',
      m.teams || ', ' || private.when_text(m.kickoff_at) || coalesce(', ' || m.venue, ''),
      m.id
    );
    update public.matches set reminder_sent_at = now() where id = m.id;
  end loop;
end;
$$;

revoke all on function private.send_reminders() from public, anon, authenticated;

-- Every 10 minutes. Running this file again replaces the job instead of adding a second one.
select cron.unschedule(jobid) from cron.job where jobname = 'leaguex-reminders';
select cron.schedule('leaguex-reminders', '*/10 * * * *', 'select private.send_reminders()');
