import { useCallback, useEffect, useState } from 'react';
import { Session, api, rupees } from '../api';

interface Flag { txnId: string; accountId: string; amountPaise: number; channel: string; merchantId: string;
  riskScore: number; reasons: { code: string; ruleId: string }[]; decidedAt: string }
interface Item { flag: Flag; label: string | null }

export default function ReviewQueue({ session }: { session: Session }) {
  const [items, setItems] = useState<Item[]>([]);
  const [error, setError] = useState<string | null>(null);
  const canLabel = session.role === 'ANALYST';

  const load = useCallback(() => {
    api<Item[]>(session, '/review-queue?limit=50').then(setItems).catch((e) => setError((e as Error).message));
  }, [session]);
  useEffect(load, [load]);

  const label = async (txnId: string, value: 'FRAUD' | 'LEGIT') => {
    try {
      await api(session, `/review-queue/${encodeURIComponent(txnId)}/label`, { method: 'POST', body: JSON.stringify({ label: value }) });
      load();
    } catch (e) {
      setError((e as Error).message);
    }
  };

  return (
    <div className="card">
      <h2>Flagged by the ML model — awaiting review</h2>
      {error && <div className="error">{error}</div>}
      <button className="secondary" onClick={load}>Refresh</button>
      <table><thead><tr><th>Time</th><th>Account</th><th>Amount</th><th>Channel</th><th>Score</th><th>Reasons</th><th>Label</th></tr></thead>
        <tbody>{items.map(({ flag, label: current }) => (
          <tr key={flag.txnId}>
            <td>{new Date(flag.decidedAt).toLocaleTimeString()}</td><td>{flag.accountId}</td><td>{rupees(flag.amountPaise)}</td>
            <td>{flag.channel}</td><td className="warn">{flag.riskScore?.toFixed(3)}</td>
            <td>{flag.reasons.map((r) => <span key={r.code} className="pill">{r.code.replace('RISK_', '')}</span>)}</td>
            <td>{current ?? (canLabel ? (
              <>
                <button className="secondary" onClick={() => label(flag.txnId, 'FRAUD')}>Fraud</button>{' '}
                <button className="secondary" onClick={() => label(flag.txnId, 'LEGIT')}>Legit</button>
              </>
            ) : <span className="muted">—</span>)}</td>
          </tr>
        ))}</tbody></table>
    </div>
  );
}
