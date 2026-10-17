create table if not exists vehicle_containers (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references app_users(id),
  display_code varchar(16) not null,
  display_name text,
  profile_key text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create unique index if not exists uq_vehicle_container_user_code on vehicle_containers(user_id, display_code);

create table if not exists vehicle_modules (
  id uuid primary key default gen_random_uuid(),
  container_id uuid not null references vehicle_containers(id) on delete cascade,
  module_type varchar(16) not null,
  hardware_key varchar(128) not null,
  display_name text,
  model_code text,
  details jsonb not null default '{}',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create unique index if not exists uq_vehicle_module_container_hw on vehicle_modules(container_id, hardware_key);
create index if not exists idx_vehicle_module_hw on vehicle_modules(hardware_key);