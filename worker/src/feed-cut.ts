/**
 * Cuts an RSS/RDF/Atom document down to its first `keep` entries before the XML
 * parser sees it: parsing every entry of a 300-item feed to serve at most 60
 * dominated the Worker's CPU time.
 */

// Literals only, so scanning stays linear. CDATA and comments are matched to skip
// a closing tag quoted inside them.
const MARKERS = /<!\[CDATA\[|<!--|<\/(?:item|entry)>/g;
// Wider than what the parser reads: an extra match only makes the cut more careful.
const DATE_TAG = /<(?:[\w-]+:)?(?:pubDate|published|updated|modified|issued|date)(?:\s[^<>]*)?>/gi;

export interface CutFeed {
  /** The document with every entry after the `keep`th removed. */
  xml: string;
  /** Newest date among the removed entries, or null when one of them lacks a readable date. */
  newestDropped: number | null;
}

/** Newest date in one entry, or null if it has none or any of them cannot be read. */
function entryDate(entry: string): number | null {
  let newest: number | null = null;
  for (const tag of entry.matchAll(DATE_TAG)) {
    const start = tag.index + tag[0].length;
    const cdata = entry.startsWith("<![CDATA[", start);
    const from = cdata ? start + 9 : start;
    const to = entry.indexOf(cdata ? "]]>" : "<", from);
    const time = Date.parse(entry.slice(from, to === -1 ? from : to).trim());
    if (Number.isNaN(time)) return null;
    newest = Math.max(newest ?? time, time);
  }
  return newest;
}

/** Returns null when there is nothing to cut or the input is not XML. */
export function cutFeed(input: string, keep: number): CutFeed | null {
  if (!/^\s*</.test(input)) return null;
  const markers = new RegExp(MARKERS);
  const ends: number[] = [];
  for (let m = markers.exec(input); m; m = markers.exec(input)) {
    if (m[0] === "<![CDATA[" || m[0] === "<!--") {
      const close = m[0] === "<!--" ? "-->" : "]]>";
      const end = input.indexOf(close, markers.lastIndex);
      if (end === -1) return null;
      markers.lastIndex = end + close.length;
      continue;
    }
    ends.push(markers.lastIndex);
  }
  if (ends.length <= keep) return null;

  let newestDropped: number | null = -Infinity;
  for (let i = keep; i < ends.length; i++) {
    const time = entryDate(input.slice(ends[i - 1], ends[i]));
    if (time === null) {
      newestDropped = null;
      break;
    }
    newestDropped = Math.max(newestDropped, time);
  }
  return { xml: input.slice(0, ends[keep - 1]) + input.slice(ends[ends.length - 1]), newestDropped };
}
