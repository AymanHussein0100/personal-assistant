-- Personal Assistant: accounts and sync.
-- Every table is owned by one user and protected by row level security, so a signed-in
-- person can only ever read or write their own rows. There is no shared or public table.
-- Apply this whole file once, in the Supabase dashboard: SQL Editor > New query > Run.

create extension if not exists pgcrypto;

-- ---------------------------------------------------------------------------
-- profiles: one row per signed-in person
-- ---------------------------------------------------------------------------
create table if not exists public.profiles (
  id           uuid primary key references auth.users(id) on delete cascade,
  display_name text,
  language     text not null default 'system',
  created_at   timestamptz not null default now(),
  updated_at   timestamptz not null default now()
);

-- ---------------------------------------------------------------------------
-- tasks: the Tasks screen
-- ---------------------------------------------------------------------------
create table if not exists public.tasks (
  id          uuid primary key default gen_random_uuid(),
  user_id     uuid not null default auth.uid() references auth.users(id) on delete cascade,
  text        text not null,
  done        boolean not null default false,
  due_at      timestamptz,
  reminder_id bigint not null default 0,
  position    integer not null default 0,
  deleted     boolean not null default false,
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now()
);

-- ---------------------------------------------------------------------------
-- lists and list_items: the Lists screen
-- ---------------------------------------------------------------------------
create table if not exists public.lists (
  id         uuid primary key default gen_random_uuid(),
  user_id    uuid not null default auth.uid() references auth.users(id) on delete cascade,
  name       text not null,
  position   integer not null default 0,
  deleted    boolean not null default false,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.list_items (
  id         uuid primary key default gen_random_uuid(),
  user_id    uuid not null default auth.uid() references auth.users(id) on delete cascade,
  list_id    uuid not null,
  text       text not null,
  done       boolean not null default false,
  position   integer not null default 0,
  deleted    boolean not null default false,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

-- A child row may only point at a parent owned by the same person. The foreign key carries
-- the owner as well as the id, so the database refuses a row that points at somebody else's
-- list or conversation, whatever the policy on the child row says on its own.
alter table public.lists drop constraint if exists lists_id_owner_key;
alter table public.lists add constraint lists_id_owner_key unique (id, user_id);

alter table public.list_items drop constraint if exists list_items_list_owner_fkey;
alter table public.list_items
  add constraint list_items_list_owner_fkey
  foreign key (list_id, user_id) references public.lists (id, user_id) on delete cascade;

-- ---------------------------------------------------------------------------
-- conversations and messages: the chat
-- cloud_eligible says whether a message may be sent to Gemini. It travels with the
-- message so a local-only command can never become cloud-eligible by syncing.
-- ---------------------------------------------------------------------------
create table if not exists public.conversations (
  id         uuid primary key default gen_random_uuid(),
  user_id    uuid not null default auth.uid() references auth.users(id) on delete cascade,
  title      text,
  deleted    boolean not null default false,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.messages (
  id             uuid primary key default gen_random_uuid(),
  user_id        uuid not null default auth.uid() references auth.users(id) on delete cascade,
  conversation_id uuid not null,
  role           text not null check (role in ('user', 'agent')),
  body           text not null,
  cloud_eligible boolean not null default false,
  deleted        boolean not null default false,
  created_at     timestamptz not null default now(),
  updated_at     timestamptz not null default now()
);

alter table public.conversations drop constraint if exists conversations_id_owner_key;
alter table public.conversations add constraint conversations_id_owner_key unique (id, user_id);

alter table public.messages drop constraint if exists messages_conversation_owner_fkey;
alter table public.messages
  add constraint messages_conversation_owner_fkey
  foreign key (conversation_id, user_id) references public.conversations (id, user_id) on delete cascade;

comment on column public.messages.cloud_eligible is
  'Whether this message may be sent to Gemini. Set locally by the app and never changed by a sync.';

-- ---------------------------------------------------------------------------
-- budget_entries: the Budget screen
-- ---------------------------------------------------------------------------
create table if not exists public.budget_entries (
  id          uuid primary key default gen_random_uuid(),
  user_id     uuid not null default auth.uid() references auth.users(id) on delete cascade,
  amount      numeric(12, 2) not null check (amount >= 0),
  kind        text not null check (kind in ('income', 'expense')),
  category    text not null default 'other',
  note        text not null default '',
  happened_at timestamptz not null,
  deleted     boolean not null default false,
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now()
);

-- ---------------------------------------------------------------------------
-- keep updated_at honest, so sync can trust it
-- ---------------------------------------------------------------------------
create or replace function public.touch_updated_at()
returns trigger
language plpgsql
as $$
begin
  new.updated_at = now();
  return new;
end;
$$;

do $$
declare t text;
begin
  foreach t in array array['profiles','tasks','lists','list_items','conversations','messages','budget_entries']
  loop
    execute format('drop trigger if exists %I_touch on public.%I', t, t);
    execute format('create trigger %I_touch before update on public.%I for each row execute function public.touch_updated_at()', t, t);
  end loop;
end;
$$;

-- ---------------------------------------------------------------------------
-- a profile row for every new account
-- ---------------------------------------------------------------------------
create or replace function public.handle_new_user()
returns trigger
language plpgsql
security definer set search_path = public
as $$
begin
  insert into public.profiles (id) values (new.id) on conflict (id) do nothing;
  return new;
end;
$$;

drop trigger if exists on_auth_user_created on auth.users;
create trigger on_auth_user_created
  after insert on auth.users
  for each row execute function public.handle_new_user();

-- ---------------------------------------------------------------------------
-- row level security: the only thing standing between two accounts
-- ---------------------------------------------------------------------------
alter table public.profiles       enable row level security;
alter table public.tasks          enable row level security;
alter table public.lists          enable row level security;
alter table public.list_items     enable row level security;
alter table public.conversations  enable row level security;
alter table public.messages       enable row level security;
alter table public.budget_entries enable row level security;

-- profiles: the row is the user
drop policy if exists profiles_select on public.profiles;
create policy profiles_select on public.profiles for select using (auth.uid() = id);
drop policy if exists profiles_insert on public.profiles;
create policy profiles_insert on public.profiles for insert with check (auth.uid() = id);
drop policy if exists profiles_update on public.profiles;
create policy profiles_update on public.profiles for update using (auth.uid() = id) with check (auth.uid() = id);
drop policy if exists profiles_delete on public.profiles;
create policy profiles_delete on public.profiles for delete using (auth.uid() = id);

-- every other table: the row carries its owner
do $$
declare t text;
begin
  foreach t in array array['tasks','lists','list_items','conversations','messages','budget_entries']
  loop
    execute format('drop policy if exists %I_select on public.%I', t, t);
    execute format('create policy %I_select on public.%I for select using (auth.uid() = user_id)', t, t);
    execute format('drop policy if exists %I_insert on public.%I', t, t);
    execute format('create policy %I_insert on public.%I for insert with check (auth.uid() = user_id)', t, t);
    execute format('drop policy if exists %I_update on public.%I', t, t);
    execute format('create policy %I_update on public.%I for update using (auth.uid() = user_id) with check (auth.uid() = user_id)', t, t);
    execute format('drop policy if exists %I_delete on public.%I', t, t);
    execute format('create policy %I_delete on public.%I for delete using (auth.uid() = user_id)', t, t);
    execute format('create index if not exists %I_user_updated_idx on public.%I (user_id, updated_at desc)', t, t);
  end loop;
end;
$$;

create index if not exists list_items_list_idx on public.list_items (list_id);
create index if not exists messages_conversation_idx on public.messages (conversation_id, created_at);
