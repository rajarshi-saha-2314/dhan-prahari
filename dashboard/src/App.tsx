import { useState } from 'react';
import { Alert, Incident, LiveMetrics, Role, Session, loadSession, login, saveSession } from './api';
import { useSSE } from './useSSE';
import Live from './pages/Live';
import Alerts from './pages/Alerts';
import ReviewQueue from './pages/ReviewQueue';
import Rules from './pages/Rules';
import AccountLookup from './pages/AccountLookup';
import Simulator from './pages/Simulator';

const PAGES = ['Live', 'Alerts', 'Review queue', 'Rules & AI', 'Account lookup', 'Simulator'] as const;
type Page = (typeof PAGES)[number];

export default function App() {
  const [session, setSession] = useState<Session | null>(loadSession());
  const [page, setPage] = useState<Page>('Live');
  const [metrics, setMetrics] = useState<LiveMetrics | null>(null);
  const [tpsHistory, setTpsHistory] = useState<{ t: string; tps: number }[]>([]);
  const [liveAlerts, setLiveAlerts] = useState<Alert[]>([]);
  const [liveIncidents, setLiveIncidents] = useState<Incident[]>([]);

  useSSE(session, {
    metrics: (d) => {
      const m = d as LiveMetrics;
      setMetrics(m);
      setTpsHistory((h) => [...h.slice(-89), { t: new Date().toLocaleTimeString(), tps: Math.round(m.tps) }]);
    },
    alert: (d) => setLiveAlerts((a) => [d as Alert, ...a].slice(0, 50)),
    incident: (d) => setLiveIncidents((i) => [d as Incident, ...i].slice(0, 20)),
  });

  if (!session) return <Login onLogin={(s) => { saveSession(s); setSession(s); }} />;

  return (
    <>
      <header>
        <h1>DhanPrahari</h1>
        <nav>
          {PAGES.map((p) => (
            <button key={p} className={p === page ? 'active' : ''} onClick={() => setPage(p)}>{p}</button>
          ))}
        </nav>
        <span className="spacer" />
        <span className="muted">{session.subject} · {session.role}</span>
        <button className="secondary" onClick={() => { saveSession(null); setSession(null); }}>Log out</button>
      </header>
      <main>
        {page === 'Live' && <Live metrics={metrics} history={tpsHistory} />}
        {page === 'Alerts' && <Alerts session={session} liveAlerts={liveAlerts} liveIncidents={liveIncidents} />}
        {page === 'Review queue' && <ReviewQueue session={session} />}
        {page === 'Rules & AI' && <Rules session={session} />}
        {page === 'Account lookup' && <AccountLookup session={session} />}
        {page === 'Simulator' && <Simulator session={session} />}
      </main>
    </>
  );
}

function Login({ onLogin }: { onLogin: (s: Session) => void }) {
  const [role, setRole] = useState<Role>('VIEWER');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const submit = async () => {
    setBusy(true);
    setError(null);
    try {
      onLogin(await login(role, role === 'ANALYST' ? password : undefined));
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <main style={{ maxWidth: 420 }}>
      <div className="card">
        <h2>DhanPrahari · demo login</h2>
        <p className="muted">VIEWER sees live metrics, alerts and history. ANALYST can also change rules, use the AI
          copilot and drive the simulator.</p>
        <div className="row">
          <select value={role} onChange={(e) => setRole(e.target.value as Role)}>
            <option value="VIEWER">VIEWER</option>
            <option value="ANALYST">ANALYST</option>
          </select>
          {role === 'ANALYST' && (
            <input type="password" placeholder="Analyst password" value={password}
                   onChange={(e) => setPassword(e.target.value)} />
          )}
          <button className="primary" disabled={busy} onClick={submit}>Log in</button>
        </div>
        {error && <div className="error">{error}</div>}
      </div>
    </main>
  );
}
