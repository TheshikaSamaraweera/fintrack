-- Phase 2: run keys like '<income source id>:2026-11' (salary reminders) need more than 40 characters.
alter table job_run alter column run_key type varchar(100);
