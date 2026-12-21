/**
 * Test-environment workaround, not application code. Under Vitest 5.1 with jsdom 31, a `fetch` whose body is a jsdom
 * `FormData` holding a `File` fails before it reaches MSW: Vitest converts the jsdom blob into a Node blob by reading
 * jsdom internals from a module path that jsdom 31 no longer has ("Vitest cannot read the bytes of a jsdom Blob").
 * Browsers are not affected. This wrapper encodes such a body itself as `multipart/form-data` bytes (files read through
 * the public `Blob.arrayBuffer()`), which Vitest passes through unchanged, so uploads can be tested end to end with MSW.
 */

type Fetch = typeof globalThis.fetch

const encoder = new TextEncoder()
const CRLF = '\r\n'

function quoted(value: string): string {
  return value.replace(/"/g, '%22').replace(/[\r\n]/g, ' ')
}

/** RFC 7578 encoding of the form, with the boundary for the Content-Type header. */
async function encodeMultipart(form: FormData): Promise<{ body: Uint8Array<ArrayBuffer>; boundary: string }> {
  const boundary = `----test-boundary-${String(Date.now())}`
  const chunks: Uint8Array[] = []
  for (const [key, value] of form.entries()) {
    const disposition = `--${boundary}${CRLF}Content-Disposition: form-data; name="${quoted(key)}"`
    if (typeof value === 'string') {
      chunks.push(encoder.encode(`${disposition}${CRLF}${CRLF}${value}${CRLF}`))
    } else {
      const type = value.type === '' ? 'application/octet-stream' : value.type
      chunks.push(
        encoder.encode(`${disposition}; filename="${quoted(value.name)}"${CRLF}Content-Type: ${type}${CRLF}${CRLF}`),
        new Uint8Array(await value.arrayBuffer()),
        encoder.encode(CRLF),
      )
    }
  }
  chunks.push(encoder.encode(`--${boundary}--${CRLF}`))
  const body = new Uint8Array(chunks.reduce((length, chunk) => length + chunk.length, 0))
  let offset = 0
  for (const chunk of chunks) {
    body.set(chunk, offset)
    offset += chunk.length
  }
  return { body, boundary }
}

/** Wraps the (MSW-patched) fetch; must be installed after `server.listen()` so MSW still sees every request. */
export function withNodeMultipart(fetch: Fetch): Fetch {
  return async (input, init) => {
    if (init?.body instanceof FormData) {
      const { body, boundary } = await encodeMultipart(init.body)
      const headers = new Headers(init.headers)
      headers.set('Content-Type', `multipart/form-data; boundary=${boundary}`)
      return fetch(input, { ...init, headers, body })
    }
    return fetch(input, init)
  }
}

/** One part of a multipart body as an MSW handler received it. */
export interface ReceivedPart {
  name: string
  fileName: string | null
  contentType: string | null
  size: number
}

/**
 * Reads a multipart request in an MSW handler. `request.formData()` cannot be used there in this environment: Node's
 * parser asserts on its own `File` class, which jsdom has replaced. Bytes are decoded as latin1 so sizes stay exact.
 */
export async function readMultipart(request: Request): Promise<ReceivedPart[]> {
  const boundary = /boundary=([^;]+)/.exec(request.headers.get('Content-Type') ?? '')?.[1]
  if (!/^multipart\/form-data/i.test(request.headers.get('Content-Type') ?? '') || boundary === undefined) return []
  const text = new TextDecoder('latin1').decode(await request.arrayBuffer())
  return text
    .split(`--${boundary}`)
    .slice(1, -1)
    .map((raw) => {
      const part = raw.slice(CRLF.length, raw.length - CRLF.length)
      const split = part.indexOf(`${CRLF}${CRLF}`)
      const head = part.slice(0, split)
      return {
        name: /name="([^"]*)"/.exec(head)?.[1] ?? '',
        fileName: /filename="([^"]*)"/.exec(head)?.[1] ?? null,
        contentType: /Content-Type: (.+)/i.exec(head)?.[1]?.trim() ?? null,
        size: part.length - split - 2 * CRLF.length,
      }
    })
}
