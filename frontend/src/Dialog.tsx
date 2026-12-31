import { useEffect, useRef, useState } from "react";
import { X, Clock3, CircleCheck, CircleX, LoaderCircle } from "lucide-react";
import { api, ApiError, type Job, type Status, type Event } from "./api";

export const transitions: Record<Status, Status[]> = {
  PENDING: ["RUNNING", "FAILED"],
  RUNNING: ["COMPLETED", "FAILED"],
  FAILED: [],
  COMPLETED: [],
};
export const label = (s: Status) => s[0] + s.slice(1).toLowerCase();
export function Badge({ status }: { status: Status }) {
  const Icon = {
    PENDING: Clock3,
    RUNNING: LoaderCircle,
    COMPLETED: CircleCheck,
    FAILED: CircleX,
  }[status];
  return (
    <span className={"badge " + status}>
      <Icon size={14} />
      {label(status)}
    </span>
  );
}
export function DateTime({ value }: { value: string }) {
  return (
    <time title={value} dateTime={value}>
      {new Date(value).toLocaleString("en-US", {
        dateStyle: "medium",
        timeStyle: "medium",
      })}
    </time>
  );
}

function History({ id }: { id: number }) {
  const [events, setEvents] = useState<Event[]>();
  const [error, setError] = useState("");
  useEffect(() => {
    const controller = new AbortController();
    api
      .history(id, controller.signal)
      .then((rows) => setEvents(rows.reverse()))
      .catch((e) => {
        if (!controller.signal.aborted) setError(e.message);
      });
    return () => controller.abort();
  }, [id]);
  if (error) return <p role="alert">{error}</p>;
  if (!events) return <p role="status">Loading history…</p>;
  return (
    <ol>
      {events.map((event) => (
        <li key={event.id}>
          <Badge status={event.status} />
          <DateTime value={event.timestamp} />
        </li>
      ))}
    </ol>
  );
}

export type Action =
  | { kind: "Create job"; job?: never }
  | { kind: "Update status" | "Delete job" | "Status history"; job: Job };
interface Props {
  action: Action;
  close: () => void;
  refresh: (message: string, first: boolean) => void;
}
export function Dialog({ action, close, refresh }: Props) {
  const { kind, job } = action;
  const ref = useRef<HTMLDialogElement>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [name, setName] = useState("");
  const [next, setNext] = useState<Status | "">("");
  useEffect(() => {
    const dialog = ref.current!;
    dialog.showModal();
    dialog.querySelector<HTMLElement>("input,select")?.focus();
    return () => dialog.close();
  }, []);
  async function submit() {
    if (busy) return;
    setBusy(true);
    setError("");
    try {
      switch (kind) {
        case "Create job":
          if (!name.trim()) throw new Error("Enter a job name.");
          const created = await api.create(name.trim());
          refresh("Job #" + created.id + " created.", true);
          break;
        case "Delete job":
          await api.remove(job.id);
          refresh("Job deleted.", false);
          break;
        case "Update status":
          if (!next) throw new Error("Choose a status.");
          await api.update(job.id, next);
          refresh("Status updated.", false);
          break;
      }
      close();
    } catch (e) {
      if (e instanceof ApiError && [404, 409].includes(e.code)) {
        refresh(
          e.code === 409
            ? "Status conflict. " + e.message + ". Review the refreshed list."
            : "This job no longer exists.",
          false,
        );
        close();
      } else setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }
  return (
    <dialog
      ref={ref}
      aria-labelledby="title"
      onCancel={(e) => {
        e.preventDefault();
        if (!busy) close();
      }}
    >
      <div className="row">
        <h2 id="title">{kind}</h2>
        <button
          className="icon"
          disabled={busy}
          aria-label="Close"
          onClick={close}
        >
          <X />
        </button>
      </div>
      {job && (
        <p className="identity">
          #{job.id} · {job.name}
        </p>
      )}
      {kind === "Status history" ? (
        <History id={job.id} />
      ) : (
        <form
          onSubmit={(e) => {
            e.preventDefault();
            void submit();
          }}
        >
          <fieldset disabled={busy}>
            {kind === "Delete job" && (
              <p>
                This permanently deletes the job and its entire status history.
                This action cannot be undone.
              </p>
            )}
            {kind === "Create job" && (
              <label>
                Job name
                <input
                  required
                  maxLength={255}
                  placeholder="Enter a job name"
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                />
                <small>{name.length} / 255</small>
              </label>
            )}
            {kind === "Update status" && (
              <label>
                Change from {label(job.status)} to
                <select
                  required
                  value={next}
                  onChange={(e) => setNext(e.target.value as Status)}
                >
                  <option value="">Choose a status</option>
                  {transitions[job.status].map((s) => (
                    <option key={s} value={s}>
                      {label(s)}
                    </option>
                  ))}
                </select>
              </label>
            )}
            {error && <p role="alert">{error}</p>}
            <footer>
              <button type="button" onClick={close}>
                Cancel
              </button>
              <button className={kind === "Delete job" ? "danger" : "primary"}>
                {busy ? "Saving…" : kind}
              </button>
            </footer>
          </fieldset>
        </form>
      )}
    </dialog>
  );
}
