import { ApiError, NETWORK_ERROR_STATUS, toApiError } from './errors'
import { clearSession, readSession } from './session'

export type QueryValue = string | number | boolean | null | undefined

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'DELETE'
  query?: Record<string, QueryValue>
  /** Sent as JSON, or as multipart when it is `FormData`. */
  body?: unknown
  signal?: AbortSignal
  /** `false` for the public login call: no bearer header, and a 401 there is a wrong password, not an expired session. */
  authenticated?: boolean
  /** Uses this token instead of the stored session; only the login flow needs it, before the session is stored. */
  token?: string
  /** `'blob'` returns the raw body of a 2xx answer (images); errors are still parsed as problem+json. */
  responseType?: 'json' | 'blob'
}

/** Builds `/api/...?a=1` against the page origin; empty query values are left out so optional filters stay optional. */
export function buildUrl(path: string, query: Record<string, QueryValue> = {}): string {
  const url = new URL(path, window.location.origin)
  for (const [key, value] of Object.entries(query)) {
    if (value === undefined || value === null || value === '') continue
    url.searchParams.append(key, String(value))
  }
  return url.toString()
}

/**
 * The only place that talks HTTP. It adds the bearer token, turns every non-2xx answer into an `ApiError` (problem+json
 * parsed, including field errors), and ends the session on a 401 of an authenticated call so the UI returns to the login.
 * Response bodies are not validated at runtime: the types are hand-written mirrors of the backend DTOs.
 */
export async function apiRequest<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const { method = 'GET', query, body, signal, authenticated = true, token, responseType = 'json' } = options
  const headers = new Headers({
    Accept: responseType === 'blob' ? '*/*' : 'application/json, application/problem+json',
  })

  const bearer = authenticated ? (token ?? readSession()?.token) : undefined
  if (bearer !== undefined) headers.set('Authorization', `Bearer ${bearer}`)

  let payload: BodyInit | undefined
  if (body instanceof FormData) {
    payload = body
  } else if (body !== undefined) {
    headers.set('Content-Type', 'application/json')
    payload = JSON.stringify(body)
  }

  let response: Response
  try {
    response = await fetch(buildUrl(path, query), { method, headers, body: payload, signal })
  } catch (error) {
    if (error instanceof DOMException && error.name === 'AbortError') throw error
    throw new ApiError(NETWORK_ERROR_STATUS)
  }

  if (!response.ok) {
    if (response.status === 401 && authenticated) clearSession()
    throw await toApiError(response)
  }
  if (response.status === 204) return undefined as T
  if (responseType === 'blob') return (await response.blob()) as T
  const contentType = response.headers.get('Content-Type') ?? ''
  if (!/json/i.test(contentType)) return undefined as T
  const data: unknown = await response.json()
  return data as T
}

export function apiGet<T>(path: string, query?: Record<string, QueryValue>, signal?: AbortSignal): Promise<T> {
  return apiRequest<T>(path, { query, signal })
}

export function apiPost<T>(path: string, body?: unknown): Promise<T> {
  return apiRequest<T>(path, { method: 'POST', body })
}

export function apiPut<T>(path: string, body?: unknown): Promise<T> {
  return apiRequest<T>(path, { method: 'PUT', body })
}

export function apiDelete(path: string, query?: Record<string, QueryValue>): Promise<void> {
  return apiRequest<undefined>(path, { method: 'DELETE', query })
}
