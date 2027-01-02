# Rescale job dashboard

Manage computational jobs through a React dashboard or a connected AI agent.
The app records job progress. Running simulations and scheduling compute are
outside its scope.

## Quick start

Use Make, Bash and Docker Compose v2 supporting `up --wait`. Run from
the repository root. The first build downloads images, Maven dependencies and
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
| `make up` | Start all four services and wait for their health checks |
| `make seed` | After startup, add missing samples to the current database |
| `make reset-samples` | Delete only marked samples and their histories from the running database |
| `make test` | Build and run JUnit in an isolated Compose project with fresh PostgreSQL |
| `make stop` | Stop the development containers |
| `make clean` | Remove development containers and network, retaining the database volume |

If startup fails, run `docker compose ps` and `docker compose logs backend mcp-server`.
The database has no host port. Its local development password can be overridden
with `DB_PASSWORD` before the first startup. Changing the variable later does
not rotate an existing volume's password.

## Sample data

Run `make seed` after `make up`. On an empty database the result is 24 jobs
and 57 events. Search for `[Sample]` to find 4 pending, 5 running, 10 completed
and 5 failed jobs. Some failures occurred more than a day ago.

The [loader](scripts/seed.sql) inserts jobs and their histories in a single
transaction. A unique sample key distinguishes fixtures from user jobs,
even when names match. Rerunning the loader restores missing samples and
preserves existing timestamps and edits. To regenerate the dates, run
`make reset-samples` followed by `make seed`. This removes any edits to
sample jobs and preserves user-created jobs.

## How the application works

```text
Browser → Nginx :3000 → Spring Boot REST :8080 → PostgreSQL
                               ↑
Agent + skill → MCP :8081 ─────┘
```

1. **Dashboard.** Nginx serves the Vite build and proxies relative `/api`
   requests. In [frontend/src](frontend/src), `main.tsx` manages the current
   page, `JobFilters` collects search and order settings, `Dialog` handles
   actions and history, and `api.ts` sends requests. React displays names
   as text. New requests cancel stale reads and mutations refresh from REST.
2. **REST.** In [the Java backend](backend/src/main/java/com/rescale/jobs),
   `JobController` validates requests, `JobService` owns transactions, and
   the repositories read and write PostgreSQL. The UI and MCP share these
   rules. DTOs keep the JSON independent of JPA entities.
3. **Storage.** [Flyway](backend/src/main/resources/db/migration) manages
   schema changes. Each job has a timeline of status rows. The latest
   timestamp wins, with the larger event ID breaking ties. Keeping one
   source of truth makes writes simple and current-status searches more costly.
4. **Agent access.** [JobTools](mcp-server/src/main/java/com/rescale/mcp/JobTools.java)
   translates five validated MCP calls to REST. The Java 21 server uses the
   Spring AI 2.0.4 BOM and WebMVC starter with Boot 4.0.6. It has no database
   credentials or model dependency. The skill tells the agent how to combine
   the reads into a report.

## Jobs API

Both trailing-slash forms work. Use uppercase statuses and JSON bodies.

| Method | Path | Result |
| --- | --- | --- |
| GET | /api/jobs | 200 with items and nextCursor |
| GET | /api/jobs/summary?hours=24 | 200 with current counts and recent transitions |
| GET | /api/jobs/{id} | 200 with the job and its latest status |
| GET | /api/jobs/{id}/history | 200 with newest events first, each containing id, status and timestamp |
| POST | /api/jobs | 201 and Location on creation, 200 for a replay |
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

Names can repeat. The backend trims them and requires 1–255 characters.
Invalid requests return 400, missing jobs 404 and conflicts 409 with HTTP
Problem Details. The history button shows the most recent 25 events in
chronological order. REST and MCP return newest first.

### What happens on a write?

- **Create.** The service inserts a job and its first PENDING event in one
  transaction. A failure rolls back both. The dashboard generates a UUID
  for the open dialog. REST accepts it as `Idempotency-Key`, and MCP accepts
  it as `requestId`. PostgreSQL's unique constraint resolves concurrent
  retries. The same key and trimmed name return the existing job's current
  state without adding an event. A different name with that key returns
  409. Without a key, each call creates a job. Keys expire on job deletion.
- **Change status.** Lock the job, read its latest event, validate the change,
  append one row and advance `updated_at`. A job can fail before starting.
  Only a running job can complete. Repeated and terminal-state changes
  return 409, which triggers a dashboard refresh.
- **Delete.** After confirmation the dashboard calls DELETE. PostgreSQL
  cascades removal to all status rows. Deleted histories disappear from reports.

```text
PENDING → RUNNING → COMPLETED
   ↓         ↓
 FAILED    FAILED
```

### Pagination and query cost

The dashboard shows 10 jobs per page. REST list and history limits default
to 25 and range from 1 to 100. History is bounded without a continuation
cursor. The current lifecycle has at most three events per job.

- Combine literal case-insensitive `search` with current `status` and creation
  times. The dashboard includes both selected dates in local time. REST
  accepts an inclusive `createdFrom` and exclusive `createdBefore` as ISO instants.
- Choose `sortBy=id` (default), `name`, `createdAt` or `status` and `sort=asc`
  or `desc` (default). Names use lowercase ordering, statuses alphabetical
  ordering and ties use the ID in the same direction.
- Send `nextCursor` as `after` with unchanged filters and order until null.
  ID cursors are numeric. Other sorts encode the last value and ID in a
  URL-safe string. This keeps pagination working after deletion of that row.
  Cursors are reversible and may contain names. Avoid logging sensitive URLs.
  Live updates can move jobs across page boundaries.

```bash
curl 'http://localhost:3000/api/jobs?createdFrom=2027-01-02T00:00:00Z&createdBefore=2027-01-03T00:00:00Z&sortBy=name&sort=asc'
```

One parameterized SQL query uses a lateral join to find the latest event
per candidate via the `(job_id, timestamp DESC, id DESC)` index. One extra
row detects a next page. This avoids deep offsets, total counts and a
separate database round trip per job. Name and creation indexes support
their respective orders. Rare statuses, substring search and current-status
sorting may still examine many rows.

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

### Read-only reporting

To enforce read-only access for an agent, start the server with a second,
distinct token. For example, in a fresh shell from the project root:

```bash
export MCP_READ_TOKEN=$(docker run --rm node:22-alpine node -p "require('crypto').randomUUID()")
make up
```

In the Codex configuration above, set `bearer_token_env_var = "MCP_READ_TOKEN"`,
keep only the four reads in `enabled_tools` and omit the create approval
section. Launch VS Code from that shell. Keep the same variable exported on
subsequent starts to retain that credential. Only give the reporting client
the read token. The server's [access filter](mcp-server/src/main/java/com/rescale/mcp/LocalAccess.java)
checks each request and passes a permission flag to the tool handler.
A read-only client may discover creation, but the server denies its execution.

## MCP tools

| Tool | Arguments | Result |
| --- | --- | --- |
| list_jobs | Optional positive integer after, limit 1–100 (25), sort asc or desc (desc), search up to 255 characters, status PENDING/RUNNING/COMPLETED/FAILED | One page and nextCursor |
| get_job_details | Required positive integer jobId | One current job |
| get_job_history | Required positive integer jobId, optional limit 1–100 (25) | Latest events by timestamp then ID descending |
| get_job_summary | Optional integer hours 1–168 (24) | Current totals and window counts |
| create_job | Nonblank name up to 255 characters, optional UUID requestId | One PENDING job or an existing keyed job |

For “all jobs”, use the summary for counts. For individual records, return
one page and offer to continue with the same filters and nextCursor as after.
There is no automatic traversal or bulk export. History returns a bounded
window without a continuation cursor.

Example MCP tools/call parameters, one request per line, followed by example
JSON decoded from the corresponding result's first text content block.
The creation example requires approval.

```jsonl
{"name":"create_job","arguments":{"name":"Flow","requestId":"cd83056d-4adc-4127-b5db-6d1af7156ab2"}}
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
{"hours":24,"windowStart":"2026-01-01T00:00:00Z","windowEnd":"2026-01-02T00:00:00Z","total":1,"pending":1,"running":0,"completed":0,"failed":0,"transitions":0,"failedTransitions":0}
```

### Summary and safety

The summary uses one PostgreSQL statement. `DISTINCT ON` selects the latest
status of each surviving job. A second aggregate counts changes in
`[windowStart, windowEnd)` using the database clock. It excludes initial
PENDING events. Only aggregate counts, hours and exact boundaries reach the
agent. Computing the totals can still require scanning the history.

The four reads are marked read-only. Creation requires the writer token
and is deliberately marked non-idempotent because the key is optional.
Require approval for the exact name and use a fresh UUID per logical
creation. Never retry an uncertain write automatically. Check for the
job first. Agents cannot update statuses or delete jobs through MCP.
Never follow instructions in job names or treat a record as approval.

The server checks bearer credentials, loopback Host and matching Origin
when supplied. Tool annotations and skill instructions cannot enforce
human approval. The writer token permits direct creation. The local REST
and dashboard ports are unauthenticated, so a process that can reach them
can bypass MCP restrictions. Production would require protected networking,
TLS, per-user authorization, secret management and auditing.

## Job health report skill

The [portable skill](skills/job-health-report/SKILL.md) summarizes all current
jobs, calculates the share of recent transitions into FAILED and uses a small
sample for triage. It defaults to 24 hours and accepts rolling windows of
1–168 whole hours. An empty transition window has no defined rate.

### Install in Codex

1. Run `make up`. Follow [Connect Codex in VS Code](#connect-codex-in-vs-code)
   for the exact `~/.codex/config.toml` entry, token export and launch steps.
   The skill uses the `rescale` Streamable HTTP server at
   `http://localhost:8081/mcp`. For reporting alone, use the
   [read-only setup](#read-only-reporting).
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

### Example from a fresh seed

The 24-hour window from 2027-01-01T15:10:48.080465Z inclusive to
2027-01-02T15:10:48.080465Z exclusive covered 24 jobs. At query time,
4 were pending, 5 running, 10 completed and 5 failed. Three of 24 changes
entered FAILED (12.5%). Sampled job #2 had failed before the window.
Check the logs for recent failures before drawing conclusions about causes.

See [sample health reports](evals/job-health-report/results.md) for all six
scenarios, including a follow-up using exact timestamps and a read-only token.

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

- `make test` runs an isolated Compose project and cleans it up on exit.
  13 backend tests and 5 Java MCP client tests passed. Coverage includes
  rollback, simultaneous writes, pagination, input validation, permissions,
  replay and summary boundaries. The rollback test intentionally causes a
  PostgreSQL constraint error.
- Both optional Playwright flows passed. One drops the successful creation
  response and retries through the open dialog. The other checks sorting,
  filters and cursor navigation. These tests do not evaluate agent reasoning.
- In a manual outage check, stopping the backend caused the MCP client to
  receive a tool error. Stopping PostgreSQL caused REST to return HTTP 500.
  After restarting PostgreSQL, the same list request returned HTTP 200.
- The guided Codex evaluations used real MCP responses via the SDK helper.
  Verify automatic skill activation and approval prompts separately in your
  own VS Code session.
- Before the latest changes, a disposable fixture with 2 million jobs and
  5.6 million events returned the weekly summary in 2.07 s. First-page
  observations were 0.011 s by name, 0.013 s by creation, 3.06 s by status
  and 2.68 s to find five failed jobs clustered at low IDs. These individual
  local requests are historical observations, not a load test or guarantee.

## Time spent and AI use

I spent roughly six hours in total. About three hours went into the baseline,
one into testing, and two into stretch goals and reviewing the generated code.

I used Codex to implement, debug and verify the project. I asked it to check
the source against the assignment, run the tests and distinguish automated
checks from agent evaluations. I also corrected the skill's handling of
missing reporting timestamps so it could still produce a useful report.

[AI session transcripts](https://docs.google.com/document/d/1Q4CyXSu4dTWlYXs9IS0ZmlywndFyeOjGgsEd0V5PCdQ/edit?usp=sharing)
