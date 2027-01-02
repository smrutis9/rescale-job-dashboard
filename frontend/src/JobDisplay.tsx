import { Clock3, CircleCheck, CircleX, LoaderCircle } from "lucide-react";
import type { Status } from "./api";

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
