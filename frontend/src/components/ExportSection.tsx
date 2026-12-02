import { useState } from 'react';
import { useMutation } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { download } from '../api/client';
import { exportApi } from '../api/endpoints';
import { useProfile } from '../hooks/useProfile';
import { todayIn } from '../lib/dates';
import { ErrorText } from './ErrorText';
import { Icon } from './Icon';

/** CSV export of expenses, and the printable monthly report (SPEC §4.16). */
export function ExportSection() {
  const { data: profile } = useProfile();
  const today = todayIn(profile?.timeZone);
  const [from, setFrom] = useState(`${today.slice(0, 8)}01`);
  const [to, setTo] = useState(today);
  const month = today.slice(0, 7);

  const csv = useMutation({
    mutationFn: () => download(exportApi.transactionsCsvPath(from, to)),
    onSuccess: ({ blob, filename }) => {
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = filename ?? `fintrack-expenses-${from}-to-${to}.csv`;
      document.body.appendChild(a);
      a.click();
      a.remove();
      setTimeout(() => URL.revokeObjectURL(url), 1_000);
    },
  });

  return (
    <section className="card flex flex-col gap-3" aria-labelledby="export-title">
      <h2 id="export-title" className="font-semibold">
        Export
      </h2>
      <div className="grid grid-cols-2 gap-3">
        <div>
          <label htmlFor="export-from" className="field-label">
            From
          </label>
          <input id="export-from" type="date" value={from} max={to} onChange={(e) => setFrom(e.target.value)} className="field-input" />
        </div>
        <div>
          <label htmlFor="export-to" className="field-label">
            To
          </label>
          <input id="export-to" type="date" value={to} min={from} onChange={(e) => setTo(e.target.value)} className="field-input" />
        </div>
      </div>
      <button type="button" className="btn-secondary" disabled={csv.isPending || !from || !to} onClick={() => csv.mutate()}>
        <Icon name="download" className="mr-1.5 size-5" />
        {csv.isPending ? 'Preparing…' : 'Download expenses (CSV)'}
      </button>
      <ErrorText error={csv.error} />
      <Link to={`/reports/${month}`} className="btn-secondary">
        <Icon name="printer" className="mr-1.5 size-5" /> Monthly report (print or save as PDF)
      </Link>
    </section>
  );
}
