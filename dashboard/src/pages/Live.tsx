import { CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { LiveMetrics } from '../api';

const pct = (x: number) => (x * 100).toFixed(1) + '%';

export default function Live({ metrics, history }: { metrics: LiveMetrics | null; history: { t: string; tps: number }[] }) {
  if (!metrics) return <div className="card muted">Waiting for live metrics… (start the simulator to generate traffic)</div>;
  return (
    <>
      <div className="grid">
        <div className="card"><h2>Throughput</h2><div className="big">{metrics.tps.toFixed(0)} TPS</div>
          <div className="muted">latest 10 s window</div></div>
        <div className="card"><h2>Decisions (10 s)</h2><div className="big">{metrics.allowed}</div>
          <div className="muted">allowed · <span className="bad">{metrics.denied} denied</span> · <span className="warn">{metrics.flagged} flagged</span></div></div>
        <div className="card"><h2>Flag rate (1 min)</h2><div className="big">{pct(metrics.flagRate)}</div>
          <div className="muted">ML risk score ≥ threshold</div></div>
      </div>
      <div className="card">
        <h2>TPS over time</h2>
        <div style={{ width: '100%', height: 220 }}>
          <ResponsiveContainer>
            <LineChart data={history} margin={{ top: 5, right: 10, bottom: 5, left: -10 }}>
              <CartesianGrid strokeDasharray="3 3" stroke="var(--border)" />
              <XAxis dataKey="t" tick={{ fontSize: 11 }} minTickGap={40} />
              <YAxis tick={{ fontSize: 11 }} allowDecimals={false} />
              <Tooltip />
              <Line type="monotone" dataKey="tps" stroke="var(--accent)" dot={false} strokeWidth={2} isAnimationActive={false} />
            </LineChart>
          </ResponsiveContainer>
        </div>
      </div>
      <div className="grid">
        <div className="card">
          <h2>Bank health (1 min)</h2>
          <table><thead><tr><th>Bank</th><th>Payments</th><th>Failed</th><th>Failure rate</th></tr></thead>
            <tbody>{metrics.banks.map((b) => (
              <tr key={b.bank}><td>{b.bank}</td><td>{b.total}</td><td>{b.failed}</td>
                <td className={b.failureRate > 0.06 ? 'bad' : 'ok'}>{pct(b.failureRate)}</td></tr>
            ))}</tbody></table>
        </div>
        <div className="card">
          <h2>Top merchants (1 min)</h2>
          <table><thead><tr><th>Merchant</th><th>Transactions</th></tr></thead>
            <tbody>{metrics.topMerchants.map((m) => (
              <tr key={m.merchantId}><td>{m.merchantId}</td><td>{m.count}</td></tr>
            ))}</tbody></table>
        </div>
      </div>
    </>
  );
}
