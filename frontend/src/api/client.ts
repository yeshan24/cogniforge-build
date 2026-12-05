const API_URL: string = import.meta.env.VITE_API_URL ?? 'http://localhost:8080';

export const ROLES = [
  'SECURITY_MANAGER',
  'SECURITY_OFFICER',
  'IT_ADMINISTRATOR',
  'COMPLIANCE_OFFICER',
  'INTERNAL_ASSESSOR',
  'EXECUTIVE_REVIEWER',
] as const;

export type Role = (typeof ROLES)[number];

export interface LoginResponse {
  accessToken: string;
  tokenType: string;
  role: Role;
  fullName: string;
}

export interface Framework {
  id: number;
  code: string;
  name: string;
  version: string;
  clauseCount: number;
}

export interface Requirement {
  id: number;
  clauseRef: string;
  title: string;
}

export interface CreateUserResponse {
  email: string;
  invitationToken: string;
  expiresAt: string;
}

// The token lives only in this variable (memory). It is lost on page refresh.
let accessToken: string | null = null;
let onUnauthorized: (() => void) | null = null;

export function setAccessToken(token: string | null): void {
  accessToken = token;
}

export function setOnUnauthorized(handler: (() => void) | null): void {
  onUnauthorized = handler;
}

export class ApiError extends Error {
  status: number;

  constructor(status: number, message: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
  }
}

export type HttpMethod = 'GET' | 'POST' | 'PUT' | 'DELETE';

/** limit/offset paging, as the list endpoints accept it. Without a page they return at most 500 rows. */
export interface Page {
  limit: number;
  offset: number;
}

/** Rows a list screen loads at a time. */
export const PAGE_SIZE = 100;

/** Adds ?limit=&offset= (or &limit=...) to a path when a page is given. */
export function withPage(path: string, page?: Page): string {
  if (!page) return path;
  return `${path}${path.includes('?') ? '&' : '?'}limit=${page.limit}&offset=${page.offset}`;
}

interface RequestOptions {
  method?: HttpMethod;
  /** JSON-encoded, except FormData, which is sent as multipart. */
  body?: unknown;
}

async function send(path: string, options: RequestOptions): Promise<Response> {
  const headers: Record<string, string> = {};
  const isForm = options.body instanceof FormData;
  if (options.body !== undefined && !isForm) {
    headers['Content-Type'] = 'application/json';
  }
  const sentToken = accessToken;
  if (sentToken) {
    headers['Authorization'] = `Bearer ${sentToken}`;
  }

  let response: Response;
  try {
    response = await fetch(`${API_URL}${path}`, {
      method: options.method ?? 'GET',
      headers,
      body: isForm ? (options.body as FormData) : options.body !== undefined ? JSON.stringify(options.body) : undefined,
    });
  } catch {
    throw new ApiError(0, 'Cannot reach the server. Is the backend running?');
  }

  if (!response.ok) {
    // A 401 on a request that carried a token means the session is no longer valid.
    if (response.status === 401 && sentToken && onUnauthorized) {
      onUnauthorized();
    }
    let message = `Request failed (${response.status})`;
    try {
      const data = await response.json();
      if (data && typeof data.message === 'string' && data.message) {
        message = data.message;
      }
    } catch {
      // The error response had no JSON body. Keep the default message.
    }
    throw new ApiError(response.status, message);
  }
  return response;
}

export async function apiFetch<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const response = await send(path, options);
  const text = response.status === 204 ? '' : await response.text();
  return (text ? JSON.parse(text) : undefined) as T;
}

/** A file download. The token goes in a header, so a plain link cannot be used. */
export async function apiBlob(path: string): Promise<Blob> {
  return (await send(path, {})).blob();
}

/** Saves a blob under the given name through a temporary link. */
export function saveBlob(blob: Blob, fileName: string): void {
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = fileName;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 0);
}

// Short helpers. Every call goes through apiFetch, so the token is always attached.
export const api = {
  get: <T>(path: string) => apiFetch<T>(path),
  post: <T>(path: string, body?: unknown) => apiFetch<T>(path, { method: 'POST', body }),
  put: <T>(path: string, body?: unknown) => apiFetch<T>(path, { method: 'PUT', body }),
  delete: <T = void>(path: string) => apiFetch<T>(path, { method: 'DELETE' }),
};
