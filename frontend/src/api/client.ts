import { currentLocale } from '../i18n/i18n.ts'

/**
 * The panel has its own endpoints, outside `/api/v1`. That API needs the shop's secret key, which must
 * never reach a browser: the panel signs in with a session cookie instead.
 */
const BASE = '/api/dashboard'

const READ_TIMEOUT_MS = 15_000
// The backend waits up to 23 s for the bank (3 s to connect and 20 s to read), so wait longer than that.
const BANK_TIMEOUT_MS = 40_000

export class ApiError extends Error {
  /** The HTTP status, or null when no answer arrived. */
  readonly status: number | null
  /** For example `GET /api/dashboard/payments`. */
  readonly endpoint: string
  /** False when a proxy or nobody answered: the backend always answers with JSON or an empty body. */
  readonly fromBackend: boolean
  readonly retryAfterSeconds: number | null

  constructor(
    endpoint: string,
    status: number | null,
    options: { message?: string; fromBackend?: boolean; retryAfterSeconds?: number | null } = {},
  ) {
    super(options.message ?? '')
    this.name = 'ApiError'
    this.endpoint = endpoint
    this.status = status
    this.fromBackend = options.fromBackend ?? false
    this.retryAfterSeconds = options.retryAfterSeconds ?? null
  }

  /** Nobody can say whether the request had an effect. Only the same Idempotency-Key makes a retry safe. */
  get outcomeUnknown(): boolean {
    return this.status === null || this.status >= 500
  }
}

type Options = {
  body?: unknown
  signal?: AbortSignal
  idempotencyKey?: string
  /** The bank is asked during this request, so it can be slow. */
  asksTheBank?: boolean
  /** A 401 is an answer here (a wrong password), not the end of the session. */
  signingIn?: boolean
}

let onSessionEnded = () => {}

export function setSessionEndedHandler(handler: () => void) {
  onSessionEnded = handler
}

export const get = <T>(path: string, signal?: AbortSignal) => request<T>('GET', path, { signal })

export const post = <T = void>(path: string, options: Options = {}) => request<T>('POST', path, options)

async function request<T>(method: 'GET' | 'POST', path: string, options: Options): Promise<T> {
  const endpoint = `${method} ${BASE}${path}`

  // The texts of the backend's errors follow Accept-Language
  const headers: Record<string, string> = { Accept: 'application/json', 'Accept-Language': currentLocale() }
  if (options.body !== undefined) headers['Content-Type'] = 'application/json'
  if (options.idempotencyKey) headers['Idempotency-Key'] = options.idempotencyKey
  if (method === 'POST') {
    // Spring Security's names, for `csrf(csrf -> csrf.spa())`
    const token = cookie('XSRF-TOKEN')
    if (token) headers['X-XSRF-TOKEN'] = token
  }

  const timeout = AbortSignal.timeout(options.asksTheBank ? BANK_TIMEOUT_MS : READ_TIMEOUT_MS)
  const signal = options.signal ? AbortSignal.any([options.signal, timeout]) : timeout

  let response: Response
  let text: string
  try {
    response = await fetch(BASE + path, {
      method,
      headers,
      signal,
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
    })
    text = await response.text()
  } catch {
    throw new ApiError(endpoint, null)
  }

  const isJson = response.headers.get('Content-Type')?.includes('json') ?? false

  if (!response.ok) {
    if (response.status === 401 && !options.signingIn) onSessionEnded()
    throw new ApiError(endpoint, response.status, {
      message: isJson ? errorText(text) : '',
      fromBackend: isJson || response.status < 500,
      retryAfterSeconds: Number(response.headers.get('Retry-After')) || null,
    })
  }

  if (text === '') return undefined as T
  // A web server that answers every unknown path with index.html sends a 200 that is not ours
  if (!isJson) throw new ApiError(endpoint, null)
  return JSON.parse(text) as T
}

/** `message` is today's ErrorResponse. `detail` is the same text in RFC 9457 Problem Details. */
function errorText(body: string): string {
  try {
    const error = JSON.parse(body) as { message?: unknown; detail?: unknown }
    const text = error.detail ?? error.message
    return typeof text === 'string' ? text : ''
  } catch {
    return ''
  }
}

function cookie(name: string): string | undefined {
  const entry = document.cookie.split('; ').find((pair) => pair.startsWith(`${name}=`))
  return entry && decodeURIComponent(entry.slice(name.length + 1))
}
