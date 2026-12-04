-- A dedicated database role for the nightly ML job (.github/workflows/ml-nightly.yml).
-- It can read only what the jobs need and write only the ML tables, so a leaked ML secret can't change
-- anyone's money. Run once as the database owner (e.g. in the Neon SQL editor), after the API has applied
-- migration V15, with a strong password of your own in place of the placeholder:
--
--   psql "$DATABASE_URL" -v ml_password="'your-strong-password'" -f docs/ml-batch-role.sql
--
-- Then set the GitHub secrets ML_DATABASE_URL (jdbc:postgresql://<host>/<db>?sslmode=require),
-- ML_DATABASE_USERNAME=fintrack_ml and ML_DATABASE_PASSWORD.

create role fintrack_ml login password :ml_password;

grant usage on schema public to fintrack_ml;

-- Read: who, when (time zone), which accounts and limits, spending, income dates, categories, labels.
grant select on profile, account, daily_limit_rule, expense_detail, category to fintrack_ml;
grant select (id, user_id, type, business_date, reversal_of) on journal to fintrack_ml;
grant select (id, account_id, category_id, scope, business_date, label, source) on anomaly_alert to fintrack_ml;

-- Write: the ML tables, and new ML rows in anomaly_alert (never updates or deletes alerts).
grant select, insert, update, delete on ml_model, forecast_day, category_token_stats, category_prior to fintrack_ml;
grant select, insert, update on ml_run to fintrack_ml;
grant insert on anomaly_alert to fintrack_ml;
