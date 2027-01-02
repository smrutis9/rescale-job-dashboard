export const states = ["PENDING", "RUNNING", "COMPLETED", "FAILED"] as const;
export type Status = (typeof states)[number];
export interface Job {
  id: number;
  name: string;
  createdAt: string;
  updatedAt: string;
  status: Status;
}
export type Cursor = number | string;
export interface Page {
  items: Job[];
  nextCursor: Cursor | null;
}
export interface Event {
  id: number;
  timestamp: string;
  status: Status;
}
export interface Filters {
  search: string;
  status: Status | "";
  sort: "asc" | "desc";
  sortBy: "id" | "name" | "createdAt" | "status";
  from: string;
  through: string;
}

export class ApiError extends Error {
  constructor(
    public code: number,
    message: string,
  ) {
    super(message);
  }
}

async function request<T>(
  path: string,
  method = "GET",
  body?: unknown,
  signal?: AbortSignal,
): Promise<T> {
  const response = await fetch("/api/jobs" + path, {
    method,
    signal,
    headers: body ? { "Content-Type": "application/json" } : undefined,
    body: JSON.stringify(body),
  }).catch(() => {
    throw new Error(
      "Unable to reach the dashboard. Check your connection and retry.",
    );
  });
  if (!response.ok) {
    const problem = await response.json().catch(() => null);
    throw new ApiError(
      response.status,
      problem?.detail ||
        "Job service returned HTTP " + response.status + ". Please retry.",
    );
  }
  if (response.status === 204) return undefined as T;
  return response.json();
}

// Local midnight matches the dashboard timestamps. Advance by a calendar
// day rather than 24 hours across daylight-saving changes.
function midnight(day: string, next = false) {
  const date = new Date(day + "T00:00:00");
  if (next) date.setDate(date.getDate() + 1);
  return date.toISOString();
}

export const api = {
  list(filters: Filters, after: Cursor | undefined, signal: AbortSignal) {
    const params = new URLSearchParams({ limit: "10", sort: filters.sort });
    params.set("sortBy", filters.sortBy);
    if (filters.from) params.set("createdFrom", midnight(filters.from));
    if (filters.through)
      params.set("createdBefore", midnight(filters.through, true));
    if (filters.search) params.set("search", filters.search);
    if (filters.status) params.set("status", filters.status);
    if (after) params.set("after", String(after));
    return request<Page>("?" + params, "GET", undefined, signal);
  },
  create: (name: string) => request<Job>("", "POST", { name }),
  update: (id: number, status: Status) =>
    request<Job>("/" + id, "PATCH", { status }),
  remove: (id: number) => request<void>("/" + id, "DELETE"),
  history: (id: number, signal: AbortSignal) =>
    request<Event[]>("/" + id + "/history?limit=25", "GET", undefined, signal),
};
