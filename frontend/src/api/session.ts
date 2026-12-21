import { isRole, type Role } from './types'

/** The signed-in caller as `GET /api/auth/me` describes it (`CurrentUserResponse`). */
export interface CurrentUser {
  username: string
  role: Role
  accountId: number
  employeeId: number | null
  customerId: number | null
}

export interface Session {
  token: string
  /** Epoch milliseconds after which the server rejects the token. */
  expiresAt: number
  user: CurrentUser
}

const STORAGE_KEY = 'car-repair-station.session'

type Listener = (session: Session | null) => void

const listeners = new Set<Listener>()

/** `null` for an absent id (the backend omits or nulls the id that does not apply), `undefined` when malformed. */
function optionalId(value: unknown): number | null | undefined {
  if (value === null || value === undefined) return null
  return typeof value === 'number' ? value : undefined
}

/** Narrows an untrusted `/api/auth/me` body (or a stored copy of it); `null` when it does not match. */
export function parseUser(value: unknown): CurrentUser | null {
  if (typeof value !== 'object' || value === null) return null
  const candidate = value as Record<string, unknown>
  const employeeId = optionalId(candidate.employeeId)
  const customerId = optionalId(candidate.customerId)
  if (
    typeof candidate.username !== 'string' ||
    !isRole(candidate.role) ||
    typeof candidate.accountId !== 'number' ||
    employeeId === undefined ||
    customerId === undefined
  ) {
    return null
  }
  return { username: candidate.username, role: candidate.role, accountId: candidate.accountId, employeeId, customerId }
}

/**
 * The stored session, or `null` when there is none, it is unreadable, or the token has expired. The token lives in
 * `sessionStorage` only, so it ends with the browser tab.
 */
export function readSession(now: number = Date.now()): Session | null {
  let raw: string | null
  try {
    raw = sessionStorage.getItem(STORAGE_KEY)
  } catch {
    return null
  }
  if (raw === null) return null
  try {
    const parsed: unknown = JSON.parse(raw)
    if (typeof parsed !== 'object' || parsed === null) return null
    const candidate = parsed as Record<string, unknown>
    const user = parseUser(candidate.user)
    if (typeof candidate.token !== 'string' || typeof candidate.expiresAt !== 'number' || user === null) {
      return null
    }
    if (candidate.expiresAt <= now) return null
    return { token: candidate.token, expiresAt: candidate.expiresAt, user }
  } catch {
    return null
  }
}

export function writeSession(session: Session): void {
  sessionStorage.setItem(STORAGE_KEY, JSON.stringify(session))
  notify(session)
}

export function clearSession(): void {
  const hadSession = sessionStorage.getItem(STORAGE_KEY) !== null
  sessionStorage.removeItem(STORAGE_KEY)
  if (hadSession) notify(null)
}

/** Subscribes to sign-in and sign-out; returns the unsubscribe function. */
export function onSessionChange(listener: Listener): () => void {
  listeners.add(listener)
  return () => {
    listeners.delete(listener)
  }
}

function notify(session: Session | null): void {
  for (const listener of listeners) listener(session)
}
