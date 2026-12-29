/**
 * Cuts an RSS/RDF/Atom document down to its first `keep` entries before the XML
 * parser sees it: parsing every entry of a 300-item feed to serve at most 60
 * dominated the Worker's CPU time.
 */

// Literals only, so scanning stays linear. CDATA and comments are matched to skip
// a closing tag quoted inside them.
const MARKERS = /<!\[CDATA\[|<!--|<\/(?:item|entry)>/g;
const DATE_TAG = /<(?:pubDate|published|updated|dc:date)>([^<]*)</g;

export interface CutFeed {
  /** The document with every entry after the `keep`th removed. */
  xml: string;
  /** Newest date among the removed entries, or null when one of them has no readable date. */
  newestDropped: number | null;
}

/** Returns null when there is nothing to cut or the input is not XML. */
export function cutFeed(input: string, keep: number): CutFeed | null {
  if (!/^\s*</.test(input)) return null;
  const markers = new RegExp(MARKERS);
  let count = 0;
  let cutAt = -1;
  let lastEnd = -1;
  for (let m = markers.exec(input); m; m = markers.exec(input)) {
    if (m[0] === "<![CDATA[" || m[0] === "<!--") {
      const close = m[0] === "<!--" ? "-->" : "]]>";
      const end = input.indexOf(close, markers.lastIndex);
      if (end === -1) return null;
      markers.lastIndex = end + close.length;
      continue;
    }
    count++;
    lastEnd = markers.lastIndex;
    if (count === keep) cutAt = lastEnd;
  }
  if (count <= keep) return null;

  let newest = -Infinity;
  let dated = 0;
  for (const [, raw] of input.slice(cutAt, lastEnd).matchAll(DATE_TAG)) {
    const time = Date.parse(raw.trim());
    if (Number.isNaN(time)) continue;
    newest = Math.max(newest, time);
    dated++;
  }
  return {
    xml: input.slice(0, cutAt) + input.slice(lastEnd),
    newestDropped: dated >= count - keep ? newest : null,
  };
}
