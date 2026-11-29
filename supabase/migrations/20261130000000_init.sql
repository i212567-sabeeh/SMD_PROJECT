-- LeagueX database: tables, access rules, codes, notifications, image storage and live updates.
--
-- Run once on a new Supabase project: paste it into the SQL editor and press Run (or use the Supabase CLI).
-- Every table has row-level security. Signed-in users get exactly the access their policies allow; anonymous
-- users get none. Helpers live in the "private" schema, which the Data API doesn't expose.

create schema if not exists private;

-- =====================================================================================================================
-- Tables
-- =====================================================================================================================

-- One row per account, made automatically when the account is created.
create table public.profiles (
  id uuid primary key references auth.users (id) on delete cascade,
  full_name text not null default '' check (char_length(full_name) <= 80),
  positions text[] not null default '{}',
  province text check (char_length(province) <= 60),
  city text check (char_length(city) <= 60),
  photo_path text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

-- Contact details, kept apart because only the person, their captains and their organizers may read them.
create table public.profile_contacts (
  profile_id uuid primary key references public.profiles (id) on delete cascade,
  phone text check (char_length(phone) <= 30),
  email text check (char_length(email) <= 254),
  updated_at timestamptz not null default now()
);

-- A league or a knockout tournament, with its rules.
create table public.competitions (
  id uuid primary key default gen_random_uuid(),
  kind text not null default 'league' check (kind in ('league', 'tournament')),
  name text not null check (char_length(trim(name)) between 1 and 80),
  season text check (char_length(season) <= 40),
  province text check (char_length(province) <= 60),
  city text check (char_length(city) <= 60),
  venue text check (char_length(venue) <= 80),
  banner_path text,
  organizer_id uuid not null default auth.uid() references public.profiles (id) on delete cascade,
  home_and_away boolean not null default false,
  points_win int not null default 3,
  points_draw int not null default 1,
  points_loss int not null default 0,
  playoff_teams int not null default 0 check (playoff_teams in (0, 2, 4, 8)),
  half_minutes int not null default 20 check (half_minutes between 5 and 60),
  extra_time boolean not null default false,
  penalties boolean not null default true,
  third_place boolean not null default false,
  status text not null default 'open' check (status in ('open', 'running', 'finished')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  check (points_win > points_draw and points_draw >= points_loss and points_loss >= 0)
);

-- A competition's join code, which captains use to enter. Only its organizer can read it.
create table public.competition_codes (
  competition_id uuid primary key references public.competitions (id) on delete cascade,
  join_code text not null unique
);

-- A team is made once and enters any number of competitions.
create table public.teams (
  id uuid primary key default gen_random_uuid(),
  name text not null check (char_length(trim(name)) between 2 and 40),
  short_code text not null check (short_code ~ '^[A-Z0-9]{2,4}$'),
  color text not null default '#1F3FD1' check (color ~ '^#[0-9A-Fa-f]{6}$'),
  logo_path text,
  captain_id uuid not null default auth.uid() references public.profiles (id) on delete cascade,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

-- A team's invite code, which players use to join. Only its captain can read it.
create table public.team_codes (
  team_id uuid primary key references public.teams (id) on delete cascade,
  invite_code text not null unique
);

-- A squad: players who have joined (active) or been invited by the captain (invited).
create table public.team_members (
  team_id uuid not null references public.teams (id) on delete cascade,
  player_id uuid not null references public.profiles (id) on delete cascade,
  shirt_number int check (shirt_number between 0 and 99),
  position text check (char_length(position) <= 30),
  status text not null default 'invited' check (status in ('invited', 'active')),
  joined_at timestamptz not null default now(),
  primary key (team_id, player_id)
);

-- A team's entry into a competition. requested_by_captain is true when the captain asked with the join code; only
-- then can the organizer read the squad's contact details.
create table public.competition_teams (
  competition_id uuid not null references public.competitions (id) on delete cascade,
  team_id uuid not null references public.teams (id) on delete cascade,
  status text not null default 'pending' check (status in ('pending', 'approved', 'declined')),
  requested_by_captain boolean not null default false,
  requested_at timestamptz not null default now(),
  decided_at timestamptz,
  primary key (competition_id, team_id)
);

create table public.follows (
  user_id uuid not null default auth.uid() references public.profiles (id) on delete cascade,
  competition_id uuid not null references public.competitions (id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (user_id, competition_id)
);

-- A fixture. The clock is clock_seconds banked, plus the time since clock_running_since while it runs. The score is
-- kept by the database from the match's goal events.
create table public.matches (
  id uuid primary key default gen_random_uuid(),
  competition_id uuid not null references public.competitions (id) on delete cascade,
  round int not null check (round >= 1),
  home_team_id uuid references public.teams (id) on delete set null,
  away_team_id uuid references public.teams (id) on delete set null,
  kickoff_at timestamptz,
  venue text check (char_length(venue) <= 80),
  status text not null default 'scheduled' check (status in ('scheduled', 'live', 'finished')),
  period text not null default 'not_started' check (period in (
    'not_started', 'first_half', 'half_time', 'second_half', 'extra_first', 'extra_break', 'extra_second',
    'penalties', 'full_time')),
  clock_seconds int not null default 0 check (clock_seconds >= 0),
  clock_running_since timestamptz,
  home_score int not null default 0,
  away_score int not null default 0,
  home_pens int,
  away_pens int,
  reminder_sent_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index matches_competition on public.matches (competition_id, round);

create table public.match_lineups (
  match_id uuid not null references public.matches (id) on delete cascade,
  player_id uuid not null references public.profiles (id) on delete cascade,
  team_id uuid not null references public.teams (id) on delete cascade,
  primary key (match_id, player_id)
);

-- Goals, cards, substitutions, period marks and shoot-out kicks. The phone makes each id, so uploading an event
-- again is ignored, and recorded_at keeps the time it happened.
create table public.match_events (
  id uuid primary key,
  match_id uuid not null references public.matches (id) on delete cascade,
  kind text not null check (kind in ('goal', 'yellow', 'red', 'sub', 'period', 'pen_scored', 'pen_missed')),
  team_id uuid references public.teams (id) on delete set null,
  player_id uuid references public.profiles (id) on delete set null,
  assist_id uuid references public.profiles (id) on delete set null,
  player_on_id uuid references public.profiles (id) on delete set null,
  minute int not null default 0 check (minute >= 0),
  added_minute int not null default 0 check (added_minute >= 0),
  note text check (char_length(note) <= 120),
  recorded_at timestamptz not null default now(),
  created_by uuid not null default auth.uid(),
  created_at timestamptz not null default now()
);
create index match_events_match on public.match_events (match_id);

create table public.announcements (
  id uuid primary key default gen_random_uuid(),
  competition_id uuid not null references public.competitions (id) on delete cascade,
  title text not null check (char_length(trim(title)) between 1 and 120),
  body text not null check (char_length(trim(body)) between 1 and 4000),
  audience text not null default 'everyone' check (audience in ('everyone', 'captains')),
  send_push boolean not null default false,
  author_id uuid not null default auth.uid() references public.profiles (id) on delete cascade,
  created_at timestamptz not null default now()
);
create index announcements_competition on public.announcements (competition_id, created_at desc);

-- Each person's in-app notifications. Only the database writes them.
create table public.notifications (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles (id) on delete cascade,
  kind text not null check (kind in (
    'goal', 'result', 'schedule', 'announcement', 'reminder', 'entry_request', 'entry_decision', 'invite')),
  title text not null,
  body text not null,
  competition_id uuid references public.competitions (id) on delete cascade,
  match_id uuid references public.matches (id) on delete cascade,
  team_id uuid references public.teams (id) on delete cascade,
  announcement_id uuid references public.announcements (id) on delete cascade,
  read_at timestamptz,
  created_at timestamptz not null default now()
);
create index notifications_user on public.notifications (user_id, created_at desc);

-- Which alerts a person wants, in the app and as push notifications.
create table public.notification_prefs (
  user_id uuid primary key references public.profiles (id) on delete cascade,
  reminders boolean not null default true,
  scores boolean not null default true,
  schedule boolean not null default true,
  announcements boolean not null default true
);

-- =====================================================================================================================
-- Helpers used by the access rules (security definer, so they can look across tables without recursing)
-- =====================================================================================================================

create or replace function private.is_organizer(p_competition uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (select 1 from public.competitions c where c.id = p_competition and c.organizer_id = auth.uid());
$$;

create or replace function private.is_captain(p_team uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (select 1 from public.teams t where t.id = p_team and t.captain_id = auth.uid());
$$;

create or replace function private.organizes_match(p_match uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (
    select 1 from public.matches m join public.competitions c on c.id = m.competition_id
    where m.id = p_match and c.organizer_id = auth.uid());
$$;

-- True when the caller captains a team approved in the competition (captains-only announcements).
create or replace function private.is_approved_captain(p_competition uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (
    select 1 from public.competition_teams ct join public.teams t on t.id = ct.team_id
    where ct.competition_id = p_competition and ct.status = 'approved' and t.captain_id = auth.uid());
$$;

-- True when the caller captains a team the player is in.
create or replace function private.captains_player(p_player uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (
    select 1 from public.team_members m join public.teams t on t.id = m.team_id
    where m.player_id = p_player and t.captain_id = auth.uid());
$$;

-- True when the caller organizes a competition the player's team is approved in, after the captain asked to enter.
create or replace function private.organizes_player(p_player uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (
    select 1 from public.team_members m
      join public.competition_teams ct on ct.team_id = m.team_id
        and ct.status = 'approved' and ct.requested_by_captain
      join public.competitions c on c.id = ct.competition_id
    where m.player_id = p_player and m.status = 'active' and c.organizer_id = auth.uid());
$$;

-- A code from an alphabet without look-alike characters (no I, O, 0 or 1).
create or replace function private.random_code(p_length int) returns text
language sql volatile set search_path = '' as $$
  select string_agg(substr('ABCDEFGHJKLMNPQRSTUVWXYZ23456789', 1 + floor(random() * 32)::int, 1), '')
  from generate_series(1, p_length);
$$;

-- A code as people type it: no spaces, upper case.
create or replace function private.clean_code(p_code text) returns text
language sql immutable set search_path = '' as $$
  select upper(regexp_replace(coalesce(p_code, ''), '\s', '', 'g'));
$$;

-- "Sat 15 Nov, 7:00 pm", in Pakistan time.
create or replace function private.when_text(p_at timestamptz) returns text
language sql stable set search_path = '' as $$
  select to_char(p_at at time zone 'Asia/Karachi', 'Dy FMDD Mon, FMHH12:MI am');
$$;

-- Sends a push notification to a Firebase topic. The push migration replaces this with the real sender.
create or replace function private.push(p_topic text, p_title text, p_body text, p_data jsonb default '{}')
returns void language plpgsql security definer set search_path = '' as $$
begin
  -- No push sender yet.
end;
$$;

-- =====================================================================================================================
-- Triggers
-- =====================================================================================================================

create or replace function private.touch() returns trigger
language plpgsql set search_path = '' as $$
begin
  new.updated_at := now();
  return new;
end;
$$;

create trigger touch before update on public.profiles for each row execute function private.touch();
create trigger touch before update on public.profile_contacts for each row execute function private.touch();
create trigger touch before update on public.competitions for each row execute function private.touch();
create trigger touch before update on public.teams for each row execute function private.touch();
create trigger touch before update on public.matches for each row execute function private.touch();

-- A new account gets its profile (named from sign-up, or from the email), contact email and alert settings.
create or replace function private.on_new_user() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  insert into public.profiles (id, full_name)
  values (new.id, left(coalesce(nullif(trim(new.raw_user_meta_data ->> 'full_name'), ''), split_part(new.email, '@', 1)), 80))
  on conflict (id) do nothing;
  insert into public.profile_contacts (profile_id, email) values (new.id, new.email) on conflict (profile_id) do nothing;
  insert into public.notification_prefs (user_id) values (new.id) on conflict (user_id) do nothing;
  return new;
end;
$$;
create trigger on_auth_user_created after insert on auth.users
for each row execute function private.on_new_user();

-- A new competition gets a unique join code like IFL-7K2Q, and its organizer follows it.
create or replace function private.on_new_competition() returns trigger
language plpgsql security definer set search_path = '' as $$
declare
  prefix text;
  code text;
begin
  select upper(string_agg(left(w, 1), '')) into prefix
  from (
    select w from regexp_split_to_table(regexp_replace(new.name, '[^A-Za-z]+', ' ', 'g'), ' ') as w
    where w <> '' limit 3
  ) words;
  prefix := coalesce(nullif(prefix, ''), 'LX');
  loop
    code := prefix || '-' || private.random_code(4);
    exit when not exists (select 1 from public.competition_codes where join_code = code);
  end loop;
  insert into public.competition_codes (competition_id, join_code) values (new.id, code);
  insert into public.follows (user_id, competition_id) values (new.organizer_id, new.id) on conflict do nothing;
  return null;
end;
$$;
create trigger on_new_competition after insert on public.competitions
for each row execute function private.on_new_competition();

-- A new team gets a unique 6-character invite code, and its captain is in its squad.
create or replace function private.on_new_team() returns trigger
language plpgsql security definer set search_path = '' as $$
declare
  code text;
begin
  loop
    code := private.random_code(6);
    exit when not exists (select 1 from public.team_codes where invite_code = code);
  end loop;
  insert into public.team_codes (team_id, invite_code) values (new.id, code);
  insert into public.team_members (team_id, player_id, status) values (new.id, new.captain_id, 'active')
  on conflict (team_id, player_id) do nothing;
  return null;
end;
$$;
create trigger on_new_team after insert on public.teams
for each row execute function private.on_new_team();

-- The score always follows the match's goal events, and the shoot-out score its penalty kicks.
-- (Named a_… so it runs before the notification trigger below, which reports the new score.)
create or replace function private.recount_score() returns trigger
language plpgsql security definer set search_path = '' as $$
declare
  target uuid := coalesce(new.match_id, old.match_id);
  m public.matches;
begin
  select * into m from public.matches where id = target;
  if not found then return null; end if;
  update public.matches set
    home_score = (select count(*) from public.match_events e where e.match_id = target and e.kind = 'goal' and e.team_id = m.home_team_id),
    away_score = (select count(*) from public.match_events e where e.match_id = target and e.kind = 'goal' and e.team_id = m.away_team_id),
    home_pens = case when exists (select 1 from public.match_events e where e.match_id = target and e.kind in ('pen_scored', 'pen_missed'))
      then (select count(*) from public.match_events e where e.match_id = target and e.kind = 'pen_scored' and e.team_id = m.home_team_id)
      else m.home_pens end,
    away_pens = case when exists (select 1 from public.match_events e where e.match_id = target and e.kind in ('pen_scored', 'pen_missed'))
      then (select count(*) from public.match_events e where e.match_id = target and e.kind = 'pen_scored' and e.team_id = m.away_team_id)
      else m.away_pens end
  where id = target;
  return null;
end;
$$;
create trigger a_recount_score after insert or delete on public.match_events
for each row execute function private.recount_score();

-- Short "MAR 2–1 RAW" text for a match.
create or replace function private.score_text(p_match uuid) returns text
language sql stable security definer set search_path = '' as $$
  select coalesce(h.short_code, '?') || ' ' || m.home_score || '–' || m.away_score || ' ' || coalesce(a.short_code, '?')
  from public.matches m
    left join public.teams h on h.id = m.home_team_id
    left join public.teams a on a.id = m.away_team_id
  where m.id = p_match;
$$;

-- Tells a competition's followers who want [p_kind] alerts, in the app; the push goes to the competition's topic.
create or replace function private.tell_followers(
  p_competition uuid, p_kind text, p_pref text, p_title text, p_body text,
  p_match uuid default null, p_announcement uuid default null
) returns void language plpgsql security definer set search_path = '' as $$
begin
  insert into public.notifications (user_id, kind, title, body, competition_id, match_id, announcement_id)
  select f.user_id, p_kind, p_title, p_body, p_competition, p_match, p_announcement
  from public.follows f
    join public.notification_prefs p on p.user_id = f.user_id
  where f.competition_id = p_competition
    and case p_pref
      when 'scores' then p.scores
      when 'schedule' then p.schedule
      when 'announcements' then p.announcements
      when 'reminders' then p.reminders
      else true end;
  perform private.push(
    'c_' || p_competition || '_' || case p_pref when 'announcements' then 'news' else p_pref end,
    p_title, p_body,
    jsonb_build_object('kind', p_kind, 'competition_id', p_competition, 'match_id', p_match, 'announcement_id', p_announcement));
end;
$$;

-- Tells one person, in the app; their push carries only a generic text, so a listener learns nothing private.
create or replace function private.tell_user(
  p_user uuid, p_kind text, p_title text, p_body text,
  p_competition uuid default null, p_team uuid default null
) returns void language plpgsql security definer set search_path = '' as $$
begin
  insert into public.notifications (user_id, kind, title, body, competition_id, team_id)
  values (p_user, p_kind, p_title, p_body, p_competition, p_team);
  perform private.push('u_' || p_user, 'LeagueX', 'You have a new notification.', jsonb_build_object('kind', p_kind));
end;
$$;

-- A goal tells followers the new score.
create or replace function private.on_match_event() returns trigger
language plpgsql security definer set search_path = '' as $$
declare
  m public.matches;
  scorer text;
  team text;
begin
  if new.kind <> 'goal' then return null; end if;
  select * into m from public.matches where id = new.match_id;
  select full_name into scorer from public.profiles where id = new.player_id;
  select name into team from public.teams where id = new.team_id;
  perform private.tell_followers(
    m.competition_id, 'goal', 'scores', private.score_text(m.id),
    'Goal: ' || coalesce(scorer, 'A player') || ' scores for ' || coalesce(team, 'their team') || ', ' || new.minute || '''',
    m.id);
  return null;
end;
$$;
create trigger b_notify_event after insert on public.match_events
for each row execute function private.on_match_event();

-- Full time tells followers the result; a new kick-off time or venue tells them the match moved.
create or replace function private.on_match_change() returns trigger
language plpgsql security definer set search_path = '' as $$
declare
  teams text;
begin
  if new.status = 'finished' and old.status is distinct from 'finished' then
    perform private.tell_followers(new.competition_id, 'result', 'scores', 'Full time', private.score_text(new.id), new.id);
  elsif new.status = 'scheduled'
    and (new.kickoff_at is distinct from old.kickoff_at or new.venue is distinct from old.venue) then
    select coalesce(h.short_code, '?') || ' vs ' || coalesce(a.short_code, '?') into teams
    from public.teams h, public.teams a where h.id = new.home_team_id and a.id = new.away_team_id;
    perform private.tell_followers(
      new.competition_id, 'schedule', 'schedule', 'Match moved',
      coalesce(teams, 'A match') || ' is now ' || coalesce(private.when_text(new.kickoff_at), 'to be confirmed')
        || coalesce(' at ' || new.venue, ''),
      new.id);
  end if;
  return null;
end;
$$;
create trigger notify_match after update on public.matches
for each row execute function private.on_match_change();

-- An announcement tells followers, or only the competition's captains.
create or replace function private.on_announcement() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  if new.audience = 'everyone' then
    insert into public.notifications (user_id, kind, title, body, competition_id, announcement_id)
    select f.user_id, 'announcement', new.title, left(new.body, 140), new.competition_id, new.id
    from public.follows f join public.notification_prefs p on p.user_id = f.user_id
    where f.competition_id = new.competition_id and p.announcements and f.user_id <> new.author_id;
    if new.send_push then
      perform private.push('c_' || new.competition_id || '_news', new.title, left(new.body, 140),
        jsonb_build_object('kind', 'announcement', 'announcement_id', new.id, 'competition_id', new.competition_id));
    end if;
  else
    insert into public.notifications (user_id, kind, title, body, competition_id, announcement_id)
    select distinct t.captain_id, 'announcement', new.title, left(new.body, 140), new.competition_id, new.id
    from public.competition_teams ct join public.teams t on t.id = ct.team_id
    where ct.competition_id = new.competition_id and ct.status = 'approved' and t.captain_id <> new.author_id;
    if new.send_push then
      perform private.push('c_' || new.competition_id || '_captains', 'LeagueX', 'New announcement for captains.',
        jsonb_build_object('kind', 'announcement', 'announcement_id', new.id, 'competition_id', new.competition_id));
    end if;
  end if;
  return null;
end;
$$;
create trigger notify_announcement after insert on public.announcements
for each row execute function private.on_announcement();

-- Entry requests tell the organizer; decisions tell the captain, and an approved team's squad follows the
-- competition.
create or replace function private.on_entry() returns trigger
language plpgsql security definer set search_path = '' as $$
declare
  c public.competitions;
  t public.teams;
begin
  select * into c from public.competitions where id = new.competition_id;
  select * into t from public.teams where id = new.team_id;
  if new.status = 'pending' and (tg_op = 'INSERT' or old.status is distinct from 'pending') then
    if new.requested_by_captain then
      perform private.tell_user(c.organizer_id, 'entry_request', 'Team request',
        t.name || ' wants to join ' || c.name || '.', c.id, t.id);
    end if;
  elsif new.status in ('approved', 'declined') and (tg_op = 'INSERT' or old.status is distinct from new.status) then
    perform private.tell_user(t.captain_id, 'entry_decision',
      case new.status when 'approved' then 'Team approved' else 'Team declined' end,
      t.name || case new.status when 'approved' then ' is in ' else ' wasn''t accepted into ' end || c.name || '.',
      c.id, t.id);
    if new.status = 'approved' then
      insert into public.follows (user_id, competition_id)
      select m.player_id, c.id from public.team_members m where m.team_id = t.id and m.status = 'active'
      on conflict do nothing;
    end if;
  end if;
  return null;
end;
$$;
create trigger notify_entry after insert or update of status on public.competition_teams
for each row execute function private.on_entry();

-- An invite tells the player.
create or replace function private.on_member() returns trigger
language plpgsql security definer set search_path = '' as $$
declare
  t public.teams;
  captain text;
begin
  if new.status <> 'invited' then return null; end if;
  select * into t from public.teams where id = new.team_id;
  select full_name into captain from public.profiles where id = t.captain_id;
  perform private.tell_user(new.player_id, 'invite', 'Team invite',
    coalesce(captain, 'A captain') || ' invited you to join ' || t.name || '.', null, t.id);
  return null;
end;
$$;
create trigger notify_member after insert on public.team_members
for each row execute function private.on_member();

-- =====================================================================================================================
-- Functions the app calls
-- =====================================================================================================================

-- A captain enters their team with a join code. Asking again after a decline makes it pending again.
create or replace function public.request_entry(p_join_code text, p_team_id uuid) returns uuid
language plpgsql security definer set search_path = '' as $$
declare
  target uuid;
begin
  if not exists (select 1 from public.teams where id = p_team_id and captain_id = auth.uid()) then
    raise exception 'Only the team''s captain can enter it' using errcode = '42501';
  end if;
  select cc.competition_id into target
  from public.competition_codes cc join public.competitions c on c.id = cc.competition_id
  where cc.join_code = private.clean_code(p_join_code) and c.status = 'open';
  if target is null then
    raise exception 'No open competition has that join code' using errcode = 'P0002';
  end if;
  insert into public.competition_teams (competition_id, team_id, status, requested_by_captain)
  values (target, p_team_id, 'pending', true)
  on conflict (competition_id, team_id) do update set
    status = case when public.competition_teams.status = 'declined' then 'pending' else public.competition_teams.status end,
    requested_by_captain = true,
    requested_at = case when public.competition_teams.status = 'declined' then now() else public.competition_teams.requested_at end;
  return target;
end;
$$;

-- The team behind an invite code, so the player can see it before joining.
create or replace function public.team_by_invite(p_code text)
returns table (id uuid, name text, short_code text, color text, logo_path text, captain_name text, members int)
language sql stable security definer set search_path = '' as $$
  select t.id, t.name, t.short_code, t.color, t.logo_path, p.full_name,
    (select count(*)::int from public.team_members m where m.team_id = t.id and m.status = 'active')
  from public.team_codes c
    join public.teams t on t.id = c.team_id
    join public.profiles p on p.id = t.captain_id
  where c.invite_code = private.clean_code(p_code);
$$;

-- A player joins a team with its invite code. Joining twice is still one membership.
create or replace function public.join_team(p_code text) returns uuid
language plpgsql security definer set search_path = '' as $$
declare
  target uuid;
begin
  if auth.uid() is null then
    raise exception 'Not signed in' using errcode = '42501';
  end if;
  select team_id into target from public.team_codes where invite_code = private.clean_code(p_code);
  if target is null then
    raise exception 'No team has that invite code' using errcode = 'P0002';
  end if;
  insert into public.team_members (team_id, player_id, status) values (target, auth.uid(), 'active')
  on conflict (team_id, player_id) do update set status = 'active';
  insert into public.follows (user_id, competition_id)
  select auth.uid(), ct.competition_id from public.competition_teams ct
  where ct.team_id = target and ct.status = 'approved'
  on conflict do nothing;
  return target;
end;
$$;

-- A player accepts or declines an invite the captain sent.
create or replace function public.respond_invite(p_team_id uuid, p_accept boolean) returns void
language plpgsql security definer set search_path = '' as $$
begin
  if p_accept then
    update public.team_members set status = 'active', joined_at = now()
    where team_id = p_team_id and player_id = auth.uid() and status = 'invited';
    if not found then
      raise exception 'No invite to accept' using errcode = 'P0002';
    end if;
    insert into public.follows (user_id, competition_id)
    select auth.uid(), ct.competition_id from public.competition_teams ct
    where ct.team_id = p_team_id and ct.status = 'approved'
    on conflict do nothing;
  else
    delete from public.team_members where team_id = p_team_id and player_id = auth.uid() and status = 'invited';
  end if;
end;
$$;

-- =====================================================================================================================
-- Access rules
-- =====================================================================================================================

alter table public.profiles enable row level security;
alter table public.profile_contacts enable row level security;
alter table public.competitions enable row level security;
alter table public.competition_codes enable row level security;
alter table public.teams enable row level security;
alter table public.team_codes enable row level security;
alter table public.team_members enable row level security;
alter table public.competition_teams enable row level security;
alter table public.follows enable row level security;
alter table public.matches enable row level security;
alter table public.match_lineups enable row level security;
alter table public.match_events enable row level security;
alter table public.announcements enable row level security;
alter table public.notifications enable row level security;
alter table public.notification_prefs enable row level security;

create policy "signed-in users read profiles" on public.profiles for select to authenticated using (true);
create policy "you edit your profile" on public.profiles for update to authenticated
  using (id = (select auth.uid())) with check (id = (select auth.uid()));

create policy "contacts: you, your captains, your organizers" on public.profile_contacts for select to authenticated
  using (profile_id = (select auth.uid()) or private.captains_player(profile_id) or private.organizes_player(profile_id));
create policy "you add your contacts" on public.profile_contacts for insert to authenticated
  with check (profile_id = (select auth.uid()));
create policy "you edit your contacts" on public.profile_contacts for update to authenticated
  using (profile_id = (select auth.uid())) with check (profile_id = (select auth.uid()));

create policy "signed-in users read competitions" on public.competitions for select to authenticated using (true);
create policy "you organize what you create" on public.competitions for insert to authenticated
  with check (organizer_id = (select auth.uid()));
create policy "organizers edit their competitions" on public.competitions for update to authenticated
  using (organizer_id = (select auth.uid())) with check (organizer_id = (select auth.uid()));
create policy "organizers delete their competitions" on public.competitions for delete to authenticated
  using (organizer_id = (select auth.uid()));

create policy "organizers read their join codes" on public.competition_codes for select to authenticated
  using (private.is_organizer(competition_id));

create policy "signed-in users read teams" on public.teams for select to authenticated using (true);
create policy "you captain what you create" on public.teams for insert to authenticated
  with check (captain_id = (select auth.uid()));
create policy "captains edit their teams" on public.teams for update to authenticated
  using (captain_id = (select auth.uid())) with check (captain_id = (select auth.uid()));
create policy "captains delete their teams" on public.teams for delete to authenticated
  using (captain_id = (select auth.uid()));

create policy "captains read their invite codes" on public.team_codes for select to authenticated
  using (private.is_captain(team_id));

create policy "signed-in users read squads" on public.team_members for select to authenticated using (true);
create policy "captains invite players" on public.team_members for insert to authenticated
  with check (private.is_captain(team_id) and status = 'invited');
create policy "captains edit their squads" on public.team_members for update to authenticated
  using (private.is_captain(team_id)) with check (private.is_captain(team_id));
create policy "captains remove players, players leave" on public.team_members for delete to authenticated
  using (private.is_captain(team_id) or player_id = (select auth.uid()));

create policy "signed-in users read entries" on public.competition_teams for select to authenticated using (true);
create policy "organizers add teams" on public.competition_teams for insert to authenticated
  with check (private.is_organizer(competition_id) and not requested_by_captain);
create policy "organizers decide entries" on public.competition_teams for update to authenticated
  using (private.is_organizer(competition_id)) with check (private.is_organizer(competition_id));
create policy "organizers and captains withdraw entries" on public.competition_teams for delete to authenticated
  using (private.is_organizer(competition_id) or private.is_captain(team_id));

create policy "you read your follows" on public.follows for select to authenticated using (user_id = (select auth.uid()));
create policy "you follow" on public.follows for insert to authenticated with check (user_id = (select auth.uid()));
create policy "you unfollow" on public.follows for delete to authenticated using (user_id = (select auth.uid()));

create policy "signed-in users read matches" on public.matches for select to authenticated using (true);
create policy "organizers add matches" on public.matches for insert to authenticated
  with check (private.is_organizer(competition_id));
create policy "organizers edit matches" on public.matches for update to authenticated
  using (private.is_organizer(competition_id)) with check (private.is_organizer(competition_id));
create policy "organizers delete matches" on public.matches for delete to authenticated
  using (private.is_organizer(competition_id));

create policy "signed-in users read line-ups" on public.match_lineups for select to authenticated using (true);
create policy "organizers set line-ups" on public.match_lineups for insert to authenticated
  with check (private.organizes_match(match_id));
create policy "organizers change line-ups" on public.match_lineups for update to authenticated
  using (private.organizes_match(match_id)) with check (private.organizes_match(match_id));
create policy "organizers clear line-ups" on public.match_lineups for delete to authenticated
  using (private.organizes_match(match_id));

create policy "signed-in users read events" on public.match_events for select to authenticated using (true);
create policy "organizers record events" on public.match_events for insert to authenticated
  with check (private.organizes_match(match_id) and created_by = (select auth.uid()));
create policy "organizers remove events" on public.match_events for delete to authenticated
  using (private.organizes_match(match_id));

create policy "announcements for their audience" on public.announcements for select to authenticated
  using (audience = 'everyone' or private.is_organizer(competition_id) or private.is_approved_captain(competition_id));
create policy "organizers post announcements" on public.announcements for insert to authenticated
  with check (private.is_organizer(competition_id) and author_id = (select auth.uid()));
create policy "organizers delete announcements" on public.announcements for delete to authenticated
  using (private.is_organizer(competition_id));

create policy "you read your notifications" on public.notifications for select to authenticated
  using (user_id = (select auth.uid()));
create policy "you mark your notifications read" on public.notifications for update to authenticated
  using (user_id = (select auth.uid())) with check (user_id = (select auth.uid()));

create policy "you read your alert settings" on public.notification_prefs for select to authenticated
  using (user_id = (select auth.uid()));
create policy "you change your alert settings" on public.notification_prefs for update to authenticated
  using (user_id = (select auth.uid())) with check (user_id = (select auth.uid()));

-- Grants: signed-in users get exactly the verbs the policies above allow; anonymous users get nothing.
grant usage on schema public to authenticated;
grant select, update on public.profiles to authenticated;
grant select, insert, update on public.profile_contacts to authenticated;
grant select, insert, update, delete on public.competitions to authenticated;
grant select on public.competition_codes to authenticated;
grant select, insert, update, delete on public.teams to authenticated;
grant select on public.team_codes to authenticated;
grant select, insert, update, delete on public.team_members to authenticated;
grant select, insert, update, delete on public.competition_teams to authenticated;
grant select, insert, delete on public.follows to authenticated;
grant select, insert, update, delete on public.matches to authenticated;
grant select, insert, update, delete on public.match_lineups to authenticated;
grant select, insert, delete on public.match_events to authenticated;
grant select, insert, delete on public.announcements to authenticated;
grant select, update on public.notifications to authenticated;
grant select, update on public.notification_prefs to authenticated;

-- The access rules call the private helpers as the signed-in user, so they may use them (the Data API can't).
grant usage on schema private to authenticated;
revoke all on all functions in schema private from public, anon;
grant execute on function
  private.is_organizer(uuid), private.is_captain(uuid), private.organizes_match(uuid),
  private.is_approved_captain(uuid), private.captains_player(uuid), private.organizes_player(uuid)
to authenticated;

revoke all on function public.request_entry(text, uuid) from public, anon;
revoke all on function public.team_by_invite(text) from public, anon;
revoke all on function public.join_team(text) from public, anon;
revoke all on function public.respond_invite(uuid, boolean) from public, anon;
grant execute on function public.request_entry(text, uuid) to authenticated;
grant execute on function public.team_by_invite(text) to authenticated;
grant execute on function public.join_team(text) to authenticated;
grant execute on function public.respond_invite(uuid, boolean) to authenticated;

-- =====================================================================================================================
-- Image storage: photos, team logos and league banners. Anyone can GET them; you upload only into your own folder.
-- =====================================================================================================================

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values
  ('photos', 'photos', true, 5242880, array['image/jpeg', 'image/png', 'image/webp']),
  ('logos', 'logos', true, 5242880, array['image/jpeg', 'image/png', 'image/webp']),
  ('banners', 'banners', true, 5242880, array['image/jpeg', 'image/png', 'image/webp'])
on conflict (id) do update set
  public = excluded.public, file_size_limit = excluded.file_size_limit, allowed_mime_types = excluded.allowed_mime_types;

create policy "read your own uploads" on storage.objects for select to authenticated
  using (bucket_id in ('photos', 'logos', 'banners') and (storage.foldername(name))[1] = (select auth.uid())::text);
create policy "upload into your own folder" on storage.objects for insert to authenticated
  with check (bucket_id in ('photos', 'logos', 'banners') and (storage.foldername(name))[1] = (select auth.uid())::text);
create policy "replace your own uploads" on storage.objects for update to authenticated
  using (bucket_id in ('photos', 'logos', 'banners') and (storage.foldername(name))[1] = (select auth.uid())::text);
create policy "delete your own uploads" on storage.objects for delete to authenticated
  using (bucket_id in ('photos', 'logos', 'banners') and (storage.foldername(name))[1] = (select auth.uid())::text);

-- =====================================================================================================================
-- Live updates: open screens hear about match and event changes.
-- =====================================================================================================================

do $$
begin
  if not exists (select 1 from pg_publication_tables where pubname = 'supabase_realtime' and tablename = 'matches') then
    alter publication supabase_realtime add table public.matches;
  end if;
  if not exists (select 1 from pg_publication_tables where pubname = 'supabase_realtime' and tablename = 'match_events') then
    alter publication supabase_realtime add table public.match_events;
  end if;
end;
$$;

-- =====================================================================================================================
-- Accounts made before this ran get their profile, contacts and alert settings too.
-- =====================================================================================================================

insert into public.profiles (id, full_name)
select u.id, left(coalesce(nullif(trim(u.raw_user_meta_data ->> 'full_name'), ''), split_part(u.email, '@', 1)), 80)
from auth.users u
on conflict (id) do nothing;
insert into public.profile_contacts (profile_id, email) select u.id, u.email from auth.users u on conflict do nothing;
insert into public.notification_prefs (user_id) select u.id from auth.users u on conflict do nothing;
