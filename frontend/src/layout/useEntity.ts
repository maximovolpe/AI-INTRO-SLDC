import { useEffect, useState } from 'react'
import { errorMessage } from './usePagedList'

type LoadResult<T> = { id: number; value: T } | { id: number; error: string }

export type EntityState<T> = { status: 'loading' } | { status: 'error'; error: string } | { status: 'loaded'; value: T }

/**
 * Loads one entity by id (`get` must be a stable, module-level API call). An id of `null` (not a number in the address)
 * never requests and stays `loading`; callers show "not found" for it themselves.
 */
export function useEntity<T>(
  id: number | null,
  get: (id: number, signal?: AbortSignal) => Promise<T>,
  fallbackError: string,
): EntityState<T> {
  const [result, setResult] = useState<LoadResult<T> | null>(null)

  useEffect(() => {
    if (id === null) return
    const controller = new AbortController()
    get(id, controller.signal).then(
      (value) => {
        setResult({ id, value })
      },
      (error: unknown) => {
        if (controller.signal.aborted) return
        setResult({ id, error: errorMessage(error, fallbackError) })
      },
    )
    return () => {
      controller.abort()
    }
  }, [id, get, fallbackError])

  if (result === null || result.id !== id) return { status: 'loading' }
  return 'error' in result ? { status: 'error', error: result.error } : { status: 'loaded', value: result.value }
}
