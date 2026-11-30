import { useEffect, useState } from 'react';
import { Alert, Incident, Session, api } from '../api';

export default function Alerts({ session, liveAlerts, liveIncidents }:
  { session: Session; liveAlerts: Alert[]; liveIncidents: Incident[] }) {
  const [alerts, setAlerts] = useState<Alert[]>([]);
  const [incidents, setIncidents] = useState<Incident[]>([]);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    Promise.all([api<Alert[]>(session, '/alerts/recent?limit=50'), api<Incident[]>(session, '/incidents/recent?limit=20')])
      .then(([a, i]) => { setAlerts(a); setIncidents(i); })
      .catch((e) => setError((e as Error).message));
  }, [session]);

  const allAlerts = dedupe([...liveAlerts, ...alerts], (a) => a.alertId);
  const allIncidents = dedupe([...liveIncidents, ...incidents], (i) => i.incidentId);

  return (
    <>
      {error && <div className="error">{error}</div>}
      <div className="card">
        <h2>AI incident summaries</h2>
        {allIncidents.length === 0 && <div className="muted">None yet. One summary is written per incident (needs GROQ_API_KEY).</div>}
        {allIncidents.map((i) => (
          <div key={i.incidentId} style={{ marginBottom: 14 }}>
            <div className="row"><strong>{i.bank}</strong><span className="muted">{i.incidentId} · {i.model} · {i.latencyMs} ms</span></div>
            <pre>{i.summary}</pre>
            <div className="muted">Tools called: {i.toolCalls.map((t) => <span key={t} className="pill">{t}</span>)}</div>
          </div>
        ))}
      </div>
      <div className="card">
        <h2>Anomaly alerts</h2>
        <table><thead><tr><th>Detected</th><th>Bank</th><th>Failure rate</th><th>Baseline</th><th>Failed / total</th><th>Incident</th></tr></thead>
          <tbody>{allAlerts.map((a) => (
            <tr key={a.alertId}><td>{new Date(a.detectedAt).toLocaleTimeString()}</td><td>{a.bank}</td>
              <td className="bad">{(a.failureRate * 100).toFixed(1)}%</td><td>{(a.baselineRate * 100).toFixed(1)}%</td>
              <td>{a.failed} / {a.total}</td><td className="muted">{a.incidentId}</td></tr>
          ))}</tbody></table>
      </div>
    </>
  );
}

function dedupe<T>(items: T[], key: (t: T) => string): T[] {
  const seen = new Set<string>();
  return items.filter((t) => (seen.has(key(t)) ? false : (seen.add(key(t)), true)));
}
