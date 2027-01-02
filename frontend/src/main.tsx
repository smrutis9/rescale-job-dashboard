import { useState, useEffect } from "react";
import { createRoot } from "react-dom/client";
import {
  Plus,
  Search,
  History,
  Trash2,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  Layers,
  Box,
} from "lucide-react";
import { api, type Page, type Filters, type Cursor, type Job } from "./api";
import { Dialog, type Action } from "./Dialog";
import { Badge, DateTime, label, transitions } from "./JobDisplay";
import { JobFilters, hasFilters } from "./JobFilters";
import "./style.css";

function JobRow({ job, open }: { job: Job; open: (a: Action) => void }) {
  const badge = <Badge status={job.status} />;
  return (
    <tr>
      <td data-label="Job name">
        <strong>{job.name}</strong>
      </td>
      <td data-label="ID">#{job.id}</td>
      <td data-label="Status">
        {transitions[job.status].length ? (
          <button
            className="status"
            aria-label={
              "Update status for job " + job.id + ", " + label(job.status)
            }
            onClick={() => open({ kind: "Update status", job })}
          >
            {badge}
            <ChevronDown size={15} />
          </button>
        ) : (
          badge
        )}
      </td>
      <td data-label="Created">
        <DateTime value={job.createdAt} />
      </td>
      <td data-label="Updated">
        <DateTime value={job.updatedAt} />
      </td>
      <td data-label="Actions">
        <div className="actions">
          <button
            className="icon"
            title="Status history"
            aria-label={"History for job " + job.id}
            onClick={() => open({ kind: "Status history", job })}
          >
            <History />
          </button>
          <button
            className="icon trash"
            title="Delete job"
            aria-label={"Delete job " + job.id}
            onClick={() => open({ kind: "Delete job", job })}
          >
            <Trash2 />
          </button>
        </div>
      </td>
    </tr>
  );
}

const defaults: Filters = {
  search: "",
  status: "",
  sort: "desc",
  sortBy: "id",
  from: "",
  through: "",
};
function App() {
  const [query, setQuery] = useState("");
  const [filters, setFilters] = useState(defaults);
  const [cursors, setCursors] = useState<Cursor[]>([]);
  const [page, setPage] = useState<Page>();
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [action, setAction] = useState<Action>();
  const [version, setVersion] = useState(0);
  function filter(change: Partial<Filters>) {
    setFilters((prev) => ({ ...prev, ...change }));
    setCursors([]);
    setNotice("");
  }
  useEffect(() => {
    if (query === filters.search) return;
    const timer = setTimeout(() => filter({ search: query }), 300);
    return () => clearTimeout(timer);
  }, [query, filters.search]);
  useEffect(() => {
    // Cancel stale reads when the user changes filters or pages.
    const controller = new AbortController();
    const { signal } = controller;
    setError("");
    setPage(undefined);
    if (filters.through && filters.from > filters.through) {
      setError("Choose an end date on or after the start date.");
      return;
    }
    api
      .list(filters, cursors.at(-1), signal)
      .then((data) => {
        if (signal.aborted) return;
        if (!data.items.length && cursors.length) setCursors([]);
        else setPage(data);
      })
      .catch((e) => {
        if (!signal.aborted) setError(e.message);
      });
    return () => controller.abort();
  }, [filters, cursors, version]);
  function refresh(message = "", first = false) {
    setNotice(message);
    if (first) setCursors([]);
    setVersion((n) => n + 1);
  }
  function clearFilters() {
    setQuery("");
    filter({ search: "", status: "", from: "", through: "" });
  }
  const filtered = hasFilters(filters);
  const create = () => setAction({ kind: "Create job" });
  return (
    <>
      <header>
        <div className="wrap">
          <div className="brand">
            <i />
            RESCALE
          </div>
          <span>
            <Layers size={18} />
            Jobs
          </span>
        </div>
      </header>
      <main className="wrap">
        <div className="row heading">
          <h1>Job dashboard</h1>
          <button className="primary" onClick={create}>
            <Plus />
            Create job
          </button>
        </div>
        <section aria-label="Jobs">
          <JobFilters
            filters={filters}
            filter={filter}
            query={query}
            setQuery={setQuery}
            clear={clearFilters}
            refresh={() => refresh()}
          />
          {notice && (
            <div role="status" className="notice">
              {notice}
            </div>
          )}
          <table>
            <thead>
              <tr>
                {[
                  "Job name",
                  "ID",
                  "Status",
                  "Created",
                  "Updated",
                  "Actions",
                ].map((text) => (
                  <th key={text}>{text}</th>
                ))}
              </tr>
            </thead>
            <tbody>
              {page?.items.map((job) => (
                <JobRow key={job.id} job={job} open={setAction} />
              ))}
            </tbody>
          </table>
          {error ? (
            <div className="empty" role="alert">
              {error}
              <button onClick={() => refresh()}>Retry</button>
            </div>
          ) : !page ? (
            <div className="empty" role="status">
              Loading jobs…
            </div>
          ) : (
            !page.items.length && (
              <div className="empty">
                <div className="art">{filtered ? <Search /> : <Box />}</div>
                <h2>{filtered ? "No matching jobs" : "No jobs yet"}</h2>
                {filtered ? (
                  <button onClick={clearFilters}>Clear filters</button>
                ) : (
                  <p>Create your first job to track its progress here.</p>
                )}
              </div>
            )
          )}
          <footer className="paging">
            <span>Page {cursors.length + 1}</span>
            <button
              disabled={!page || !cursors.length}
              onClick={() => setCursors(cursors.slice(0, -1))}
            >
              <ChevronLeft />
              Previous
            </button>
            <button
              disabled={!page?.nextCursor}
              onClick={() => {
                if (page?.nextCursor) setCursors([...cursors, page.nextCursor]);
              }}
            >
              Next
              <ChevronRight />
            </button>
          </footer>
        </section>
      </main>
      {action && (
        <Dialog
          action={action}
          close={() => setAction(undefined)}
          refresh={refresh}
        />
      )}
    </>
  );
}
createRoot(document.getElementById("root")!).render(<App />);
