-- Issue #54: every start of the app is recorded, and a graceful shutdown marks its run stopped. A run left
-- unmarked ended without one: the process died (out of memory, killed) instead of being shut down.
create table app_runs (
    id          bigint      generated always as identity primary key,
    started_at  timestamptz not null,
    stopped_at  timestamptz,
    version     text,
    git_commit  text
);
