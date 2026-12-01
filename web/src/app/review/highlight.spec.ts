import { findQuote, segments } from './highlight';

const ROW = ' R-2     07 41 13    Panel ridge cap                         Galvalume steel    24      PVDF Zinc Gray   310      LF';
const PAGE = `PART 3 - BID QUANTITY SCHEDULE\n${ROW}\n R-3     07 41 13    Eave trim`;

describe('findQuote', () => {
  it('finds a quote whose spacing differs from the page', () => {
    const range = findQuote(PAGE, 'R-2 07 41 13 Panel ridge cap Galvalume steel 24 PVDF Zinc Gray 310 LF')!;
    expect(range.exact).toBe(true);
    expect(PAGE.slice(range.start, range.end)).toBe(ROW.trim());
  });

  it('treats punctuation in the quote as text, not as a pattern', () => {
    const text = 'Finish: Kynar 500 (PVDF), color Zinc Gray. Cost is $4.50 [approx].';
    expect(findQuote(text, 'Kynar 500 (PVDF), color')!.exact).toBe(true);
    expect(findQuote(text, '$4.50 [approx].')!.exact).toBe(true);
    expect(findQuote(text, 'Kynar 500 .PVDF., color')).toBeNull();
  });

  it('falls back to the longest run of words when the quote is only partly on the page', () => {
    const range = findQuote(PAGE, 'R-2 07 41 13 Panel ridge cap Galvalume steel 24 PVDF Zinc Gray 3100 LF')!;
    expect(range.exact).toBe(false);
    expect(PAGE.slice(range.start, range.end)).toMatch(/^R-2 .*Zinc Gray$/);
  });

  it('returns nothing for text that is not there', () => {
    expect(findQuote(PAGE, 'Box gutters 6 in. with downspouts 280 LF')).toBeNull();
    expect(findQuote(PAGE, '   ')).toBeNull();
  });
});

describe('segments', () => {
  it('returns the whole text unmarked when nothing is selected', () => {
    expect(segments('abc', null)).toEqual({ parts: [{ text: 'abc', marked: false }], found: false, exact: false });
  });

  it('splits around exact offsets, as a search hit gives them', () => {
    const result = segments('one two three', { page: 1, start: 4, end: 7, label: 'hit' });
    expect(result.parts).toEqual([
      { text: 'one ', marked: false },
      { text: 'two', marked: true },
      { text: ' three', marked: false },
    ]);
    expect(result.found).toBe(true);
  });

  it('splits around a quote, and says so when the quote is missing', () => {
    expect(segments(PAGE, { page: 1, quote: 'Panel ridge cap', label: 'item' }).parts[1]).toEqual({ text: 'Panel ridge cap', marked: true });
    expect(segments(PAGE, { page: 1, quote: 'Box gutters 6 in.', label: 'item' }).found).toBe(false);
  });

  it('keeps offsets inside the text and never rebuilds it differently', () => {
    const result = segments('short', { page: 1, start: 2, end: 99, label: 'hit' });
    expect(result.parts.map((p) => p.text).join('')).toBe('short');
    expect(result.parts.at(-1)).toEqual({ text: 'ort', marked: true });
  });
});
