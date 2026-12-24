-- Set by the organizer. Null means that one customer can take as many seats as are free.
alter table events add column max_seats_per_customer integer;
alter table events add constraint ck_events_max_seats_per_customer check (max_seats_per_customer > 0);
