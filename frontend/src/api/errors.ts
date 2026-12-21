/** One entry of the backend's `errors[]` member: the field path (for example `account.password`) and its messages. */
export interface FieldError {
  field: string
  message: string
}

/** The RFC 7807 members the backend sends (`ApiExceptionHandler`, `ProblemDetails`). All are optional on the wire. */
export interface ProblemDetail {
  type?: string
  title?: string
  status?: number
  detail?: string
  instance?: string
  requestId?: string
  errors?: FieldError[]
}

/** Status used for failures where no HTTP response arrived (network down, proxy unreachable). */
export const NETWORK_ERROR_STATUS = 0

/**
 * A failed API call. `message` is always suitable for display: the problem `detail`, else its `title`, else a
 * generic text, so callers never show raw bodies or stack traces.
 */
export class ApiError extends Error {
  readonly status: number
  readonly type: string | undefined
  readonly title: string | undefined
  readonly detail: string | undefined
  readonly instance: string | undefined
  readonly requestId: string | undefined
  readonly fieldErrors: readonly FieldError[]

  constructor(status: number, problem: ProblemDetail = {}) {
    super(problem.detail ?? problem.title ?? fallbackMessage(status))
    this.name = 'ApiError'
    this.status = status
    this.type = problem.type
    this.title = problem.title
    this.detail = problem.detail
    this.instance = problem.instance
    this.requestId = problem.requestId
    this.fieldErrors = problem.errors ?? []
  }

  /** The server message for one form field, or `undefined` when the field was valid. */
  fieldError(field: string): string | undefined {
    return this.fieldErrors.find((error) => error.field === field)?.message
  }
}

function fallbackMessage(status: number): string {
  if (status === NETWORK_ERROR_STATUS) {
    return 'The server could not be reached. Check your connection and try again.'
  }
  if (status === 401) return 'Your session has ended. Please sign in again.'
  if (status === 403) return 'You are not allowed to perform this operation.'
  if (status === 404) return 'The requested item was not found.'
  if (status >= 500) return 'The server failed to process the request. Please try again later.'
  return `The request failed (HTTP ${String(status)}).`
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function optionalString(value: unknown): string | undefined {
  return typeof value === 'string' && value.trim() !== '' ? value : undefined
}

function parseFieldErrors(value: unknown): FieldError[] {
  if (!Array.isArray(value)) return []
  const errors: FieldError[] = []
  for (const entry of value as unknown[]) {
    if (isRecord(entry) && typeof entry.field === 'string' && typeof entry.message === 'string') {
      errors.push({ field: entry.field, message: entry.message })
    }
  }
  return errors
}

/** Narrows an untrusted JSON body to the problem members; anything malformed is dropped, never thrown. */
export function parseProblem(body: unknown): ProblemDetail {
  if (!isRecord(body)) return {}
  return {
    type: optionalString(body.type),
    title: optionalString(body.title),
    status: typeof body.status === 'number' ? body.status : undefined,
    detail: optionalString(body.detail),
    instance: optionalString(body.instance),
    requestId: optionalString(body.requestId),
    errors: parseFieldErrors(body.errors),
  }
}

/** Builds an `ApiError` from a non-2xx response; bodies that are not problem+json give a generic message. */
export async function toApiError(response: Response): Promise<ApiError> {
  const contentType = response.headers.get('Content-Type') ?? ''
  if (!/json/i.test(contentType)) return new ApiError(response.status)
  try {
    const body: unknown = await response.json()
    return new ApiError(response.status, parseProblem(body))
  } catch {
    return new ApiError(response.status)
  }
}
