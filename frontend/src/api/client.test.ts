import { http, HttpResponse } from 'msw'
import { problem, TEST_USERS, tokenFor, unauthenticated } from '../test/handlers'
import { signInAs } from '../test/renderApp'
import { server } from '../test/server'
import { apiDelete, apiGet, apiPost, buildUrl } from './client'
import { ApiError, NETWORK_ERROR_STATUS } from './errors'
import { onSessionChange, readSession } from './session'

describe('client', () => {
  it('sends the stored token as a bearer header and returns the JSON body', async () => {
    signInAs('admin')
    let authorization: string | null = null
    server.use(
      http.get('/api/probe', ({ request }) => {
        authorization = request.headers.get('Authorization')
        return HttpResponse.json({ value: 42 })
      }),
    )

    const body = await apiGet<{ value: number }>('/api/probe')

    expect(body).toEqual({ value: 42 })
    expect(authorization).toBe(`Bearer ${tokenFor(TEST_USERS.admin.username)}`)
  })

  it('sends no authorization header without a session', async () => {
    let authorization: string | null = 'not-called'
    server.use(
      http.get('/api/probe', ({ request }) => {
        authorization = request.headers.get('Authorization')
        return HttpResponse.json({})
      }),
    )

    await apiGet('/api/probe')

    expect(authorization).toBeNull()
  })

  it('converts a problem+json body into an ApiError with its field errors', async () => {
    signInAs('admin')
    server.use(
      http.post('/api/probe', () =>
        problem(400, {
          type: 'urn:car-repair:problem:validation-error',
          title: 'Validation failed',
          detail: 'The request contains invalid fields.',
          errors: [
            { field: 'fullName', message: 'must not be blank' },
            { field: 'phone', message: 'must be a valid phone number' },
          ],
        }),
      ),
    )

    const error = await apiPost('/api/probe', { fullName: '' }).catch((caught: unknown) => caught)

    expect(error).toBeInstanceOf(ApiError)
    const apiError = error as ApiError
    expect(apiError.status).toBe(400)
    expect(apiError.type).toBe('urn:car-repair:problem:validation-error')
    expect(apiError.title).toBe('Validation failed')
    expect(apiError.message).toBe('The request contains invalid fields.')
    expect(apiError.requestId).toBe('req-test')
    expect(apiError.fieldErrors).toEqual([
      { field: 'fullName', message: 'must not be blank' },
      { field: 'phone', message: 'must be a valid phone number' },
    ])
    expect(apiError.fieldError('phone')).toBe('must be a valid phone number')
    expect(apiError.fieldError('email')).toBeUndefined()
    expect(readSession()).not.toBeNull()
  })

  it('logs out on a 401 of an authenticated call', async () => {
    signInAs('mechanic')
    const changes: unknown[] = []
    const unsubscribe = onSessionChange((session) => changes.push(session))
    server.use(http.get('/api/probe', () => unauthenticated()))

    const error = await apiGet('/api/probe').catch((caught: unknown) => caught)
    unsubscribe()

    expect(error).toBeInstanceOf(ApiError)
    expect((error as ApiError).status).toBe(401)
    expect(readSession()).toBeNull()
    expect(sessionStorage.length).toBe(0)
    expect(changes).toEqual([null])
  })

  it('keeps the session on a 403 and reports it as an ApiError', async () => {
    signInAs('mechanic')
    server.use(
      http.get('/api/probe', () =>
        problem(403, {
          type: 'urn:car-repair:problem:access-denied',
          title: 'Access denied',
          detail: 'You are not allowed to perform this operation.',
        }),
      ),
    )

    const error = await apiGet('/api/probe').catch((caught: unknown) => caught)

    expect((error as ApiError).status).toBe(403)
    expect((error as ApiError).message).toBe('You are not allowed to perform this operation.')
    expect(readSession()).not.toBeNull()
  })

  it('gives a generic message when the error body is not problem+json', async () => {
    server.use(
      http.get('/api/probe', () => new HttpResponse('<html>Bad gateway</html>', { status: 502, headers: { 'Content-Type': 'text/html' } })),
    )

    const error = await apiGet('/api/probe').catch((caught: unknown) => caught)

    expect((error as ApiError).status).toBe(502)
    expect((error as ApiError).message).toBe('The server failed to process the request. Please try again later.')
    expect((error as ApiError).fieldErrors).toEqual([])
  })

  it('reports an unreachable server as a network ApiError', async () => {
    server.use(http.get('/api/probe', () => HttpResponse.error()))

    const error = await apiGet('/api/probe').catch((caught: unknown) => caught)

    expect((error as ApiError).status).toBe(NETWORK_ERROR_STATUS)
    expect((error as ApiError).message).toMatch(/could not be reached/)
  })

  it('returns undefined for 204 and sends query parameters without empty values', async () => {
    let url = ''
    server.use(
      http.delete('/api/probe/5', ({ request }) => {
        url = request.url
        return new HttpResponse(null, { status: 204 })
      }),
    )

    await expect(apiDelete('/api/probe/5', { reason: 'Wrong amount', note: '', other: undefined })).resolves.toBeUndefined()

    expect(new URL(url).search).toBe('?reason=Wrong+amount')
  })

  it('builds URLs against the page origin', () => {
    expect(buildUrl('/api/customers', { page: 0, size: 20, sort: 'fullName,asc' })).toBe(
      `${window.location.origin}/api/customers?page=0&size=20&sort=fullName%2Casc`,
    )
  })
})
