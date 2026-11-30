import { useQueries, useQuery } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { accountsApi, insightsApi, queryKeys } from '../api/endpoints';
import { AnomalyCard } from '../components/AnomalyCard';
import { Icon } from '../components/Icon';
import { useAccounts } from '../hooks/useMoneyData';

export function InsightsPage() {
  const { data: accounts = [] } = useAccounts();
  const limited = accounts.filter((a) => a.type === 'SPENDING' || a.type === 'FAMILY');
  const overviews = useQueries({
    queries: limited.map((a) => ({
      queryKey: queryKeys.overview(a.id),
      queryFn: () => accountsApi.overview(a.id),
    })),
  });
  const anomalies = useQuery({
    queryKey: queryKeys.anomalies(),
    queryFn: () => insightsApi.anomalies(),
  });
  const learning = limited
    .map((a, i) => ({ account: a, learning: overviews[i]?.data?.learning }))
    .flatMap((x) => (x.learning && !x.learning.ready ? [{ account: x.account, learning: x.learning }] : []));

  return (
    <div className="flex flex-col gap-4">
      <h1 className="text-2xl font-bold">Insights</h1>

      <div className="grid grid-cols-2 gap-2">
        <Link to="/insights/weekly" className="card flex min-h-20 flex-col justify-center gap-1">
          <Icon name="chart" className="size-5 text-brand" />
          <span className="font-semibold">This week</span>
        </Link>
        <Link to="/insights/monthly" className="card flex min-h-20 flex-col justify-center gap-1">
          <Icon name="calendar" className="size-5 text-brand" />
          <span className="font-semibold">This month</span>
        </Link>
      </div>

      {learning.map(({ account, learning: l }) => (
        <div key={account.id} className="card text-sm" role="status">
          <p className="font-medium">{account.name}</p>
          <p className="text-muted">
            Learning your pattern ({l.days}/{l.required} days). Alerts start after {l.required} days with expenses.
          </p>
        </div>
      ))}

      <section aria-labelledby="alerts-title" className="flex flex-col gap-3">
        <h2 id="alerts-title" className="font-semibold">
          Unusual spending · last 30 days
        </h2>
        {anomalies.isPending && <div className="card h-28 animate-pulse" aria-label="Loading" />}
        {anomalies.data?.length === 0 && (
          <p className="text-sm text-muted">
            Nothing unusual. Alerts appear when a day or week is well above your usual.
          </p>
        )}
        {anomalies.data?.map((a) => (
          <AnomalyCard key={a.id} alert={a} />
        ))}
      </section>
    </div>
  );
}
