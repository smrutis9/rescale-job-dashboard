import { readFileSync } from "node:fs";
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { StreamableHTTPClientTransport } from "@modelcontextprotocol/sdk/client/streamableHttp.js";

export async function withMcp(check) {
  const token =
    process.env.MCP_TOKEN ||
    readFileSync(new URL("../.mcp-token", import.meta.url), "utf8").trim();
  const transport = new StreamableHTTPClientTransport(
    new URL("http://127.0.0.1:8081/mcp"),
    {
      requestInit: {
        headers: { Authorization: "Bearer " + token },
        redirect: "error",
      },
    },
  );
  const client = new Client({ name: "rescale-local-check", version: "1" });
  try {
    await client.connect(transport);
    await check(async (name, args) => {
      const result = await client.callTool({ name, arguments: args });
      if (result.isError) throw new Error(name + " failed");
      return JSON.parse(result.content[0].text);
    });
  } finally {
    await client.close();
  }
}
