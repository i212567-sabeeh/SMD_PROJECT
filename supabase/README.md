# LeagueX backend (Supabase)

Everything the app needs from Supabase is in this folder. Nothing in it is secret: the app's keys live in
`LeagueX/local.properties`, which Git ignores.

## Set up a project

1. Create a Supabase project:
   - **Data API:** on.
   - **Grant API access to new tables automatically:** off. The SQL grants access table by table.
   - **Enable RLS on new tables automatically:** on.
2. Run each file in `migrations/`, oldest first, in the SQL editor:
   1. Open **SQL Editor → New query**, paste the whole file and press **Run**.
   2. Each file runs as one transaction, so a failure changes nothing.
3. **Emails:** in **Authentication → Emails**:
   - **SMTP Settings:** connect an email account, so codes reach everyone and not only your Supabase team.
   - **Templates:** set "Confirm sign up" and "Reset password" to show the 6-digit code `{{ .Token }}`.
4. Put the project's URL and publishable key in `LeagueX/local.properties`:

   ```properties
   supabase.url=https://<project>.supabase.co
   supabase.key=sb_publishable_…
   ```

## Check the access rules

`tests/rules-check.mjs` signs in as three test accounts and checks, against the real project, what each one can and
can't do. It deletes everything it creates.

1. In **Authentication → Users → Add user**, create three users with **Auto Confirm User** ticked.
2. Put them in `tests/accounts.json`. Git ignores this file.

   ```json
   {
     "organizer": { "email": "…", "password": "…" },
     "captain": { "email": "…", "password": "…" },
     "player": { "email": "…", "password": "…" }
   }
   ```

3. From `LeagueX/`, run `node supabase/tests/rules-check.mjs`. Every line should say PASS.

## What's here

**Tables:** profiles, contacts, competitions (with private join codes), teams (with private invite codes), squads, entries, follows, matches, line-ups, match events, announcements, notifications and alert settings.

**Access rules:** row-level security on every table. Signed-in users get only what their role allows, and anonymous users get nothing.

**Done by the database:**
- codes, profiles for new accounts, the score from goal events, and the notifications people get
- the functions the app calls: `request_entry`, `team_by_invite`, `join_team` and `respond_invite`

**Image storage:** the `photos`, `logos` and `banners` buckets. Anyone can GET a picture; you upload only into your own folder.

**Live updates:** for matches and match events.
