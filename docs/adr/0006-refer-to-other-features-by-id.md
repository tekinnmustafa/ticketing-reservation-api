# 6. Refer to other features by id

## Context

`Reservation` belongs to an `Event` and a `User`. JPA could model that with `@ManyToOne`.

## Decision

- Packages follow features (`event`, `reservation`, `auth`), and entities refer to those of other features by id only. The database still guarantees the relation with foreign keys.
- A reservation needs the lock on its event, not the object. With an id, nothing is loaded by accident, and the boundary between the features stays visible.
- `event` must know the occupied seats before it reduces a capacity, but must not depend on `reservation`. It therefore defines the interface `SeatOccupancy`, which `reservation` implements.
- Flyway owns the schema, and Hibernate only validates it. Constraints that protect the data are written down in SQL and reviewed like code.

## Consequences

Queries across features need an explicit join. So far there is none.
