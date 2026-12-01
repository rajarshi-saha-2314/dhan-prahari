// All calls go through api-gateway. In production VITE_API_BASE_URL is the ngrok static domain.
export const API_BASE: string = import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8080';

export type Role = 'VIEWER' | 'ANALYST';
export interface Session { token: string; role: Role; subject: string }

const KEY = 'dhanprahari.session';

export function loadSession(): Session | null {
  try {
    const raw = localStorage.getItem(KEY);
    return raw ? (JSON.parse(raw) as Session) : null;
  } catch {
    return null;
  }
}

export function saveSession(s: Session | null) {
  try {
    if (s) localStorage.setItem(KEY, JSON.stringify(s));
    else localStorage.removeItem(KEY);
  } catch {
    /* storage unavailable: session lives in memory only */
  }
}

// ngrok's free plan serves an HTML warning page to browser requests unless this header is present.
const NGROK_HEADER = { 'ngrok-skip-browser-warning': 'true' };

export function apiHeaders(session: Session): Record<string, string> {
  return { ...NGROK_HEADER, Authorization: `Bearer ${session.token}` };
}

export async function login(role: Role, password?: string): Promise<Session> {
  const res = await fetch(`${API_BASE}/auth/demo-token`, {
    method: 'POST',
    headers: { ...NGROK_HEADER, 'Content-Type': 'application/json' },
    body: JSON.stringify({ role, password }),
  });
  if (!res.ok) throw new Error(res.status === 401 ? 'Wrong analyst password' : `Login failed (${res.status})`);
  const body = await res.json();
  return { token: body.token, role: body.role, subject: body.subject };
}

export async function api<T>(session: Session, path: string, init?: RequestInit): Promise<T> {
  const res = await fetch(`${API_BASE}/api${path}`, {
    ...init,
    headers: { 'Content-Type': 'application/json', ...apiHeaders(session), ...(init?.headers ?? {}) },
  });
  if (!res.ok) {
    let detail = `${res.status}`;
    try {
      const problem = await res.json();
      detail = problem.detail ?? problem.title ?? detail;
    } catch {
      /* not JSON */
    }
    throw new Error(detail);
  }
  return res.status === 204 ? (undefined as T) : ((await res.json()) as T);
}

export const rupees = (paise: number) =>
  '₹' + (paise / 100).toLocaleString('en-IN', { maximumFractionDigits: 2 });

// ---- shapes returned by the services ----
export interface BankHealth { bank: string; total: number; failed: number; failureRate: number }
export interface LiveMetrics {
  tpsWindowStart: string | null; tps: number; allowed: number; denied: number; flagged: number;
  flagRate: number; banks: BankHealth[]; topMerchants: { merchantId: string; count: number }[];
}
export interface Alert {
  alertId: string; incidentId: string; bank: string; failureRate: number; baselineRate: number;
  total: number; failed: number; windowStart: string; detectedAt: string;
}
export interface Incident { incidentId: string; bank: string; summary: string; toolCalls: string[]; model: string; latencyMs: number; createdAt: string }
