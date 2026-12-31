import { withMcp } from "./mcp.mjs";

// Print only the fields needed to review the 24-hour skill example.
await withMcp(async (call) => {
  const summary = await call("get_job_summary", { hours: 24 });
  console.log(JSON.stringify(summary));
  if (!summary.failed) return;
  const { items } = await call("list_jobs", {
    status: "FAILED",
    sort: "desc",
    limit: 5,
  });
  console.log(
    "Sample IDs",
    items.map((job) => job.id),
  );
  // Inspect both ends of the ID sample without assuming IDs imply event order.
  const selected = new Set([items[0], items[1], items.at(-1)]);
  for (const job of selected) {
    if (!job) continue;
    const events = await call("get_job_history", { jobId: job.id, limit: 5 });
    console.log(
      job.id,
      JSON.stringify(
        events.map(({ timestamp, status }) => [timestamp, status]),
      ),
    );
  }
});
