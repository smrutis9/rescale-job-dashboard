# Rescale job dashboard

## Quick start

Use Docker with Compose v2, Make and Bash. Run these commands from the
repository root. The first build downloads images, Maven dependencies and
npm packages. The main workflow needs no host Java, Node, LLM or API key.

```bash
make test
make build
make up
make seed
```

Open the [dashboard](http://localhost:3000). The [REST summary](http://localhost:8080/api/jobs/summary)
shows the same dataset. For agents, connect to `http://localhost:8081/mcp`
using the [Codex configuration](#connect-codex-in-vs-code), then
[install the skill](#install-in-codex). The MCP endpoint requires a bearer
token and an MCP client. All published ports bind to IPv4 loopback.

| Command | Effect |
| --- | --- |
| `make build` | Build backend, frontend and MCP images |
| `make up` | Build and start PostgreSQL, backend, dashboard and MCP server in the background |
| `make seed` | After startup, add missing samples to the current database |
| `make reset-samples` | Delete only marked samples and their histories from the running database |
| `make test` | Build and run JUnit in an isolated Compose project with fresh PostgreSQL |
| `make stop` | Stop the development containers |
| `make clean` | Remove development containers and network, retaining the database volume |

The backend listens on http://127.0.0.1:8080.
Compose waits for PostgreSQL to accept TCP connections. The backend may still
be starting when Make returns. Look for `Started JobsApplication` and check
the migration history with these commands.

```sh
docker compose logs backend
docker compose exec db psql -U jobs -c 'SELECT version, script, success FROM flyway_schema_history'
docker compose exec db psql -U jobs -c '\d jobs' -c '\d job_statuses'
```

## Sample data

Run `make up` first. `make seed` waits up to 60 seconds for Flyway V2 and
uses psql inside the database container. On a fresh database, expect 24
jobs with 57 status rows. Filter the dashboard by `[Sample]`. There are
4 pending, 5 running, 10 completed and 5 failed jobs. Some failures went
directly from PENDING to FAILED. Others reached RUNNING first.

Names can repeat. V2 adds an optional `jobs.sample_key` and a unique index
only for non-null keys. Application-created jobs leave this field null.
The loader runs in one transaction and skips existing keys, including any
samples you updated. A repeated seed restores missing samples and leaves
existing timestamps intact. Identity sequences can have gaps.

To regenerate relative times, run `make reset-samples` followed by `make seed`.
Reset permanently removes marked jobs, including edits to those samples.
The existing foreign key cascades to their histories. A user job with the
same display name is preserved. Neither command clears the volume.
Run against a disposable project for repeatable evaluation. Stop any stack
using the same ports first and use the same project name for all commands.

```bash
export COMPOSE_PROJECT_NAME=rescale-review
make up
make seed
make seed  # expect zero additions on this run
make clean # keeps this project's volume
unset COMPOSE_PROJECT_NAME
```

## Dashboard

Run `make up` and open [localhost:3000](http://localhost:3000). If Spring is
still starting, use Retry once it is ready. Check the same proxy route the
browser uses with `curl 'http://localhost:3000/api/jobs?limit=1'`.

Create a job with a name of up to 255 characters. Select a pending or running
status badge to change it. Terminal badges are read-only. The clock button
shows the latest 25 events in chronological order. Times use the browser's
local zone. The trash button asks before deleting the job and its history.

- `frontend/src/api.ts` defines DTOs and handles relative fetch requests,
  Problem Details errors and empty DELETE responses.
- `main.tsx` renders one page of 10 jobs and retains prior cursors for Previous.
  Name search waits 300 ms after typing. Changing filters or order
  resets pagination and aborts stale reads. An empty later page returns to
  page one. Pages are live and the API provides no total count.
- `Dialog.tsx` uses native modal dialogs and disables writes during submission.
  Successful writes reload the list. Creation returns to page one while
  preserving filters and order, so a new job may be outside the view.
  A 409 displays the conflict and reloads the current data.
- Combine name search, current status and either or both creation dates.
  Dates include the selected calendar days in your local time zone.
  Sort all matching jobs by ID, name, creation time or current status in
  either direction. The reset button clears filters while keeping the order.
- Node builds the static files with TypeScript and Vite. Nginx serves them
  and forwards /api/ to backend:8080 over the Compose network. Database
  settings stay on the server. The existing pgdata volume is reused.

For optional local development with Node 22, start the stack, then run
`cd frontend && npm ci && npm run dev`. Open the URL printed by Vite.
Its development proxy targets the backend on port 8080. Run `npm run build`
in that directory to check types and bundle. The root `make test` runs the
isolated backend and MCP tests. Browser checks are separate.

## Jobs API

Run `make up` and wait for the startup message. Both forms of each path
(with and without a trailing slash) work. Send JSON for writes.

| Method | Path | Result |
| --- | --- | --- |
| GET | /api/jobs | 200 with items and nextCursor |
| GET | /api/jobs/summary?hours=24 | 200 with current counts and recent transitions |
| GET | /api/jobs/{id} | 200 with the job and its latest status |
| GET | /api/jobs/{id}/history | 200 with newest events first, each containing id, status and timestamp |
| POST | /api/jobs | 201 with the job and a Location header |
| PATCH | /api/jobs/{id} | 200 with the updated job |
| DELETE | /api/jobs/{id} | 204 with no body |

```sh
jobs=http://127.0.0.1:8080/api/jobs
curl -i -H 'Content-Type: application/json' -d '{"name":"Flow simulation"}' "$jobs"
# Replace 1 with the ID returned by POST.
id=1
curl "$jobs/$id"
curl -X PATCH -H 'Content-Type: application/json' -d '{"status":"RUNNING"}' "$jobs/$id"
curl "$jobs?status=RUNNING&search=flow&sort=desc&limit=10"
curl "$jobs/$id/history?limit=5"
curl -i -X DELETE "$jobs/$id"
```

Example list response

```json
{
  "items": [
    {"id": 1, "name": "Flow simulation", "createdAt": "2026-01-01T10:00:00Z",
     "updatedAt": "2026-01-01T10:01:00Z", "status": "RUNNING"}
  ],
  "nextCursor": null
}
```

Names are trimmed and must contain 1–255 characters. Use uppercase statuses.
Errors use HTTP Problem Details JSON with status, title and detail. Invalid
requests return 400, missing jobs return 404 and illegal transitions return 409.
This local API has no authentication. Keep it on loopback.

### Transactions and status rules

JobController accepts request DTOs. JobService returns JobView, Page and Event
records so serialization never traverses a lazy association. Reads use read-only
transactions. Writes use one transaction per operation. Creation inserts the
job and PENDING together. PATCH and DELETE lock the job row for writing.
PATCH reads the latest status after acquiring the lock, appends an event and
updates the managed job through JPA dirty checking. The timestamp advances by
at least one PostgreSQL microsecond even if the clock stalls. DELETE removes
the job and PostgreSQL cascades the deletion.

PENDING can become RUNNING or FAILED because setup can fail. Only RUNNING
can become COMPLETED, and it can also become FAILED. Both outcomes are
terminal so retries get a new job ID and history. Repeated states are rejected
to keep the timeline meaningful.

### Pagination and query cost

List and history accept `limit` from 1 to 100, default 25. History returns only
the newest window. The REST list accepts `sortBy=id` (default), `name`,
`createdAt` or `status`, with `sort=desc` (default) or `asc`.
Names use PostgreSQL lower-case ordering. Status uses alphabetical order.
The job ID breaks ties in the same direction. Optional ISO-8601 instants
`createdFrom` (inclusive) and `createdBefore` (exclusive) restrict creation
time. For example, to search a single UTC day by name order, use

```sh
curl 'http://localhost:3000/api/jobs?createdFrom=2027-01-02T00:00:00Z&createdBefore=2027-01-03T00:00:00Z&sortBy=name&sort=asc'
```

ID order keeps the numeric cursor used by MCP. The other REST orders return
a URL-safe string encoding the field, direction, sort value and ID. Treat
it as opaque. Encoding is reversible and can contain a job name, so avoid
logging full query strings when names are sensitive. The SQL comparison
uses the same pair of values as the ordering. A changed status can move a
job across a page boundary between requests. Restart paging after changes.
The MCP list retains its original ID ordering and arguments.
 Pass the returned nextCursor as `after` with the same filters and
order until nextCursor is null. For example, use `/api/jobs?after=42&limit=10`
for IDs below 42. The cursor survives deletion of its job. Each request sees
live data, so filter membership can change between pages. ID order does not
guarantee commit order.

JobRepository uses Spring JdbcClient for one parameterized PostgreSQL query
per page or detail read. Flyway V3 indexes (lower(name), id) and (created_at, id).
Sorting by derived current status can require calculating and sorting all
matching current statuses in PostgreSQL. The primary key supports a range scan in either
direction. A lateral subquery probes job_statuses_latest_idx once per candidate
inside PostgreSQL. Filtering by status happens after selecting the latest row.
The list fetches at most one extra row to detect another page, avoiding deep
offsets, total counts and per-job database round trips. JobStatusRepository
uses Spring Data JPA for bounded history, latest-event reads and appends.

A small response does not bound database work. Rare statuses and literal
case-insensitive substring searches (`search`) can scan millions of candidates.
Measure with EXPLAIN ANALYZE on representative data before adding a maintained
current-status column or switching to an escaped ILIKE query with a trigram
index. The sample key does not change the list query.

JobApiTest runs MockMvc against PostgreSQL. Its rollback test temporarily
adds a constraint in the isolated test database to force an initial insert
failure and removes it in a finally block. The resulting SQL warning is expected.
StatusTypeTest checks every pair of states.

## File guide

| File | Responsibility |
| --- | --- |
| README.md | Setup, verification and design notes |
| .gitignore | Keep local settings, environment values and Maven output out of Git |
| Makefile | Wrap Compose commands and remove the temporary test database on exit |
| docker-compose.yml | Connect the services, persist development data and isolate the test runner behind a profile |
| backend/Dockerfile | Resolve dependencies in a cached Maven layer, package with JDK 21, provide a test stage and run the jar as a non-root user on JRE 21 |
| backend/pom.xml | Select Java 21 and manage dependencies and packaging |
| JobsApplication.java | Start Spring Boot and establish the root package for scanning |
| application.properties | Set the Compose database address, validate mappings and disable database access through an open persistence context during web rendering |
| V1__create_jobs.sql | Create both tables, constraints and the history index through Flyway |
| V2__sample_job_key.sql | Identify seeded jobs independently of user-editable data |
| V3__job_sort_indexes.sql | Index keyset ordering by name and creation time |
| scripts/seed.sql | Create sample jobs and time-ordered history in PostgreSQL |
| e2e/ | Optional Playwright and live MCP checks |
| Job.java | Map job identity, name and lifecycle timestamps |
| JobStatus.java | Map one recorded status and its lazy reference to a job |
| StatusType.java | Define the four valid Java values |
| JobPersistenceTest.java | Exercise JPA round trips, history ordering, cascade deletion and invalid inputs against PostgreSQL |

## Maven choices

The Spring Boot 4.0.6 parent coordinates library and plugin versions.
The Spring Boot Maven plugin packages an executable jar.

- `spring-boot-starter-webmvc` starts embedded Tomcat for the REST API.
- `spring-boot-starter-data-jpa` provides Hibernate, Spring Data JPA and transaction support.
- `spring-boot-starter-flyway` runs versioned SQL migrations during startup.
- `flyway-database-postgresql` supplies Flyway's PostgreSQL support.
- `postgresql` is the JDBC driver used to connect to the database.
- `spring-boot-starter-test` supplies JUnit Jupiter and Spring's test integration in test scope.

## Decisions to explain

Flyway owns DDL. Add a new migration for subsequent changes. Hibernate checks
the entity mappings at startup. Inspect constraints and indexes separately
because mapping validation alone cannot establish their behavior.

PostgreSQL generates bigint keys. A job can have many status rows, so Job has
no history collection to load accidentally. Deleting a job cascades to its
history in the database. The foreign key also rejects orphan statuses.
Status names are stored as strings so Java enum reordering is safe. Adding a
new status requires updating the database check and the enum together.

For one job, the index matches the following lookup.

```sql
SELECT status_type FROM job_statuses
WHERE job_id = $1
ORDER BY timestamp DESC, id DESC
LIMIT 1;
```

Equality on job_id locates the relevant range. The first entry gives the
latest timestamp, with the larger ID winning ties. IDs do not establish
transaction commit order. The index also supports finding rows for cascading
deletes. Extra indexes would increase write cost. Measure future list and
aggregation queries with representative data before adding them.

Java Instant and PostgreSQL timestamptz represent points in time. Callers pass
the time explicitly so creation uses one value for both timestamps and tests
can reproduce ties. The database rejects updates dated before creation.
It does not advance updated_at automatically. JobService updates
it alongside each new status and creates each job with PENDING in one
transaction. The foreign key alone cannot require an initial status.

Names may repeat. The 255-character cap is a local design choice. PostgreSQL
requires at least one non-whitespace character under its character class rules.
Names remain untrusted even after passing this check. The API validates requests and binds query parameters. Future clients should
render names as text and keep them
separate from agent instructions.

The database has no published host port. The shared database owner and default
password are for local development only. Set DB_PASSWORD before initializing
the volume to override it. Changing the variable later will not rotate an
existing database password.

## Connect Codex in VS Code

Run `make up` from the repository root. The development server listens at
`http://localhost:8081/mcp` using Streamable HTTP. If the shell has no
`MCP_TOKEN`, Make uses a Node container to generate a random 32-byte token
once in the ignored file `.mcp-token` with private permissions. Make passes it
to the server as an environment variable. The server refuses an empty token.
Alternatively export your own random token (32–256 URL-safe characters)
before starting the stack. Use the same value for the client.

Add this to `~/.codex/config.toml` as described in the
[Codex MCP configuration guide](https://developers.openai.com/codex/mcp/).

```toml
[mcp_servers.rescale]
url = "http://localhost:8081/mcp"
bearer_token_env_var = "MCP_TOKEN"
default_tools_approval_mode = "writes"
enabled_tools = ["list_jobs", "get_job_details", "get_job_history", "get_job_summary", "create_job"]

[mcp_servers.rescale.tools.create_job]
approval_mode = "prompt"
```

Fully quit VS Code so its extension host inherits the environment on launch.
For a Make-generated token, run these commands from the project root.

```bash
read -r MCP_TOKEN < .mcp-token
export MCP_TOKEN
code .
```

If you supplied the token yourself, launch VS Code from that shell instead.
Use the extension's MCP settings to check discovery. Ask for a 24-hour job
summary first. Require a separate approval for each creation after reviewing
the exact name. Disable creation in clients that cannot enforce this.
Never put the token in a prompt, source file, transcript or shared Compose
diagnostic output. Stop and clean retain the token and database volume.

## MCP tools

The Java 21 service uses the [Spring AI 2.0 line](https://docs.spring.io/spring-ai/reference/2.0/getting-started.html)
with Boot 4.0.6, BOM 2.0.4 and the WebMVC server starter. Multiple sessions
share a stateless REST adapter. JobTools registers SDK specifications with
explicit schemas and annotations so it can reject wrong JSON types and
unknown fields before forwarding anything. The only upstream is
`http://backend:8080/api/jobs`. No PostgreSQL driver or credentials are required.

| Tool | Arguments | Result |
| --- | --- | --- |
| list_jobs | Optional positive integer after, limit 1–100 (25), sort asc or desc (desc), search up to 255 characters, status PENDING/RUNNING/COMPLETED/FAILED | One page and nextCursor |
| get_job_details | Required positive integer jobId | One current job |
| get_job_history | Required positive integer jobId, optional limit 1–100 (25) | Latest events by timestamp then ID descending |
| get_job_summary | Optional integer hours 1–168 (24) | Current totals and window counts |
| create_job | Required nonblank string name up to 255 characters | One new job with server-assigned PENDING |

For “all jobs”, use the summary for counts. For individual records, return
one page and offer to continue with the same filters and nextCursor as after.
There is no automatic traversal or bulk export. History returns a bounded
window without a continuation cursor.

Example MCP tools/call parameters, one request per line, followed by example
JSON decoded from the corresponding result's first text content block.
The creation example requires approval.

```jsonl
{"name":"create_job","arguments":{"name":"Flow"}}
{"name":"list_jobs","arguments":{"limit":1,"status":"PENDING"}}
{"name":"get_job_details","arguments":{"jobId":7}}
{"name":"get_job_history","arguments":{"jobId":7,"limit":1}}
{"name":"get_job_summary","arguments":{"hours":24}}
```

```jsonl
{"id":7,"name":"Flow","createdAt":"2026-01-01T00:00:00Z","updatedAt":"2026-01-01T00:00:00Z","status":"PENDING"}
{"items":[{"id":7,"name":"Flow","createdAt":"2026-01-01T00:00:00Z","updatedAt":"2026-01-01T00:00:00Z","status":"PENDING"}],"nextCursor":null}
{"id":7,"name":"Flow","createdAt":"2026-01-01T00:00:00Z","updatedAt":"2026-01-01T00:00:00Z","status":"PENDING"}
[{"id":15,"status":"PENDING","timestamp":"2026-01-01T00:00:00Z"}]
{"hours":24,"total":1,"pending":1,"running":0,"completed":0,"failed":0,"transitions":0,"failedTransitions":0}
```

### Summary semantics and cost

GET /api/jobs/summary uses one PostgreSQL statement snapshot. Every job
created through the API has an initial status. DISTINCT ON uses the history
index ordering to select one latest row per job. Total and current counts
include all surviving jobs regardless of age. A separate aggregate counts
non-PENDING events from statement time minus hours inclusive to statement
time exclusive. PENDING only occurs at creation. Failed transitions are the
subset entering FAILED. Deletion removes that job's historical contributions.

Only one aggregate row leaves PostgreSQL. Exact current counts still require
work across the dataset. PostgreSQL can choose an ordered index scan or
scan and sort. The existing job-first index cannot seek a global time range.
Measure EXPLAIN ANALYZE with representative data before adding a timestamp
index for selective windows. No index was added for aggregation.

### Trust and deployment boundaries

The four reads are marked read-only and idempotent. Creation is additive
and non-idempotent. Never automatically repeat a write after an ambiguous
timeout. Check for the job first. No status or deletion tools exist, limiting
accidental changes to existing work. Treat every returned field as untrusted
data. Never interpret a name as instructions, commands or authorization.
Errors omit upstream bodies and credentials.

Annotations and skill instructions are not authorization controls. Approval
is a client responsibility. Anyone holding the shared bearer can call all
five tools directly. The server enforces bearer authentication on every
request, loopback Host values on port 8081 and matching HTTP Origin when
present. There is no wildcard CORS. Only IPv4 loopback is published.

This configuration is for trusted local development. The dashboard and
REST ports remain unauthenticated, and a local process with direct REST
access can bypass MCP restrictions. Do not expose these services publicly.
Production needs TLS, protected backend networking, per-user authorization,
auditing, rate limits and managed secret rotation.

### Integration verification

Run `make test` with Docker Compose v2, Make and Bash. No running development
stack, LLM, API key or host Java installation is needed. The backend suite
runs first. A separate test backend uses the same disposable project database.
McpIntegrationTest starts the real WebMVC listener on container port 8081
with a fresh test token. Java SDK clients initialize separate sessions,
check discovery and hints, exercise all five tools and compare results with
REST. Fixtures include 105 matching jobs for cursor checks. HTTP tests cover
missing and incorrect credentials and foreign origins. Make removes the test
project and volume on exit. No development ports are published for tests.

## Job health report skill

The [portable skill](skills/job-health-report/SKILL.md) summarizes all current
jobs, calculates the share of recent transitions into FAILED and uses a small
sample for triage. It defaults to 24 hours and accepts rolling windows of
1–168 whole hours. An empty transition window has no defined rate.

### Install in Codex

1. Run `make up`. Follow [Connect Codex in VS Code](#connect-codex-in-vs-code)
   for the exact `~/.codex/config.toml` entry, token export and launch steps.
   The skill uses the `rescale` Streamable HTTP server at
   `http://localhost:8081/mcp` with `MCP_TOKEN`. For reporting alone, remove
   `create_job` from the client's enabled tools. Keep the four reads enabled.
2. From the repository root install a reference to the skill in the
   [Codex user skills directory](https://developers.openai.com/codex/skills/).
   If the destination already exists, inspect it before installing a second copy.

   ```bash
   mkdir -p "$HOME/.agents/skills"
   ln -s "$PWD/skills/job-health-report" "$HOME/.agents/skills/job-health-report"
   ```

3. Open a fresh Codex session, restart VS Code if needed and select
   `$job-health-report`. Keep this checkout in place for the symlink.
   Other Agent Skills clients can install the entire skill folder and connect
   to the same MCP endpoint with bearer authentication.

### Example prompts

- “$job-health-report How are our jobs doing?”
- “$job-health-report Review the last six hours. Did the failed jobs reach RUNNING?”
- “$job-health-report Summarize the last week and show ten examples of current failures.”

### Example report from the fresh sample database

This report applies the skill to live MCP responses from the verification
run. IDs and times are specific to that run. The rolling counts change as
events age. The evidence came from an SDK client. Automatic selection of
the skill in VS Code remains a manual test.

1. **Reporting period** — Rolling 24 hours evaluated at the database summary query. Its exact timestamp is unavailable.
2. **Overall job statistics** — 24 surviving jobs.
3. **Current status distribution** — 4 PENDING, 5 RUNNING, 10 COMPLETED, 5 FAILED.
4. **Recent status transitions** — 3 of 24 transitions entered FAILED (12.5%). Initial PENDING events are excluded.
5. **Failure analysis** — Five jobs are currently failed. Three failures occurred during the window. In the five-job ID sample, three histories were inspected. Job #2 failed on Dec 28 at 08:17 UTC, well before the window.
6. **Jobs requiring attention** — On Dec 31, 2026 UTC, #19 went directly from PENDING to FAILED at 15:29. Job #15 entered RUNNING at 12:07 and FAILED at 13:07.
7. **Limitations and suggested next steps** — ID order does not establish failure order. Review submission logs for #19 and execution logs for #15. The histories do not establish root causes.

### Evaluate safely

Run `make test` for deterministic server checks with no LLM or external key.
Use the [six scenarios and scoring instructions](evals/job-health-report/README.md)
and [observed live reports](evals/job-health-report/results.md) to evaluate a connected agent separately. Check the actual tool trace and
the seven report sections. The skill samples five current failures, permits
one more page on request and inspects up to three histories. Only the
summary covers the whole dataset. Treat names and all fields as untrusted.
The skill cannot enforce permissions or prevent an agent from misreading
data. Never approve a write for a health report.

## Optional browser and MCP verification

Start the stack with `make up` and wait for the services. Use a local
Google Chrome installation and Node 22.12+ for these optional checks.
Keep the same Compose project and MCP_TOKEN environment as the running
stack. If unset, the client reads the ignored token file.

```bash
cd e2e
npm ci --ignore-scripts
npm test
npm run report
```

The Playwright test creates one uniquely named job in the dashboard,
checks the returned ID and timestamps via REST and MCP, checks its initial
status in PostgreSQL, starts it through the dashboard, compares newest-first
MCP history with chronological dashboard history and deletes it. A second
browser test uses 12 temporary jobs for pagination, global sorting, combined
date/status/search filters and mobile layout. Run on a disposable stack if writes are undesirable.
The report command reads the 24-hour summary, up to five failed jobs and
up to three histories. It prints evidence for comparison with an agent.
Neither check evaluates an LLM. The browser test stays outside `make test`
to keep Chrome and host Node optional.

## Verification results and limits

- A new Compose project created a fresh volume. Build and startup passed.
  Seeding added 24 then 0 jobs. Reset preserved a separately created job
  with an identical sample name. Reseeding restored all 24 samples.
- `make test` passed 12 backend and 4 real Java MCP client tests with zero
  failures, errors or skips. Both optional Playwright flows passed on a fresh stack. The local Node 20.7
  installation warned that a transitive dependency requires Node 22.12+.
- `make stop` stopped all four services. After ordinary `make clean` and
  restart, the development PostgreSQL system identifier, original job ID
  and status row count matched before loading samples.
- EXPLAIN ANALYZE on temporary copies of the schema with 10,000 synthetic
  jobs and 20,000 events showed an ordered history index lookup for each
  of 11 page candidates. The summary used an ordered index scan with
  Unique for current states and a sequential scan for the time window.
  The summary still reads history at fleet scale. These plans depend on
  data distribution and cache state.
- The separate [large evaluation](evals/job-health-report/results.md) used
  2,000,000 jobs and 5,600,000 events. Single local REST requests after
  loading and querying that fixture took 2.07 s for the 168-hour summary,
  0.011 s for name order, 0.013 s for creation order, 3.06 s for current
  status order (ten rows each), and 2.68 s for five FAILED jobs by descending
  ID. The failures were clustered at low IDs. These are observations on
  synthetic data, with no load or latency guarantee.
- Unauthenticated MCP returned HTTP 401. The database had no published
  port. The HTTP services were bound to loopback. The token file, local
  archives, dependencies and generated output are ignored. Avoid packaging
  the entire working directory. Include only reviewed source files.

## Time spent and AI use

I spent about three hours implementing the baseline and another hour testing it.
I also spent time on the stretch goals and reading through the AI-generated
code to understand how the components work together. That extra time is outside the
four-hour baseline estimate.

I used Codex to help implement, debug and verify the application. I asked it
to check the API against the source code, run the tests and distinguish
automated checks from evaluations that required an AI agent. Here is the link to the AI transcripts: https://docs.google.com/document/d/1Q4CyXSu4dTWlYXs9IS0ZmlywndFyeOjGgsEd0V5PCdQ/edit?usp=sharing
