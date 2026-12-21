import { http, HttpResponse } from 'msw'
import type { ProblemDetail } from '../api/errors'
import type { CurrentUser } from '../api/session'

/** Logins known to the default handlers; payloads follow the backend's `LoginResponse` and `CurrentUserResponse`. */
export const TEST_USERS: Record<'admin' | 'mechanic' | 'customer', CurrentUser & { password: string }> = {
  admin: { username: 'admin', password: 'dev-admin-password', role: 'ADMIN', accountId: 1, employeeId: 1, customerId: null },
  mechanic: { username: 'mike', password: 'mechanic-pass', role: 'MECHANIC', accountId: 2, employeeId: 2, customerId: null },
  customer: { username: 'carla', password: 'customer-pass', role: 'CUSTOMER', accountId: 3, employeeId: null, customerId: 7 },
}

export function tokenFor(username: string): string {
  return `test-token-${username}`
}

/** A problem+json response shaped like the backend's `ApiExceptionHandler` output. */
export function problem(status: number, body: ProblemDetail): HttpResponse<ProblemDetail> {
  return HttpResponse.json(
    { status, instance: '/api/test', requestId: 'req-test', ...body },
    { status, headers: { 'Content-Type': 'application/problem+json' } },
  )
}

/** The backend's answer to a wrong password, an unknown user or a missing or invalid token (all identical). */
export function unauthenticated(): HttpResponse<ProblemDetail> {
  return problem(401, {
    type: 'urn:car-repair:problem:unauthenticated',
    title: 'Authentication required',
    detail: 'Authentication is required to access this resource.',
  })
}

function findUserByToken(authorization: string | null): CurrentUser | undefined {
  const user = Object.values(TEST_USERS).find((candidate) => authorization === `Bearer ${tokenFor(candidate.username)}`)
  if (user === undefined) return undefined
  const { password: _password, ...rest } = user
  return rest
}

export const handlers = [
  http.post('/api/auth/login', async ({ request }) => {
    const body: unknown = await request.json()
    const { username, password } = (typeof body === 'object' && body !== null ? body : {}) as Record<string, unknown>
    const user = Object.values(TEST_USERS).find((candidate) => candidate.username === username)
    if (user === undefined || user.password !== password) return unauthenticated()
    return HttpResponse.json({
      accessToken: tokenFor(user.username),
      tokenType: 'Bearer',
      expiresIn: 3600,
      username: user.username,
      role: user.role,
    })
  }),
  http.get('/api/auth/me', ({ request }) => {
    const user = findUserByToken(request.headers.get('Authorization'))
    return user === undefined ? unauthenticated() : HttpResponse.json(user)
  }),
]
