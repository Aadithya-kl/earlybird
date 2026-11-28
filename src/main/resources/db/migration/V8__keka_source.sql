-- Issue #16: Keka careers portals as a fourth job source.
alter table boards drop constraint boards_source_check;
alter table boards add constraint boards_source_check check (source in ('greenhouse', 'lever', 'ashby', 'keka'));
alter table postings drop constraint postings_source_check;
alter table postings add constraint postings_source_check check (source in ('greenhouse', 'lever', 'ashby', 'keka'));
