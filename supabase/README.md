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

For an existing project, apply `20261130100000_publish_fixtures.sql` before testing fixture publication
with the updated app. This migration is independent of Firebase.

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

## Push notifications

The database sends its notifications to phones through Firebase Cloud Messaging. Until this is set up, the app still
works and shows every notification in the app; only the pushes are missing.

1. **Firebase:** create a project, add an Android app with the package `com.leaguex.app`, and put its
   `google-services.json` in `LeagueX/app/`. Git ignores it; the build adds Firebase only when it's there.
2. **Service account:** in Firebase, **Project settings → Service accounts → Generate new private key**. Keep the
   JSON file private.
3. **Edge Function:** in Supabase, **Edge Functions → Deploy a new function → Via editor**, name it `push`, paste
   `functions/push/index.ts`, and deploy. In its settings, turn **Verify JWT** off: the database calls it with a
   shared secret instead.
4. **Function secrets** (**Edge Functions → Secrets**):
   - `FIREBASE_SERVICE_ACCOUNT`: the whole service-account JSON.
   - `PUSH_SECRET`: a long random string.
5. **Database:** in the SQL editor, save the same two values in Vault. Don't commit this query:

   ```sql
   select vault.create_secret('https://<project>.supabase.co/functions/v1/push', 'push_url');
   select vault.create_secret('<the PUSH_SECRET value>', 'push_secret');
   ```

   Then run `migrations/20261130090000_push.sql`. It turns on `pg_net` and `pg_cron`, replaces the push stub with the
   real sender, and checks every 10 minutes for matches kicking off within the hour to remind followers.
6. **Check it:** send yourself a push. A wrong secret gets 401; the right one gets 200 and a message name.

   ```sh
   curl -i https://<project>.supabase.co/functions/v1/push \
     -H "Content-Type: application/json" -H "x-push-secret: <the PUSH_SECRET value>" \
     -d '{"topic":"u_<your user id>","title":"LeagueX","body":"Test push","data":{"kind":"invite"}}'
   ```

**Topics:** a competition's pushes go to `c_<id>_reminders`, `_scores`, `_schedule`, `_news` and `_captains`; a
person's own go to `u_<id>` and say only "You have a new notification", since anyone could listen to a topic. The app
subscribes to the topics for what you follow, filtered by your notification settings.

## What's here

**Tables:** profiles, contacts, competitions (with private join codes), teams (with private invite codes), squads, entries, follows, matches, line-ups, match events, announcements, notifications and alert settings.

**Access rules:** row-level security on every table. Signed-in users get only what their role allows, and anonymous users get nothing.

**Done by the database:**
- codes, profiles for new accounts, the score from goal events, and the notifications people get
- a new invite code when a player leaves or is removed from a squad, and a new reminder when a match is moved
  (`20261130100000_finish.sql`)
- the functions the app calls: `request_entry`, `team_by_invite`, `join_team` and `respond_invite`

**Image storage:** the `photos`, `logos` and `banners` buckets. Anyone can GET a picture; you upload only into your own folder.

**Live updates:** for matches and match events.

**Push:** `functions/push` (Firebase Cloud Messaging HTTP v1, signed with the service account) and the reminder job.
