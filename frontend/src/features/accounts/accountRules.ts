/**
 * Client-side mirrors of the login rules shared by employee and customer logins (`EmployeeAccountRequest`,
 * `CustomerAccountRequest`). The server decides in the end; these only save a round trip.
 */
export const ACCOUNT_LIMITS = { usernameMin: 3, usernameMax: 100, passwordMin: 8, passwordMaxBytes: 72 } as const

const USERNAME_PATTERN = /^[A-Za-z0-9._@-]+$/

/** The body of `POST .../account`, and of the nested `account` of an employee create. */
export interface AccountRequest {
  username: string
  password: string
}

export function validateUsername(username: string): string | undefined {
  if (username === '') return 'Enter a username.'
  if (username.length < ACCOUNT_LIMITS.usernameMin || username.length > ACCOUNT_LIMITS.usernameMax) {
    return `Use ${String(ACCOUNT_LIMITS.usernameMin)} to ${String(ACCOUNT_LIMITS.usernameMax)} characters.`
  }
  if (!USERNAME_PATTERN.test(username)) return 'Use only letters, digits and . _ @ - (no spaces).'
  return undefined
}

/** At least 8 characters; at most 72 UTF-8 bytes, the part of a password that BCrypt reads. */
export function validatePassword(password: string): string | undefined {
  if (password.length < ACCOUNT_LIMITS.passwordMin) {
    return `Use at least ${String(ACCOUNT_LIMITS.passwordMin)} characters.`
  }
  if (new TextEncoder().encode(password).length > ACCOUNT_LIMITS.passwordMaxBytes) {
    return `Use at most ${String(ACCOUNT_LIMITS.passwordMaxBytes)} bytes (fewer characters with accents or symbols).`
  }
  return undefined
}
