import { chromium } from "playwright-core";
import { randomUUID } from "node:crypto";
import assert from "node:assert/strict";

const browser = await chromium.launch({ channel: "chrome" });
const page = await browser.newPage({
  baseURL: "http://127.0.0.1:3000",
  timezoneId: "UTC",
});
page.setDefaultTimeout(10000);
const path = "/api/jobs";
const prefix = randomUUID();
const jobs = [];
const rows = page.locator("tbody strong");
const sort = page.getByLabel("Sort jobs");
const click = (name) => page.getByRole("button", { name, exact: true }).click();
try {
  for (let i = 11; i >= 0; i--) {
    const response = await page.request.post(path, {
      data: { name: prefix + "-" + String(i).padStart(2, "0") },
    });
    assert.equal(response.status(), 201);
    jobs.push(await response.json());
  }
  const failed = jobs[4];
  assert.equal(
    (
      await page.request.patch(path + "/" + failed.id, {
        data: { status: "FAILED" },
      })
    ).status(),
    200,
  );
  await page.goto("/");
  const searched = page.waitForResponse(
    (r) => new URL(r.url()).searchParams.get("search") === prefix,
  );
  await page.getByLabel("Search jobs by name").fill(prefix);
  await searched;
  await rows.first().filter({ hasText: jobs[11].name }).waitFor();
  await sort.selectOption("name:desc");
  await rows.first().filter({ hasText: jobs[0].name }).waitFor();
  await sort.selectOption("name:asc");
  await page.getByText(jobs[11].name, { exact: true }).waitFor();
  const names = jobs.map((job) => job.name).sort();
  assert.deepEqual(await rows.allTextContents(), names.slice(0, 10));
  await click("Next");
  await page.getByText(jobs[0].name, { exact: true }).waitFor();
  assert.deepEqual(await rows.allTextContents(), names.slice(10));
  await click("Previous");
  await page.getByText(jobs[11].name, { exact: true }).waitFor();
  await sort.selectOption("status:asc");
  await rows.first().filter({ hasText: failed.name }).waitFor();
  await sort.selectOption("createdAt:asc");
  await rows.first().filter({ hasText: jobs[0].name }).waitFor();
  await page.getByLabel("Filter by status").selectOption("FAILED");
  await rows.first().filter({ hasText: failed.name }).waitFor();
  const date = failed.createdAt.slice(0, 10);
  await page.getByLabel("Through").fill("2000-01-01");
  await page.getByText("No matching jobs").waitFor();
  await page.getByLabel("Through").fill(date);
  await page.getByLabel("Created from").fill(date);
  await page.getByText(failed.name, { exact: true }).waitFor();
  assert.deepEqual(await rows.allTextContents(), [failed.name]);
  await page.setViewportSize({ width: 375, height: 800 });
  assert(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  );
  console.log(
    "Verified global sorting, cursor navigation, combined filters and mobile layout",
  );
} finally {
  for (const job of jobs) await page.request.delete(path + "/" + job.id);
  await browser.close();
}
