import { afterEach, describe, expect, it, vi } from "vitest";
import { handleFeeds, parseFeed, parseNewest } from "../src/index";

const iso = (n: number) => new Date(Date.UTC(2026, 0, n)).toISOString();
const entry = (n: number, extra = "") =>
  `\n  <entry><title>t${n}</title><link href="https://x.test/${n}"/><updated>${iso(n)}</updated><published>${iso(n)}</published>${extra}</entry>`;
const atom = (entries: string[]) =>
  `<?xml version="1.0"?><feed xmlns="http://www.w3.org/2005/Atom"><title>X</title><updated>${iso(9)}</updated>${entries.join("")}\n</feed>`;
const down = (from: number, to: number) => Array.from({ length: from - to + 1 }, (_, i) => entry(from - i));
const parsed = (xml: string) => parseNewest(xml, 3).length;

describe("parseNewest", () => {
  it("stops at `keep` entries of a newest-first feed", () => {
    const xml = atom(down(9, 1));
    expect(parseNewest(xml, 3)).toEqual(parseFeed(xml).slice(0, 3));
  });

  it("parses everything when a later entry is newer than a kept one", () => {
    expect(parsed(atom([...down(9, 7), entry(1), entry(30)]))).toBe(5);
  });

  it("parses everything when a date is missing or unreadable", () => {
    const noDate = `\n  <entry><title>u</title><link href="https://x.test/u"/></entry>`;
    expect(parsed(atom([entry(9), noDate, entry(7), entry(6)]))).toBe(4);
    expect(parsed(atom([...down(9, 7), noDate]))).toBe(4);
    expect(parsed(atom([...down(9, 7), entry(6, "<published>soon</published>")]))).toBe(4);
  });

  it("parses everything when the kept entries collapse below `keep`", () => {
    expect(parsed(atom([entry(9), entry(9), ...down(8, 6)]))).toBe(5);
  });

  it("parses everything when the document is not the generator's shape", () => {
    expect(parsed(atom([...down(9, 6), "<!-- </entry> -->"]))).toBe(4);
    expect(parsed(atom([...down(9, 6), entry(5, "<content><![CDATA[x]]></content>")]))).toBe(5);
    expect(parsed(atom([...down(9, 7), "<title>Late</title>", entry(6)]))).toBe(4);
  });
});

/** Runs handleFeeds against stubbed upstreams and an in-memory Cache API. */
function harness(upstream: (url: string) => string) {
  const store = new Map<string, string>();
  vi.stubGlobal("caches", {
    default: {
      match: async (req: Request) => (store.has(req.url) ? new Response(store.get(req.url)) : undefined),
      put: async (req: Request, res: Response) => void store.set(req.url, await res.text()),
    },
  });
  vi.stubGlobal("fetch", vi.fn(async (input: RequestInfo | URL) => new Response(upstream(String(input)))));
  const run = async (query: string) => {
    const waits: Promise<unknown>[] = [];
    const ctx = { waitUntil: (p: Promise<unknown>) => void waits.push(p) } as unknown as ExecutionContext;
    const url = new URL(`https://worker.test/?${query}`);
    const res = await handleFeeds(new Request(url), url, {}, ctx);
    await Promise.all(waits);
    return res.json() as Promise<{ items: { title: string }[] }>;
  };
  const parsedKeys = () => [...store.keys()].filter((k) => k.includes("/__parsed/"));
  return { store, run, parsedKeys };
}

describe("handleFeeds", () => {
  afterEach(() => vi.unstubAllGlobals());

  it("keeps the newest copy of a link shared by two feeds, whatever the request order", async () => {
    const { run } = harness((url) => atom([entry(url.includes("old") ? 1 : 2).replaceAll(/x\.test\/\d/g, "x.test/same")]));
    for (const feeds of ["https://old.test/f,https://new.test/f", "https://new.test/f,https://old.test/f"]) {
      expect((await run(`feeds=${feeds}`)).items.map((it) => it.title)).toEqual(["t2"]);
    }
  });

  it("cuts feedseek feeds only, and caches the two ways apart", async () => {
    // 61st entry: newer than nothing, so a cut drops it and a full parse keeps it.
    const xml = atom(Array.from({ length: 61 }, (_, i) => entry(100 - i, `<content>${"x".repeat(600)}</content>`)));
    const { store, run, parsedKeys } = harness(() => xml);
    const sizes = () => parsedKeys().map((k) => (JSON.parse(store.get(k)!) as unknown[]).length).sort();

    await run("feeds=https://trvny.github.io/feedseek/pap.xml");
    expect(sizes()).toEqual([60]);
    await run("feeds=https://other.test/feed");
    expect(sizes()).toEqual([60, 61]);
  });

  it("serves an unchanged large feed from the cache", async () => {
    const { store, run, parsedKeys } = harness(() => atom([entry(9, `<content>${"x".repeat(40_000)}</content>`)]));
    expect((await run("feeds=https://big.test/feed&limit=1")).items).toHaveLength(1);
    expect(parsedKeys()).toHaveLength(1);

    store.set(parsedKeys()[0]!, "[]");
    expect((await run("feeds=https://big.test/feed&limit=2")).items).toHaveLength(0);
  });
});
