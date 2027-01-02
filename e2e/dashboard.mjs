import { chromium } from "playwright-core";
import { randomUUID } from "node:crypto";
import { execFileSync } from "node:child_process";
import assert from "node:assert/strict";
import { withMcp } from "./mcp.mjs";

const browser = await chromium.launch({ channel: "chrome", headless: true });
try {
  const page = await browser.newPage({ baseURL: "http://127.0.0.1:3000" });
  page.setDefaultTimeout(10000);
  const name = "Flow validation " + randomUUID();
  const click = (label) =>
    page.getByRole("button", { name: label, exact: true }).last().click();
  await page.goto("/");
  await click("Create job");
  await page.locator("dialog input").fill(name);
  // Let the server commit, then simulate a lost response before the browser sees it.
  let job;
  await page.route(
    "**/api/jobs",
    async (route) => {
      const committed = await route.fetch();
      assert.equal(committed.status(), 201);
      job = await committed.json();
      await route.abort("timedout");
    },
    { times: 1 },
  );
  await click("Create job");
  await page.locator("dialog [role=alert]").waitFor();
  const id = job.id;
  assert(Number.isSafeInteger(id) && id > 0);
  assert.equal(job.name, name);
  assert.equal(job.status, "PENDING");
  const path = "/api/jobs/" + id;
  let deleted = false;
  try {
    const retry = page.waitForResponse(
      (r) => r.request().method() === "POST" && r.url().endsWith("/api/jobs"),
    );
    await click("Create job");
    const replay = await retry;
    assert.equal(replay.status(), 200);
    assert.deepEqual(await replay.json(), job);
    await page.getByText(name, { exact: true }).waitFor();
    assert.deepEqual(await (await page.request.get(path)).json(), job);
    const stored = execFileSync(
      "docker",
      [
        "compose",
        "exec",
        "-T",
        "db",
        "psql",
        "-U",
        "jobs",
        "-Atc",
        "SELECT name, status_type FROM jobs JOIN job_statuses ON jobs.id=job_id WHERE jobs.id=" +
          id,
      ],
      { encoding: "utf8" },
    );
    assert.equal(stored.trim(), name + "|PENDING");
    await withMcp(async (call) => {
      assert.deepEqual(await call("get_job_details", { jobId: id }), job);
      const history = await call("get_job_history", { jobId: id, limit: 5 });
      assert.equal(history.length, 1);
      assert.equal(history[0].status, job.status);
      assert.equal(history[0].timestamp, job.createdAt);
      await click("Update status for job " + id + ", Pending");
      await page.locator("dialog select").selectOption("RUNNING");
      await click("Update status");
      await page.getByText("Status updated.").waitFor();
      const updated = await call("get_job_history", { jobId: id, limit: 5 });
      assert.deepEqual(
        updated.map((row) => row.status),
        ["RUNNING", "PENDING"],
      );
    });
    await click("History for job " + id);
    await page.locator("dialog li").nth(1).waitFor();
    assert.deepEqual(await page.locator("dialog li .badge").allTextContents(), [
      "Pending",
      "Running",
    ]);
    await page.keyboard.press("Escape");
    await click("Delete job " + id);
    await click("Delete job");
    await page.getByText("Job deleted.").waitFor();
    assert.equal((await page.request.get(path)).status(), 404);
    deleted = true;
    console.log(
      "Verified lost-response retry, UI, REST, PostgreSQL, MCP details and history, and deletion for job",
      id,
    );
  } finally {
    if (!deleted) await page.request.delete(path);
  }
} finally {
  await browser.close();
}
