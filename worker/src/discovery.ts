const guide = "https://github.com/travnie/Kanarek";
const json = (schema: object) => ({ "application/json": { schema } });
const text = { type: "string" };
const object = { type: "object" };
const strings = (maxItems: number) => ({ type: "array", items: text, maxItems });
const query = (name: string, schema: object = text, required = false) => ({ name, in: "query", required, schema });
const url = query("url", { ...text, format: "uri" }, true);
const limit = (maximum: number) => query("limit", { type: "integer", minimum: 1, maximum, default: 20 });
const bearer = [{ deviceToken: [] }];

function read(operationId: string, summary: string, parameters: object[] = [], content: object = json(object)) {
  return { get: { operationId, summary, parameters, responses: {
    200: { description: summary, content },
    default: { description: "Invalid request or unavailable source", content: json(object) },
  } } };
}

function state(operationId: string, summary: string, body?: object, empty = false) {
  return {
    operationId, summary, security: bearer,
    ...(body ? { requestBody: { required: true, content: json(body) } } : {}),
    responses: {
      ...(empty ? { 204: { description: "Updated" } } : { 200: { description: summary, content: json(object) } }),
      400: { description: "Invalid input" }, 401: { description: "Device token required" },
      503: { description: "State backend unavailable" },
    },
  };
}

type Caps = {
  feeds: number; items: number; logos: number; stations: number; delta: number; subs: number;
};

const paths = { api: "/openapi.json", catalog: "/.well-known/api-catalog", guide: "/llms.txt", robots: "/robots.txt" };
const discoveryPaths = new Set(Object.values(paths));

export function isDiscoveryPath(path: string) {
  return discoveryPaths.has(path);
}

export function discoveryDocuments(caps: Caps) {
  // Public domain, workers.dev and local aliases. Bounded even under host churn.
  const cache = new Map<string, ReturnType<typeof buildDocuments>>();
  return (url: URL, method: string) => {
    if ((method !== "GET" && method !== "HEAD") || !isDiscoveryPath(url.pathname)) return null;
    let docs = cache.get(url.origin);
    if (!docs) {
      docs = buildDocuments(url.origin, caps);
      const oldest = cache.keys().next();
      if (cache.size >= 4 && !oldest.done) cache.delete(oldest.value);
      cache.set(url.origin, docs);
    }
    const doc = docs.get(url.pathname);
    if (!doc) return null;
    return new Response(method === "HEAD" ? null : doc[1], { headers: {
      "content-type": doc[0] + "; charset=utf-8", "access-control-allow-origin": "*",
      "access-control-expose-headers": "Link", "cache-control": "public, max-age=600",
      "x-content-type-options": "nosniff", link: '</.well-known/api-catalog>; rel="api-catalog"',
    } });
  };
}

function buildDocuments(origin: string, caps: Caps) {
  const atom = { "application/atom+xml": { schema: text } };
  const ids = strings(caps.delta);
  const api = {
    openapi: "3.1.0", servers: [{ url: origin }],
    info: { title: "Kanarek", version: "1.0.0", description: "News, radio, IPTV logos and optional device sync." },
    externalDocs: { url: guide },
    components: { securitySchemes: { deviceToken: { type: "http", scheme: "bearer", description: "Private device token" } } },
    paths: {
      "/": read("mergeFeeds", "Merge selected feeds or the default set", [
        { ...query("feeds", { ...strings(caps.feeds), items: { ...text, format: "uri" } }), style: "form", explode: false },
        limit(caps.items), query("format", { ...text, enum: ["json", "atom", "rss", "jsonfeed"], default: "json" }),
      ], { ...json(object), ...atom, "application/rss+xml": { schema: text }, "application/feed+json": { schema: object } }),
      "/health": read("kanarekHealth", "Check service availability"),
      "/discover": read("discoverFeeds", "Find native feed links on a public page", [url]),
      "/scrape": read("extractFeed", "Extract an Atom feed with an optional CSS item selector", [url, query("item")], atom),
      "/article": read("extractArticle", "Read an article from a configured publisher when enabled", [url]),
      "/stations/search": read("findStations", "Find stations by at least one of q, country or tag", [
        query("q"), query("country"), query("tag"), limit(caps.stations),
      ]),
      "/logos": read("findLogos", "Look up IPTV logos by channel ID", [
        { ...query("ids", strings(caps.logos), true), style: "form", explode: false },
      ]),
      "/state/read": {
        get: state("getReadState", "List read item IDs"),
        post: state("updateReadState", "Apply read and unread IDs", { ...object, properties: { add: ids, remove: ids } }, true),
      },
      "/state/subs": {
        get: state("getSubscriptions", "List device subscriptions"),
        put: state("replaceSubscriptions", "Replace the device subscription list", {
          ...object, required: ["feeds"], properties: { feeds: strings(caps.subs) },
        }),
      },
      "/pair": { post: state("createPairingCode", "Issue a short-lived, single-use device pairing code") },
      "/pair/{code}": { get: {
        operationId: "claimPairingCode", summary: "Consume a private pairing code once. Never share the response.",
        "x-openai-isConsequential": true,
        parameters: [{ name: "code", in: "path", required: true, schema: { ...text, pattern: "^[A-Za-z0-9]{6}$", format: "password" } }],
        responses: {
          200: { description: "Private device credential. Do not cache." }, 400: { description: "Invalid code" },
          404: { description: "Expired or unknown code" }, 429: { description: "Too many attempts" },
          503: { description: "State backend unavailable" },
        },
      } },
    },
  };
  const catalog = { linkset: [{
    anchor: origin + "/", "service-desc": [{ href: origin + paths.api, type: "application/json" }],
    "service-doc": [{ href: guide, type: "text/html" }], status: [{ href: origin + "/health", type: "application/json" }],
  }] };
  return new Map([
    [paths.api, ["application/json", JSON.stringify(api)]],
    [paths.catalog, ['application/linkset+json; profile="https://www.rfc-editor.org/info/rfc9727"', JSON.stringify(catalog)]],
    [paths.guide, ["text/plain", "# Kanarek\n\nPublic feed and station discovery. Device state and pairing are private.\n\n- [OpenAPI](" + origin + "/openapi.json)\n- [Project](" + guide + ")\n"]],
    [paths.robots, ["text/plain", "User-agent: *\nAllow: /openapi.json\nAllow: /.well-known/api-catalog\nAllow: /llms.txt\nAllow: /health\nDisallow: /\n"]],
  ]);
}
