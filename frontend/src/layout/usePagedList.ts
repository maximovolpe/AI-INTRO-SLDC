import { useEffect, useState } from 'react'
import { ApiError } from '../api/errors'
import type { PageResponse } from '../api/types'

/** The visible page number (1-based) from `?page=`; anything that is not a positive integer means the first page. */
export function pageNumberFrom(params: URLSearchParams): number {
  const raw = params.get('page')
  if (raw === null || !/^\d+$/.test(raw)) return 1
  const parsed = Number(raw)
  return Number.isSafeInteger(parsed) && parsed >= 1 ? parsed : 1
}

/** The problem detail of an `ApiError`, or `fallback` for anything else. */
export function errorMessage(error: unknown, fallback = 'Something went wrong. Please try again.'): string {
  return error instanceof ApiError ? error.message : fallback
}

/** Loads one page; a new function identity (e.g. from `useCallback` with new filters) means a new request. */
export type PageLoader<T> = (signal: AbortSignal) => Promise<PageResponse<T>>

type LoadResult<T> =
  | { load: PageLoader<T>; reloadCount: number; page: PageResponse<T> }
  | { load: PageLoader<T>; reloadCount: number; error: string }

export interface PagedList<T> {
  /** The page to show: the latest one that loaded, kept while the next one loads so the table does not flicker. */
  page: PageResponse<T> | null
  loading: boolean
  error: string | null
  reload: () => void
}

/**
 * Runs `load` whenever its identity changes or `reload` is called, aborting the previous request. State is only set in
 * the promise callbacks (no synchronous `setState` in the effect), and `loading` is derived from whether the stored
 * result belongs to the current request.
 */
export function usePagedList<T>(load: PageLoader<T>, fallbackError: string): PagedList<T> {
  const [reloadCount, setReloadCount] = useState(0)
  const [result, setResult] = useState<LoadResult<T> | null>(null)
  const [lastPage, setLastPage] = useState<PageResponse<T> | null>(null)

  useEffect(() => {
    const controller = new AbortController()
    load(controller.signal).then(
      (page) => {
        setResult({ load, reloadCount, page })
        setLastPage(page)
      },
      (error: unknown) => {
        if (controller.signal.aborted) return
        setResult({ load, reloadCount, error: errorMessage(error, fallbackError) })
      },
    )
    return () => {
      controller.abort()
    }
  }, [load, reloadCount, fallbackError])

  const current = result !== null && result.load === load && result.reloadCount === reloadCount ? result : null
  const error = current !== null && 'error' in current ? current.error : null
  return {
    page: error === null ? lastPage : null,
    loading: current === null,
    error,
    reload: () => {
      setReloadCount((count) => count + 1)
    },
  }
}
