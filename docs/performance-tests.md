# Performance tests

What happens when a popular sale opens? The [JMeter test plan](../performance/reservation-load-test.jmx) lets up to 150 users reserve at the same moment, while other visitors use the public search. Every event has 5,000 seats and gets 9,000 reservations of one seat each.

## Results

Each value is the median of three runs with PostgreSQL.

| Test | Users | Events | Connection pool | Seats sold per second | Median | P95 | P99 | Waiting for a connection | Search, median | Search, P95 |
|---|---|---|---|---|---|---|---|---|---|---|
| 1 | 50 | 1 | 10 | 2,040 | 20 ms | 52 ms | 75 ms | 44 | 12 ms | 38 ms |
| 2 | 100 | 1 | 10 | 2,360 | 31 ms | 98 ms | 145 ms | 95 | 23 ms | 99 ms |
| 3 | 150 | 1 | 10 | 2,380 | 52 ms | 141 ms | 196 ms | 145 | 33 ms | 119 ms |
| 4 | 100 | **10** | 10 | **6,340** | 13 ms | 38 ms | 56 ms | 92 | 7 ms | 31 ms |
| 5 | 100 | 1 | **40** | 2,090 | 41 ms | 90 ms | 136 ms | 64 | 17 ms | 57 ms |

- The times without a name belong to successful reservations. 95% of them were faster than the P95, 99% faster than the P99.
- *Waiting for a connection* is the highest number of requests that waited for a free database connection at the same time.
- Before the rush, the search took 1 ms or less.
- Repeated runs differed by up to 40% in the seats per second. Small differences between two rows mean nothing.

## What the numbers say

- **No seat is sold twice.** In all 15 runs, every event sold exactly 5,000 seats. The other 4,000 requests got a `409`, because the event was sold out. No request failed.
- **More users do not buy faster.** From 50 to 150 users, the seats per second hardly change. Only the waiting time grows, so 50 users are already more than one event can serve at once.
- **The row lock sets the limit for one event.** With ten events instead of one, nothing else changes, but 2.7 times as many seats are sold per second. Reservations for the same event have to run one after the other, while different events have different locks.
- **A larger connection pool does not sell faster.** With 40 connections, more reservations wait for the same lock, only now inside the database.
- **The search suffers, although it needs no lock.** Reservations that wait for the lock keep their database connections, so the search has to queue for one. The larger pool softens this but does not remove it.

This is the price of the [row lock](adr/0001-prevent-overselling-with-a-row-lock.md), and for this project it is a fair one. [Two prototypes](#what-would-help) show what could be done about it.

## With a lot of data

500,000 events, 1.1 million reservations and one million idempotency keys, again with PostgreSQL. One event has 100,000 reservations. Each time is the median of five requests without other load.

| Request | Time | What the database does |
|---|---|---|
| Search without a filter | 19 ms | Finds the 20 events in an index in less than 0.1 ms, then counts all 450,000 published ones for `totalItems` |
| Search for the events of one week | 5 ms | Uses the index on the start time |
| **Search for a text that matches one event** | **142 ms** | **Reads all 450,000 published events** |
| Reservations of one customer | 3 ms | Uses an index |
| Reserve a seat | 5 ms | Uses an index for every step |
| Reserve a seat of the event with 100,000 reservations | 9 ms | Adds up 75,000 rows, which takes 4 to 6 ms |
| Repeat a request with the same key | 2 ms | Finds the key through its unique constraint |

- **The text search is the slowest request here.** An ordinary index cannot find `%text%` in the middle of a title. In a trial, a trigram index (`pg_trgm`) reduced the query from 132 to 2.5 ms and needed 30 MB, next to a table of 66 MB. It is not included, because it only exists in PostgreSQL, while the migrations run unchanged on H2 as well.
- **The sum of the seats grows with the reservations of an event,** and the event is locked while it is calculated. The next section shows what that means for a rush.

## A very large event

Here, 100 clients keep reserving single seats, while three others use the public search. The database is the same large one. The events differ only in the number of active reservations they already have.

| Active reservations | Reservations per second | With a counter (prototype) |
|---|---|---|
| none | 2,230 | 2,960 |
| 10,000 | 990 | 2,500 |
| 50,000 | 410 | 2,860 |
| 100,000 | **230** | **2,960** |

- **The more an event has sold, the slower it sells.** With a few thousand reservations it still handles more than 1,000 per second. For a full stadium, the counter would make a clear difference.
- **It still does not oversell.** With about 100,000 active reservations and 50 seats left, 200 simultaneous requests sold exactly 50 seats, five times in a row.

### What would help

Neither of the two is part of the application. They were tried in a copy of it.

**A counter of occupied seats** makes the speed independent of the number of reservations. In return, cancelling and expiring would have to update it as well, and a mistake there would make it silently wrong. That is why the seats are [added up](adr/0001-prevent-overselling-with-a-row-lock.md) as long as that is fast enough. A special index with only the active reservations and their seats is no substitute: it made the largest event about a third faster, because the database still has to read all of them.

**A limit on parallel reservations** keeps some of the ten connections free for everybody else. A request waits for its turn before it takes a connection.

| Events on sale | No limit | At most 5 at once | At most 8 at once |
|---|---|---|---|
| 1 | 2,230 per second | 2,160 | 2,240 |
| 10 | 6,300 per second | 5,410 | 6,280 |
| 100 | 8,130 per second | 5,680 | 7,080 |
| Search, median | 8 to 26 ms | about 1 ms | about 1 ms |

With one event, the limit costs nothing, because its reservations wait for each other anyway. With many events, a limit that is too low leaves connections unused that could have done real work.

## Many logins at once

When a sale opens, many people also log in. BCrypt is slow on purpose: checking one password takes about 60 ms of computing time. Originally that happened inside the transaction, so ten logins were enough to occupy all ten database connections, and everybody else had to wait for one. Now the transaction only starts after the password has been checked.

| 60 users who keep logging in | Search, median | Search, P95 | Reservation, median | Logins per second | Waiting for a connection |
|---|---|---|---|---|---|
| Password checked inside the transaction | 328 ms | 331 ms | 589 ms | 181 | 50 |
| **Password checked before the transaction** | **2 ms** | **15 ms** | **3 ms** | **288** | **3** |

- Without any logins, the search took 1.4 ms and a reservation 2.5 ms.
- The rate limit does not prevent such a rush, because it counts every address separately.
- With fewer processors, the logins compete with everybody else for computing time. In a single run with two processors and 30 such users, the search took about 80 ms, compared with 770 ms before.

## How it was measured

| | |
|---|---|
| Computer | Apple M5 Pro, 18 cores, 24 GB, macOS 26.4. The application, the database and JMeter share it |
| Software | Java 21.0.12, PostgreSQL 18.7 with its default settings, JMeter 5.6.3 |
| Load | All users start at once, without a ramp-up. Each one sends the next request as soon as the last is answered |
| Settings | Rate limits raised, otherwise the defaults |
| Order | One warm-up run after every start, then the tests one after the other, repeated in three rounds |

- The percentiles include every request. The HTML report of JMeter only looks at the last 20,000 of each row, so it shows slightly higher times for test 4.
- The numbers for the very large event, the limit and the logins come from a small test client that is not part of this repository, so they cannot be compared directly with the first table. Each one is the median of three runs of three to six seconds, in alternating order and after a warm-up. The special index was only tried once, and with more memory for PostgreSQL. The run with two processors used H2 in a Docker container.
- All users who reserve share one customer account. That makes no difference here, because the lock belongs to the event. In the login test, everybody has their own.

## What these tests do not show

- **More data.** The largest database had about 1.5 million reservations and 500,000 events. What happens when the indexes no longer fit into memory was not tried.
- **Long-lasting load.** Every measurement took seconds, not hours.
- **A real network.** The clients, the application and the database share one computer, and all the load tests here use a single instance.
- **Real customers.** They arrive at different times and do not wait for each other.

The results show where the limits are, not what a production system would reach. Everything beyond that is an estimate and has to be measured again with a realistic load.

## Run it yourself

1. Start the application with a higher rate limit. Otherwise nearly all reservations are rejected with a `429`.

   ```bash
   APP_RATE_LIMIT_RESERVATION_REQUESTS=1000000 ./mvnw spring-boot:run
   ```

   That uses the in-memory H2, so the times differ from the ones above. With PostgreSQL in Docker:

   ```bash
   docker compose run --build --rm --service-ports -e APP_RATE_LIMIT_RESERVATION_REQUESTS=1000000 app
   ```

2. Download [Apache JMeter](https://jmeter.apache.org/download_jmeter.cgi) 5.6.3. The command `jmeter` is in its `bin` folder.
3. Run the plan twice from the project directory. The first run is the warm-up, because Java is slow until it has compiled the code that is used most.

   ```bash
   jmeter -n -t performance/reservation-load-test.jmx -Jusers=100 -Jevents=1 -l target/load-test.jtl -j target/jmeter.log -f -e -o target/load-test-report
   ```

4. Open `target/load-test-report/index.html`. The row `Reserve: 201` contains the seats sold and how long they took. The number of requests that waited for a connection is printed in the terminal.

For test 5, also set `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=40` when you start the application. If it does not run on port 8080, add `-Jport=8081` to the JMeter command.

JMeter counts every `4xx` as an error, but here a `409` only says that the event is sold out. The plan accepts `201` and `409` and lists them separately. Everything else is an error.

To read or change the plan, open it with `jmeter -t performance/reservation-load-test.jmx`. Do not measure there, because the interface needs computing time itself.
