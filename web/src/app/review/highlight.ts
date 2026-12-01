/** What to mark on a page: exact offsets (a search hit) or a quote to look for (a takeoff item, a citation). */
export type Highlight = { page: number; start: number; end: number; label: string } | { page: number; quote: string; label: string };

export interface Segment {
  text: string;
  marked: boolean;
}

const escape = (token: string) => token.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

/**
 * Finds a quote in page text, ignoring differences in whitespace: the model copies a schedule row
 * with single spaces, while the page has the row's column spacing. If the whole quote is not
 * there, the longest run of its words from the start or the end is used, so a partly wrong quote
 * still shows the reader where to look.
 */
export function findQuote(text: string, quote: string): { start: number; end: number; exact: boolean } | null {
  const tokens = quote.trim().split(/\s+/).filter(Boolean);
  const search = (part: string[]) => {
    if (!part.length) return null;
    const match = new RegExp(part.map(escape).join('\\s+'), 'i').exec(text);
    return match ? { start: match.index, end: match.index + match[0].length } : null;
  };
  const whole = search(tokens);
  if (whole) return { ...whole, exact: true };
  for (let keep = tokens.length - 1; keep >= 3; keep--) {
    const partial = search(tokens.slice(0, keep)) ?? search(tokens.slice(tokens.length - keep));
    if (partial) return { ...partial, exact: false };
  }
  return null;
}

/** Splits page text into the pieces before, inside and after the highlight. */
export function segments(text: string, highlight: Highlight | null): { parts: Segment[]; found: boolean; exact: boolean } {
  if (!highlight) return { parts: [{ text, marked: false }], found: false, exact: false };
  const range =
    'quote' in highlight
      ? findQuote(text, highlight.quote)
      : { start: Math.max(0, highlight.start), end: Math.min(text.length, highlight.end), exact: true };
  if (!range || range.end <= range.start) return { parts: [{ text, marked: false }], found: false, exact: false };
  return {
    parts: [
      { text: text.slice(0, range.start), marked: false },
      { text: text.slice(range.start, range.end), marked: true },
      { text: text.slice(range.end), marked: false },
    ].filter((part) => part.text.length > 0),
    found: true,
    exact: range.exact,
  };
}
