import { useEffect, useState } from 'react';
import { Session, api } from '../api';

interface Status { running: boolean; settings: { tps: number; scenario: string; duplicateRate: number } | null;
  stats: Record<string, number> }

const SCENARIOS = ['NORMAL', 'SALARY_DAY_SPIKE', 'BANK_OUTAGE'];

export default function Simulator({ session }: { session: Session }) {
  const [status, setStatus] = useState<Status | null>(null);
  const [tps, setTps] = useState(50);
  const [duplicateRate, setDuplicateRate] = useState(0.05);
  const [error, setError] = useState<string | null>(null);

  const call = async (path: string, body?: object) => {
    setError(null);
    try {
      setStatus(await api<Status>(session, path, body ? { method: 'POST', body: JSON.stringify(body) } : undefined));
    } catch (e) {
      setError((e as Error).message);
    }
  };
  useEffect(() => {
    if (session.role !== 'ANALYST') return;
    call('/simulator/status');
    const id = setInterval(() => call('/simulator/status'), 3000);
    return () => clearInterval(id);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [session]);

  if (session.role !== 'ANALYST') return <div className="card muted">The simulator needs the ANALYST role.</div>;
  return (
    <div className="card">
      <h2>Traffic simulator (plays the payment system)</h2>
      <div className="row">
        <label>TPS <input type="range" min={5} max={500} step={5} value={tps} onChange={(e) => setTps(+e.target.value)} /> {tps}</label>
        <label>Duplicate outcomes <input type="number" min={0} max={1} step={0.05} value={duplicateRate}
          onChange={(e) => setDuplicateRate(+e.target.value)} style={{ width: 80 }} /></label>
      </div>
      <div className="row">
        {SCENARIOS.map((s) => (
          <button key={s} className="primary" onClick={() => call('/simulator/start', { tps, scenario: s, duplicateRate })}>{s}</button>
        ))}
        <button className="secondary" onClick={() => call('/simulator/stop', {})}>Stop</button>
      </div>
      {error && <div className="error">{error}</div>}
      {status && (
        <>
          <p>{status.running ? <span className="ok">Running {status.settings?.scenario} at {status.settings?.tps} TPS</span> : <span className="muted">Stopped</span>}</p>
          <table><tbody>{Object.entries(status.stats).map(([k, v]) => <tr key={k}><td>{k}</td><td>{v}</td></tr>)}</tbody></table>
        </>
      )}
    </div>
  );
}
