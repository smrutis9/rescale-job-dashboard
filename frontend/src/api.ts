export const states = ["PENDING", "RUNNING", "COMPLETED", "FAILED"] as const;
export type Status = (typeof states)[number];
export interface Job {
  id: number;
  name: string;
  createdAt: string;
  updatedAt: string;
  status: Status;
}
export interface Page {
  items: Job[];
  nextCursor: number | null;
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

export const api = {
  list(filters: Filters, after: number | undefined, signal: AbortSignal) {
    const params = new URLSearchParams({ limit: "10", sort: filters.sort });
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
