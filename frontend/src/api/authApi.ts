import { apiRequest } from './client'
import { parseUser, type CurrentUser } from './session'
import type { Role } from './types'

/** `web/dto/LoginResponse`; `expiresIn` is in seconds. */
export interface LoginResponse {
  accessToken: string
  tokenType: string
  expiresIn: number
  username: string
  role: Role
}

/** `POST /api/auth/login`; a wrong password or unknown user is a 401 `ApiError`. */
export function login(username: string, password: string): Promise<LoginResponse> {
  return apiRequest<LoginResponse>('/api/auth/login', {
    method: 'POST',
    body: { username, password },
    authenticated: false,
  })
}

/** `GET /api/auth/me`; `token` is given right after the login, before the session is stored. */
export async function fetchCurrentUser(token?: string): Promise<CurrentUser> {
  const body = await apiRequest<unknown>('/api/auth/me', { token })
  const user = parseUser(body)
  if (user === null) throw new Error('The server returned an unexpected user description.')
  return user
}
