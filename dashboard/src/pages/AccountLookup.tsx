import { useState } from 'react';
import { Session, api, rupees } from '../api';

interface Txn { txnId: string; ts: string; amountPaise: number; channel: string; merchantId: string; decision: string;
  reasons: string | null; outcome: string | null; bank: string | null }
interface Page { items: Txn[]; nextPageToken: string | null }

export default function AccountLookup({ session }: { session: Session }) {
  const [account, setAccount] = useState('ACC1');
  const [month, setMonth] = useState(new Date().toISOString().slice(0, 7));
  const [rows, setRows] = useState<Txn[]>([]);
  const [next, setNext] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const fetchPage = async (token: string | null) => {
    setError(null);
    try {
      const q = new URLSearchParams({ month, pageSize: '20', ...(token ? { pageToken: token } : {}) });
      const page = await api<Page>(session, `/accounts/${encodeURIComponent(account)}/transactions?${q}`);
      setRows((r) => (token ? [...r, ...page.items] : page.items));
      setNext(page.nextPageToken);
    } catch (e) {
      setError((e as Error).message);
    }
  };

  return (
    <div className="card">
      <h2>Account statement (Cassandra, newest first)</h2>
      <div className="row">
        <input value={account} onChange={(e) => setAccount(e.target.value)} placeholder="Account id" />
        <input type="month" value={month} onChange={(e) => setMonth(e.target.value)} />
        <button className="primary" onClick={() => fetchPage(null)}>Look up</button>
      </div>
      {error && <div className="error">{error}</div>}
      <table><thead><tr><th>Time</th><th>Amount</th><th>Channel</th><th>Merchant</th><th>Decision</th><th>Outcome</th></tr></thead>
        <tbody>{rows.map((t) => (
          <tr key={t.txnId}><td>{new Date(t.ts).toLocaleString()}</td><td>{rupees(t.amountPaise)}</td><td>{t.channel}</td>
            <td>{t.merchantId}</td><td className={t.decision === 'DENY' ? 'bad' : t.decision === 'FLAG' ? 'warn' : 'ok'}>{t.decision}</td>
            <td>{t.outcome ?? '—'}{t.bank ? ` (${t.bank})` : ''}</td></tr>
        ))}</tbody></table>
      {next && <button className="secondary" onClick={() => fetchPage(next)}>Load more</button>}
    </div>
  );
}
