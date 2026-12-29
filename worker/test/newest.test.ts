import { afterEach, describe, expect, it, vi } from "vitest";
import { handleFeeds, parseFeed, parseNewest } from "../src/index";

const day = (n: number) => new Date(Date.UTC(2026, 0, n)).toUTCString();
const item = (n: number, body = "") =>
  `<item><title>t${n}</title><link>https://x.test/${n}</link><pubDate>${day(n)}</pubDate>${body}</item>`;
const rss = (items: string[]) => `<?xml version="1.0"?><rss version="2.0"><channel><title>X</title>${items.join("")}</channel></rss>`;
const range = (from: number, to: number) =>
  Array.from({ length: Math.abs(to - from) + 1 }, (_, i) => from + (to > from ? i : -i));
const links = (xml: string) => parseNewest(xml, 3).map((it) => it.link.split("/").pop());

describe("parseNewest", () => {
  it("stops at `keep` entries of a newest-first feed", () => {
    expect(links(rss(range(9, 1).map((n) => item(n))))).toEqual(["9", "8", "7"]);
  });

  it("parses everything when a later entry is newer (oldest-first, unsorted)", () => {
    expect(links(rss(range(1, 9).map((n) => item(n))))).toHaveLength(9);
    expect(links(rss([9, 8, 7, 1, 30].map((n) => item(n))))).toHaveLength(5);
  });

  it("parses everything when a date is missing", () => {
    const undated = `<item><title>u</title><link>https://x.test/u</link></item>`;
    expect(links(rss([item(9), undated, item(7), item(6)]))).toHaveLength(4);
    expect(links(rss([item(9), item(8), item(7), undated]))).toHaveLength(4);
  });

  it("parses everything when the kept entries collapse below `keep`", () => {
    expect(links(rss([item(9), item(9), item(8), item(7), item(6)]))).toHaveLength(5);
  });

  it("does not count a closing tag quoted in CDATA or a comment", () => {
    const quoted = "<description><![CDATA[a </item> b]]></description><!-- </item> -->";
    const xml = rss([item(9, quoted), item(8), item(7), item(6)]);
    expect(parseNewest(xml, 3)).toEqual(parseFeed(xml).slice(0, 3));
  });

  it("needs a readable date on every dropped entry, not one per entry on average", () => {
    const twice = item(1, `<updated>${day(2)}</updated>`);
    const newer = (tag: string) => `<item><title>n</title><link>https://x.test/n</link>${tag}</item>`;
    const top = [item(9), item(8), item(7)];
    for (const tag of [
      `<pubDate><![CDATA[${day(30)}]]></pubDate>`,
      `<pubDate >${day(30)}</pubDate>`,
      `<a10:updated xmlns:a10="a">${new Date(day(30)).toISOString()}</a10:updated>`,
    ]) {
      expect(links(rss([...top, twice, newer(tag)]))).toHaveLength(5);
    }
    expect(links(rss([...top, twice, newer("<pubDate>soon</pubDate>")]))).toHaveLength(5);
  });

  it("cuts Atom and leaves JSON Feed alone", () => {
    const atom = `<?xml version="1.0"?><feed xmlns="http://www.w3.org/2005/Atom"><title>A</title>${range(9, 1)
      .map((n) => `<entry><title>t${n}</title><link href="https://x.test/${n}"/><updated>2026-01-0${n}T00:00:00Z</updated></entry>`)
      .join("")}</feed>`;
    const json = JSON.stringify({
      version: "https://jsonfeed.org/version/1.1",
      title: "J",
      items: range(9, 1).map((n) => ({ id: `${n}`, url: `https://x.test/${n}`, title: `t${n}`, content_html: "</item>" })),
    });
    expect(links(atom)).toEqual(["9", "8", "7"]);
    expect(links(json)).toHaveLength(9);
  });
});

describe("merge", () => {
  afterEach(() => vi.unstubAllGlobals());

  it("keeps the newest copy of a link shared by two feeds, whatever the request order", async () => {
    vi.stubGlobal("caches", { default: { match: async () => undefined, put: async () => undefined } });
    const feed = (date: string) =>
      rss([`<item><title>${date}</title><link>https://x.test/same</link><pubDate>${date}</pubDate></item>`]);
    vi.stubGlobal("fetch", vi.fn(async (input: RequestInfo | URL) =>
      new Response(feed(String(input).includes("old") ? day(1) : day(2)))));
    const ctx = { waitUntil: () => {} } as unknown as ExecutionContext;
    for (const feeds of ["https://old.test/f,https://new.test/f", "https://new.test/f,https://old.test/f"]) {
      const url = new URL(`https://worker.test/?feeds=${feeds}`);
      const body = await (await handleFeeds(new Request(url), url, {}, ctx)).json() as { items: { title: string }[] };
      expect(body.items.map((it) => it.title)).toEqual([day(2)]);
    }
  });
});

describe("parsed-item cache", () => {
  afterEach(() => vi.unstubAllGlobals());

  it("serves an unchanged large feed from the cache", async () => {
    const store = new Map<string, string>();
    vi.stubGlobal("caches", {
      default: {
        match: async (req: Request) => (store.has(req.url) ? new Response(store.get(req.url)) : undefined),
        put: async (req: Request, res: Response) => void store.set(req.url, await res.text()),
      },
    });
    const xml = rss([item(9, `<description>${"x".repeat(40_000)}</description>`)]);
    vi.stubGlobal("fetch", vi.fn(async () => new Response(xml)));
    const run = async (limit: number) => {
      const waits: Promise<unknown>[] = [];
      const ctx = { waitUntil: (p: Promise<unknown>) => void waits.push(p) } as unknown as ExecutionContext;
      const url = new URL(`https://worker.test/?feeds=https://big.test/feed&limit=${limit}`);
      const res = await handleFeeds(new Request(url), url, {}, ctx);
      await Promise.all(waits);
      return res.json() as Promise<{ items: unknown[] }>;
    };

    const first = await run(1);
    const parsedKey = [...store.keys()].find((k) => k.includes("/__parsed/"));
    expect(parsedKey).toBeDefined();

    store.set(parsedKey!, JSON.stringify([]));
    expect(first.items).toHaveLength(1);
    expect((await run(2)).items).toHaveLength(0);
  });
});
