// One explicit MCP read per invocation. Never forward arbitrary tool names.
import { withMcp } from "../../e2e/mcp.mjs";
const [name, args] = process.argv.slice(2);
if (
  ![
    "get_job_summary",
    "list_jobs",
    "get_job_details",
    "get_job_history",
  ].includes(name)
)
  throw new Error("Choose a Rescale reporting tool");
await withMcp(async (call) =>
  console.log(JSON.stringify(await call(name, JSON.parse(args)))),
);
