# Where the cloud work stands

Parked on branch `sync-stage1`. `main` is the released app (v1.9) and is unchanged.

## Built and compiling
- `migrations/0001_init.sql`: profiles, tasks, lists, list_items, conversations, messages,
  budget_entries. Row level security on every table, owner defaults to `auth.uid()`, child rows
  carry the owner in their foreign keys, `updated_at` kept by a trigger, a profile row created
  for every new account. `cloud_eligible` travels with each message.
- Client: sign in, create account, sign out, refresh, pull, push and delete over plain HTTPS
  REST with the publishable key only. No secret key anywhere.
- Local data is filed per account (project ref plus user id). Tasks recorded before any account
  stay ownerless and only move in through an explicit "Move them in" button.
- One sync runs against one immutable context (project, key, session). Sessions are filed per
  project. Redirects are refused and the project host is validated by hostname.

## Verified by tests (120 unit tests, 0 failures)
Two accounts on one phone, mid-flight account and project switches, request pairing, address
validation, redirect refusal, session-per-project, plus the merge rules and the existing app.

## Not verified yet
- The SQL has never been executed anywhere. First run in the SQL Editor is the real check.
- No live round trip against a real project. That needs his Project URL and publishable key.

## Remaining steps to ship v1.10
1. Run `migrations/0001_init.sql` in his project's SQL Editor.
2. Put the Project URL and publishable key in Settings > Account and sync.
3. Create an account, confirm the email, sign in.
4. Add a task, check the row in the dashboard, delete it, check the tombstone.
5. Second device or a fresh install with the same account: the task appears.
6. Check a paused project reads as "the project is asleep", not a hang.
7. Bump `versionCode` to 20 and `versionName` to "1.10", write `release-notes/1.10.md`, build,
   push to `main`, confirm the release and its APK asset.

## Next stages after that
Lists and list items, then conversations and messages (carrying the cloud flag), then budget
entries and profile settings, then hardening: sync on reconnect, a visible sync state, sign-out
that keeps local data, and account deletion.
