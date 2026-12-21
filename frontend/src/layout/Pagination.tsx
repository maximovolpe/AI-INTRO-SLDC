import type { PageResponse } from '../api/types'

interface PaginationProps {
  /** The visible, 1-based page number. */
  pageNumber: number
  page: PageResponse<unknown>
  loading: boolean
  noun: { one: string; many: string }
  onPage: (pageNumber: number) => void
}

/** Previous / Next controls with "Page X of Y (N items)" for a server-paged list. */
export function Pagination({ pageNumber, page, loading, noun, onPage }: PaginationProps) {
  return (
    <nav aria-label="Pagination" className="pagination">
      <button
        type="button"
        disabled={loading || pageNumber <= 1}
        onClick={() => {
          onPage(pageNumber - 1)
        }}
      >
        Previous
      </button>
      <span>
        Page {pageNumber} of {Math.max(page.totalPages, 1)} ({page.totalElements}{' '}
        {page.totalElements === 1 ? noun.one : noun.many})
      </span>
      <button
        type="button"
        disabled={loading || pageNumber >= page.totalPages}
        onClick={() => {
          onPage(pageNumber + 1)
        }}
      >
        Next
      </button>
    </nav>
  )
}
