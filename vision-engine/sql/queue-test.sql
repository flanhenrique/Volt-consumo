-- Run only against disposable PostgreSQL after queue-prototype.sql.
begin;
do $$
declare j vision_private.jobs%rowtype; token uuid; n integer;
begin
 insert into vision_private.jobs(organization_id,consumer_unit_id,photo_id,object_path,engine_version)
 values(gen_random_uuid(),gen_random_uuid(),gen_random_uuid(),'synthetic.png','tesseract-psm11-v2');
 select * into j from vision_private.claim_job();
 if j.id is null or j.attempts<>1 or j.status<>'processing' then raise exception 'claim failed'; end if;
 token:=j.lease_token;
 if exists(select 1 from vision_private.claim_job()) then raise exception 'duplicate claim'; end if;
 if vision_private.complete_job(j.id,gen_random_uuid(),'invalid') then raise exception 'wrong token accepted'; end if;
 if not vision_private.fail_job(j.id,token) then raise exception 'retry failed'; end if;
 if exists(select 1 from vision_private.claim_job()) then raise exception 'retry delay ignored'; end if;
 update vision_private.jobs set available_at=now() where id=j.id;
 select * into j from vision_private.claim_job();
 if j.attempts<>2 then raise exception 'attempt count'; end if;
 update vision_private.jobs set lease_until=clock_timestamp()+interval '100 milliseconds' where id=j.id;
 perform pg_sleep(0.2);
 if vision_private.complete_job(j.id,j.lease_token,'expired') then raise exception 'expired lease accepted inside transaction'; end if;
 if vision_private.fail_job(j.id,j.lease_token) then raise exception 'expired lease could reschedule inside transaction'; end if;
 select * into j from vision_private.claim_job();
 if j.attempts<>3 then raise exception 'expired lease not reclaimed'; end if;
 if vision_private.complete_job(j.id,token,'stale') then raise exception 'stale lease accepted'; end if;
 if not vision_private.complete_job(j.id,j.lease_token,'REVIEW_REQUIRED') then raise exception 'complete failed'; end if;
 select count(*) into n from vision_private.results where job_id=j.id;
 if n<>1 then raise exception 'audit count'; end if;
 insert into vision_private.jobs(organization_id,consumer_unit_id,photo_id,object_path,engine_version)
 values(gen_random_uuid(),gen_random_uuid(),gen_random_uuid(),'invalid.png','tesseract-psm11-v2');
 select * into j from vision_private.claim_job();
 if vision_private.complete_job(j.id,gen_random_uuid(),'REJECTED',true) then raise exception 'wrong token could reject'; end if;
 if not vision_private.complete_job(j.id,j.lease_token,'REJECTED',true) then raise exception 'rejection failed'; end if;
 if not exists(select 1 from vision_private.jobs where id=j.id and status='rejected' and attempts=1 and lease_token is null) then raise exception 'rejection state'; end if;
 if not exists(select 1 from vision_private.results where job_id=j.id and raw_ocr='REJECTED') then raise exception 'rejection audit missing'; end if;
 if exists(select 1 from vision_private.claim_job()) then raise exception 'terminal rejection was reclaimed'; end if;
 if has_schema_privilege('anon','vision_private','USAGE') or has_schema_privilege('authenticated','vision_private','USAGE') then raise exception 'schema exposed'; end if;
end $$;
rollback;
