# Cloud accounts and sync

The app works signed out, on the phone, exactly as before. Signing in adds sync.

## Apply the schema (once)

1. Open the project in the Supabase dashboard.
2. SQL Editor > New query.
3. Paste all of `migrations/0001_init.sql` and press Run. It should finish without errors.

The file creates the tables, keeps `updated_at` correct, makes a profile row for every new
account, and turns on row level security on every table. A signed-in person can only read and
write rows where `user_id = auth.uid()`.

## What must never happen

- No service-role or secret key in the app, the repo or the build. The app only ever uses the
  publishable key plus the signed-in user's own token.
- No passwords stored on the phone. The session token is kept in encrypted storage, and the
  password is used once at sign-in and then dropped.

## Free plan

500 MB database, 5 GB egress a month, 50,000 signed-in users, two projects. A free project
pauses after a week with almost no activity; the dashboard resumes it with the data intact.

## Two accounts on one phone

The phone keeps each account's data under its own key: the project ref plus the user id. So
signing out and signing in as somebody else shows that person their own tasks, never the last
person's, and a sync only ever reads, sends and files under the account it started on.

Tasks recorded before there was any account stay in the phone's own, ownerless list. They are
never adopted by whichever account signs in next; Settings shows how many there are and a
button to move them into the account, and nothing moves until that button is pressed.

## One pinned context per sync

Every request is built from a single immutable context that holds the project address, the
publishable key and the signed-in session together, taken when the work started. Nothing reads
the current project or session for a request, so a project switch or a sign-out mid-flight
cannot send one project's rows to another project or with another person's token. Redirects are
not followed, so a 30x cannot carry the token to a different host.

## One session per project

Sessions are filed by the project they were obtained from. A saved session is only ever used
with its own project, so pasting a different project's URL leaves the phone signed out there
until he signs in on that project. A project is never paired with another project's token, and
signing out of one project does not sign out of another.
