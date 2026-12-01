import { useEffect, useRef } from 'react';
import { API_BASE, Session, apiHeaders } from './api';

type Handlers = Record<string, (data: unknown) => void>;

/**
 * Subscribes to the gateway's SSE stream (/api/stream) with fetch + a stream reader instead of EventSource.
 *
 * Why not EventSource: it cannot send headers. Over ngrok's free plan every browser request needs the
 * `ngrok-skip-browser-warning` header (otherwise ngrok answers with an HTML warning page), and fetch also lets the
 * JWT travel in the Authorization header instead of the URL. Reconnects with backoff when the stream drops.
 */
export function useSSE(session: Session | null, handlers: Handlers) {
  const ref = useRef(handlers);
  ref.current = handlers;

  useEffect(() => {
    if (!session) return;
    const abort = new AbortController();
    let retryMs = 1000;

    const dispatch = (frame: string) => {
      let event = 'message';
      const data: string[] = [];
      for (const line of frame.split('\n')) {
        if (line.startsWith('event:')) event = line.slice(6).trim();
        else if (line.startsWith('data:')) data.push(line.slice(5).replace(/^ /, ''));
      }
      if (data.length === 0) return;
      try {
        ref.current[event]?.(JSON.parse(data.join('\n')));
      } catch {
        /* ignore malformed event */
      }
    };

    const connect = async () => {
      while (!abort.signal.aborted) {
        try {
          const res = await fetch(`${API_BASE}/api/stream`, {
            headers: { ...apiHeaders(session), Accept: 'text/event-stream' },
            signal: abort.signal,
          });
          if (!res.ok || !res.body) throw new Error(`stream ${res.status}`);
          retryMs = 1000;
          const reader = res.body.pipeThrough(new TextDecoderStream()).getReader();
          let buffer = '';
          for (;;) {
            const { value, done } = await reader.read();
            if (done) break;
            buffer += value.replace(/\r\n/g, '\n');
            let boundary: number;
            while ((boundary = buffer.indexOf('\n\n')) >= 0) {
              dispatch(buffer.slice(0, boundary));
              buffer = buffer.slice(boundary + 2);
            }
          }
        } catch {
          if (abort.signal.aborted) return;
        }
        await new Promise((r) => setTimeout(r, retryMs));
        retryMs = Math.min(retryMs * 2, 15000);
      }
    };
    connect();
    return () => abort.abort();
  }, [session]);
}
