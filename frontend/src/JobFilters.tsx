import { ArrowDownUp, ListFilter, Search, RefreshCw } from "lucide-react";
import { states, type Filters } from "./api";
import { label } from "./JobDisplay";

export function hasFilters(filters: Filters) {
  return Boolean(
    filters.search || filters.status || filters.from || filters.through,
  );
}

interface Props {
  filters: Filters;
  filter: (change: Partial<Filters>) => void;
  query: string;
  setQuery: (value: string) => void;
  clear: () => void;
  refresh: () => void;
}

export function JobFilters({
  filters,
  filter,
  query,
  setQuery,
  clear,
  refresh,
}: Props) {
  return (
    <>
      <div className="toolbar">
        <label className="search">
          <Search />
          <input
            type="search"
            aria-label="Search jobs by name"
            placeholder="Search jobs by name…"
            maxLength={255}
            value={query}
            onChange={(e) => setQuery(e.target.value)}
          />
        </label>
        <label>
          <ListFilter />
          <select
            aria-label="Filter by status"
            value={filters.status}
            onChange={(e) =>
              filter({ status: e.target.value as Filters["status"] })
            }
          >
            <option value="">All statuses</option>
            {states.map((s) => (
              <option key={s} value={s}>
                {label(s)}
              </option>
            ))}
          </select>
        </label>
        <label>
          <ArrowDownUp />
          <select
            aria-label="Sort jobs"
            value={filters.sortBy + ":" + filters.sort}
            onChange={(e) => {
              const [sortBy, sort] = e.target.value.split(":");
              filter({
                sortBy: sortBy as Filters["sortBy"],
                sort: sort as Filters["sort"],
              });
            }}
          >
            <option value="id:desc">ID descending</option>
            <option value="id:asc">ID ascending</option>
            <option value="name:asc">Name A–Z</option>
            <option value="name:desc">Name Z–A</option>
            <option value="createdAt:desc">Created newest first</option>
            <option value="createdAt:asc">Created oldest first</option>
            <option value="status:asc">Status A–Z</option>
            <option value="status:desc">Status Z–A</option>
          </select>
        </label>
        <button
          title="Refresh jobs"
          aria-label="Refresh jobs"
          onClick={refresh}
        >
          <RefreshCw />
        </button>
      </div>
      <div className="dates">
        <label>
          Created from
          <input
            type="date"
            max={filters.through || "9999-12-31"}
            value={filters.from}
            onChange={(e) => filter({ from: e.target.value })}
          />
        </label>
        <label>
          Through
          <input
            type="date"
            min={filters.from}
            max="9999-12-31"
            value={filters.through}
            onChange={(e) => filter({ through: e.target.value })}
          />
        </label>
        {hasFilters(filters) && <button onClick={clear}>Reset filters</button>}
      </div>
    </>
  );
}
