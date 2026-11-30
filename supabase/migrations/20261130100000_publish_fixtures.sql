begin;

-- Serializing on the competition lets retries and concurrent publishes keep the first committed schedule.
create function public.publish_fixtures(p_competition_id uuid, p_matches jsonb) returns void
language plpgsql security invoker set search_path = '' as $$
declare
  competition_status text;
  inserted integer;
begin
  select status into competition_status
  from public.competitions
  where id = p_competition_id and organizer_id = (select auth.uid())
  for update;

  if not found then
    raise exception 'Only the organizer can publish fixtures' using errcode = '42501';
  end if;

  if exists (select 1 from public.matches where competition_id = p_competition_id) then
    -- Recover schedules published by older app versions before the status update succeeded.
    if competition_status = 'open' then
      update public.competitions set status = 'running' where id = p_competition_id;
    end if;
    return;
  end if;

  if competition_status <> 'open' or jsonb_typeof(p_matches) is distinct from 'array' then
    raise exception 'Fixtures cannot be published for this competition' using errcode = '22023';
  end if;

  if jsonb_array_length(p_matches) = 0 then
    raise exception 'At least one fixture is required' using errcode = '22023';
  end if;

  with approved_teams as (
    select team_id
    from public.competition_teams
    where competition_id = p_competition_id and status = 'approved'
  )
  insert into public.matches (competition_id, round, home_team_id, away_team_id, kickoff_at, venue)
  select distinct on (f.round, f.home_team_id, f.away_team_id)
    p_competition_id, f.round, f.home_team_id, f.away_team_id, f.kickoff_at, f.venue
  from jsonb_to_recordset(p_matches) as f (
    round integer, home_team_id uuid, away_team_id uuid, kickoff_at timestamptz, venue text
  )
  join approved_teams home on home.team_id = f.home_team_id
  join approved_teams away on away.team_id = f.away_team_id
  where f.home_team_id <> f.away_team_id;

  get diagnostics inserted = row_count;
  if inserted <> jsonb_array_length(p_matches) then
    raise exception 'Fixtures must be distinct and use two approved teams' using errcode = '22023';
  end if;

  update public.competitions set status = 'running' where id = p_competition_id;
end;
$$;

revoke all on function public.publish_fixtures(uuid, jsonb) from public, anon;
grant execute on function public.publish_fixtures(uuid, jsonb) to authenticated;

commit;
