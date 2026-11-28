-- Issue #14: when nightly catch-up fetched a description for an older open India job (one that was already up
-- on its board's first check). The tagging queue and retention measure a description's age from this instead
-- of first_seen_at, so a job first seen weeks ago can still be tagged once caught up.
alter table postings add column catch_up_at timestamptz;
