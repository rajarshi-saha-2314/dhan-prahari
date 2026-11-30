import { useCallback, useEffect, useState } from 'react';
import { Session, api } from '../api';

interface RuleView { ruleId: string; version: number; definition: Record<string, unknown>; createdBy: string; createdAt: string }
interface Backtest { evaluated: number; wouldDeny: number; wouldDenyRate: number; accountsAffected: number;
  wouldDenyByHourIst: Record<string, number>; sampleTxnIds: string[] }
interface Draft { draftId: string; request: string; rule: Record<string, unknown> | null; validationErrors: string[];
  attempts: number; backtest: Backtest | null; status: 'PENDING_APPROVAL' | 'APPROVED' | 'REJECTED' }

export default function Rules({ session }: { session: Session }) {
  const [rules, setRules] = useState<RuleView[]>([]);
  const [request, setRequest] = useState('Limit AePS withdrawals to Rs 5,000 per day');
  const [draft, setDraft] = useState<Draft | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const analyst = session.role === 'ANALYST';

  const load = useCallback(() => {
    api<RuleView[]>(session, '/rules').then(setRules).catch((e) => setError((e as Error).message));
  }, [session]);
  useEffect(load, [load]);

  const run = async (fn: () => Promise<void>) => {
    setBusy(true);
    setError(null);
    try { await fn(); } catch (e) { setError((e as Error).message); } finally { setBusy(false); }
  };

  return (
    <>
      {error && <div className="error">{error}</div>}
      {analyst && (
        <div className="card">
          <h2>AI rule assistant</h2>
          <p className="muted">Plain English → schema-validated rule → backtest on the last 24 h → you approve. The AI never publishes.</p>
          <textarea value={request} onChange={(e) => setRequest(e.target.value)} />
          <div className="row" style={{ marginTop: 8 }}>
            <button className="primary" disabled={busy || !request.trim()} onClick={() => run(async () => {
              setDraft(await api<Draft>(session, '/copilot/rules/draft', { method: 'POST', body: JSON.stringify({ request }) }));
            })}>Draft rule</button>
          </div>
          {draft && (
            <div>
              <div className="row"><strong>Status:</strong>
                <span className={draft.status === 'REJECTED' ? 'bad' : 'ok'}>{draft.status}</span>
                <span className="muted">({draft.attempts} LLM attempt{draft.attempts > 1 ? 's' : ''})</span></div>
              {draft.rule && <pre>{JSON.stringify(draft.rule, null, 2)}</pre>}
              {draft.validationErrors.length > 0 && <pre className="bad">{draft.validationErrors.join('\n')}</pre>}
              {draft.backtest && (
                <div className="grid">
                  <div className="card"><h2>Would deny (24 h)</h2><div className="big">{draft.backtest.wouldDeny}</div>
                    <div className="muted">of {draft.backtest.evaluated} payments ({(draft.backtest.wouldDenyRate * 100).toFixed(2)}%)</div></div>
                  <div className="card"><h2>Accounts affected</h2><div className="big">{draft.backtest.accountsAffected}</div></div>
                  <div className="card"><h2>By hour (IST)</h2><div className="muted">
                    {Object.entries(draft.backtest.wouldDenyByHourIst).map(([h, n]) => <span key={h} className="pill">{h}:00 → {n}</span>)}
                  </div></div>
                </div>
              )}
              {draft.status === 'PENDING_APPROVAL' && (
                <button className="primary" disabled={busy} onClick={() => run(async () => {
                  setDraft(await api<Draft>(session, `/copilot/rules/drafts/${draft.draftId}/approve`, { method: 'POST' }));
                  load();
                })}>Approve & publish</button>
              )}
            </div>
          )}
        </div>
      )}
      <div className="card">
        <h2>Active rules (hot-reloaded into every engine)</h2>
        <table><thead><tr><th>Rule</th><th>Version</th><th>Definition</th><th>Changed by</th><th></th></tr></thead>
          <tbody>{rules.map((r) => (
            <tr key={r.ruleId}><td>{r.ruleId}</td><td>v{r.version}</td><td><code>{JSON.stringify(r.definition)}</code></td>
              <td className="muted">{r.createdBy}</td>
              <td>{analyst && <button className="secondary" disabled={busy} onClick={() => run(async () => {
                await api(session, `/rules/${r.ruleId}`, { method: 'DELETE' });
                load();
              })}>Delete</button>}</td></tr>
          ))}</tbody></table>
        {rules.length === 0 && <div className="muted">No rules in rules-service yet (the engine runs its seed rules).</div>}
      </div>
    </>
  );
}
