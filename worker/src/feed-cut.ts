/**
 * Cuts a feedseek Atom document down to its first `keep` entries before the XML
 * parser sees it: parsing every entry of a 300-item feed to serve at most 60
 * dominated the Worker's CPU time.
 *
 * Only for feeds from our own generator: string splitting is not an XML parser.
 * Anything unexpected returns null, and the caller parses the whole document.
 */

const PUBLISHED = /<published>([^<]*)<\/published>/g;
const ENTRY_START = /^\s*<entry>/;
const END = "</entry>";

export interface CutFeed {
  /** The document with every entry after the `keep`th removed. */
  xml: string;
  /** Newest publication time among the removed entries. */
  newestDropped: number;
}

export function cutFeed(input: string, keep: number): CutFeed | null {
  // Either could hide a closing tag or a date.
  if (input.includes("<!--") || input.includes("<![CDATA[")) return null;
  const entries = input.split(END);
  const tail = entries.pop() ?? "";
  if (entries.length <= keep) return null;

  let newestDropped = -Infinity;
  for (const entry of entries.slice(keep)) {
    const dates = [...entry.matchAll(PUBLISHED)];
    const time = dates.length === 1 ? Date.parse(dates[0]?.[1] ?? "") : NaN;
    // The start check rejects feed metadata sitting between two entries.
    if (Number.isNaN(time) || !ENTRY_START.test(entry)) return null;
    newestDropped = Math.max(newestDropped, time);
  }
  return { xml: entries.slice(0, keep).join(END) + END + tail, newestDropped };
}
