import { expect, it } from "vitest";
import worker from "../src/index";

function request(path: string, method = "GET") {
  return worker.fetch(new Request("https://kanarek.bartek.lol" + path, { method }), {}, {} as ExecutionContext);
}

it("returns public metadata before any feed or state access", async () => {
  const links = await (await request("/.well-known/api-catalog")).json<any>();
  const path = new URL(links.linkset[0]["service-desc"][0].href).pathname;
  const response = await request(path + "?feeds=unused");
  expect(response.headers.get("access-control-allow-origin")).toBe("*");
  const spec = await response.json<any>();
  expect(spec.openapi).toBe("3.1.0");
  expect(spec.paths["/"].get.operationId).toBe("mergeFeeds");
  expect(spec.paths["/state/subs"].put.security).toEqual([{ deviceToken: [] }]);
  expect(spec.paths["/pair"].post.security).toEqual([{ deviceToken: [] }]);
  expect((await request(path, "HEAD")).body).toBeNull();
  expect((await request(path, "POST")).status).toBe(405);
  expect(await (await request("/robots.txt")).text()).toContain("Allow: /openapi.json");
  expect(await (await request("/llms.txt")).text()).toContain("Kanarek");
});

it("never substitutes a news list for a missing route", async () => {
  expect((await request("/sitemap.xml")).status).toBe(404);
  expect((await request("/.well-known/ai-catalog.json")).status).toBe(404);
  expect((await request("/health")).status).toBe(200);
});

it("keeps self-hosted API clients on their deployment", async () => {
  for (const origin of [
    "https://kanarek.bartek.lol", "https://news.example.org", "http://localhost:8787",
    "https://example.net", "https://example.com", "https://kanarek.bartek.lol",
  ]) {
    const get = (path: string) => worker.fetch(new Request(origin + path), {}, {} as ExecutionContext);
    const spec = await (await get("/openapi.json")).json<any>();
    const links = await (await get("/.well-known/api-catalog")).json<any>();
    expect(spec.servers[0].url).toBe(origin);
    expect(links.linkset[0]["service-desc"][0].href).toBe(origin + "/openapi.json");
    expect(await (await get("/llms.txt")).text()).toContain(origin + "/openapi.json");
  }
});

it("advertises HEAD only on metadata routes", async () => {
  for (const path of ["/openapi.json", "/.well-known/api-catalog", "/robots.txt", "/llms.txt"]) {
    const preflight = await request(path, "OPTIONS");
    expect(preflight.status).toBe(204);
    expect(preflight.headers.get("access-control-allow-methods")).toBe("GET, HEAD, OPTIONS");
  }
  expect((await request("/health", "OPTIONS")).headers.get("access-control-allow-methods")).not.toContain("HEAD");
  expect((await request("/health", "HEAD")).status).toBe(405);
});
