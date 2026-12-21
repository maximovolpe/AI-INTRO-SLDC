/** Address of the results page: `/search?q=<text>&page=<1-based>` (page 1 is left out). */
export const SEARCH_PATH = '/search'

/** How long the header box waits after the last keystroke before it searches. */
export const SEARCH_DEBOUNCE_MS = 300

/** Results per group and page; the server applies the same page and size to customers and vehicles. */
export const SEARCH_PAGE_SIZE = 10

/**
 * Assumption 18: phones are matched as a prefix of the stored, normalised number, with or without its leading `+`, so
 * a number stored with a country code is not found by its national part alone.
 */
export const PHONE_MATCH_HINT =
  'Phone numbers are matched from the start of the stored number. If a number was saved with a country code ' +
  '(for example +49 30 1234567), type it with the country code; the national part alone (030 1234567) does not find it.'

export function searchPath(text: string, pageNumber = 1): string {
  const params = new URLSearchParams({ q: text.trim() })
  if (pageNumber > 1) params.set('page', String(pageNumber))
  return `${SEARCH_PATH}?${params.toString()}`
}
