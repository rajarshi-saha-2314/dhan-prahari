import { useEffect, useRef } from 'react';
import { API_BASE, Session } from './api';

type Handlers = Record<string, (data: unknown) => void>;

/**
 * Subscribes to the gateway's SSE stream (/api/stream). EventSource cannot send headers, so the JWT goes in
 * the query string (the gateway allows that for bearer tokens). EventSource reconnects by itself on drops.
 */
export function useSSE(session: Session | null, handlers: Handlers) {
  const ref = useRef(handlers);
  ref.current = handlers;

  useEffect(() => {
    if (!session) return;
    const source = new EventSource(`${API_BASE}/api/stream?access_token=${encodeURIComponent(session.token)}`);
    const names = ['metrics', 'alert', 'incident'];
    const listeners = names.map((name) => {
      const listener = (e: MessageEvent) => {
        try {
          ref.current[name]?.(JSON.parse(e.data));
        } catch {
          /* ignore malformed event */
        }
      };
      source.addEventListener(name, listener as EventListener);
      return [name, listener] as const;
    });
    return () => {
      listeners.forEach(([name, l]) => source.removeEventListener(name, l as EventListener));
      source.close();
    };
  }, [session]);
}
