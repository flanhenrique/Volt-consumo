-- HOMOLOGATION ONLY. Not a production migration.
-- No access to official readings, no public API grants.
begin;
create schema if not exists vision_private;
revoke all on schema vision_private from public, anon, authenticated;
create table vision_private.jobs (
 id uuid primary key default gen_random_uuid(),
 organization_id uuid not null,
 consumer_unit_id uuid not null,
 photo_id uuid not null,
 object_path text not null,
 engine_version text not null,
 status text not null default 'pending' check (status in ('pending','processing','review','rejected','failed')),
 attempts integer not null default 0 check (attempts between 0 and 3),
 available_at timestamptz not null default now(),
 lease_until timestamptz,
 lease_token uuid,
 created_at timestamptz not null default now(),
 unique(photo_id, engine_version)
);
alter table vision_private.jobs enable row level security;
create index vision_jobs_claim_idx on vision_private.jobs(status,available_at,lease_until);
create table vision_private.results (
 job_id uuid primary key references vision_private.jobs(id) on delete cascade,
 raw_ocr text not null check (octet_length(raw_ocr)<=32768),
 created_at timestamptz not null default now()
);
alter table vision_private.results enable row level security;
revoke all on all tables in schema vision_private from public, anon, authenticated;
-- Run as a dedicated worker with explicitly reviewed grants and policies.
create function vision_private.claim_job() returns setof vision_private.jobs
language plpgsql security invoker set search_path = '' as $$
begin
 update vision_private.jobs set status='failed',lease_until=null,lease_token=null
 where status='processing' and lease_until<=clock_timestamp() and attempts>=3;
 return query
 with candidate as (
  select id from vision_private.jobs
  where attempts<3 and ((status='pending' and available_at<=now()) or
   (status='processing' and lease_until<=clock_timestamp()))
  order by available_at,id for update skip locked limit 1
 )
 update vision_private.jobs j set status='processing', attempts=j.attempts+1,
 lease_until=clock_timestamp()+interval '5 minutes',lease_token=gen_random_uuid()
 from candidate c where j.id=c.id returning j.*;
end; $$;
create function vision_private.complete_job(p_id uuid,p_token uuid,p_raw text,p_rejected boolean default false) returns boolean
language plpgsql security invoker set search_path = '' as $$
begin
 update vision_private.jobs set status=case when p_rejected then 'rejected' else 'review' end,lease_until=null,lease_token=null
 where id=p_id and lease_token=p_token and status='processing' and lease_until>clock_timestamp();
 if not found then return false; end if;
 insert into vision_private.results(job_id,raw_ocr) values(p_id,p_raw);
 return true;
end; $$;
create function vision_private.fail_job(p_id uuid,p_token uuid) returns boolean
language plpgsql security invoker set search_path = '' as $$
begin
 update vision_private.jobs set status=case when attempts>=3 then 'failed' else 'pending' end,
 available_at=clock_timestamp()+interval '15 minutes',lease_until=null,lease_token=null
 where id=p_id and lease_token=p_token and status='processing' and lease_until>clock_timestamp();
 return found;
end; $$;
revoke all on all functions in schema vision_private from public, anon, authenticated;
commit;
