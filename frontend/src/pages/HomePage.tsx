import { Link } from 'react-router-dom';
import { Icon } from '../components/Icon';
import { useProfile } from '../hooks/useProfile';

function greeting(timeZone: string | undefined): string {
  let hour = 12;
  try {
    hour = Number(new Intl.DateTimeFormat('en-GB', { hour: 'numeric', hourCycle: 'h23', timeZone }).format(new Date()));
  } catch {
    /* unknown zone: fall back to a neutral greeting */
  }
  if (hour < 12) return 'Good morning';
  if (hour < 18) return 'Good afternoon';
  return 'Good evening';
}

export function HomePage() {
  const { data: profile } = useProfile();
  return (
    <div className="flex flex-col gap-4">
      <header className="flex items-center justify-between">
        <div>
          <p className="text-sm text-muted">{greeting(profile?.timeZone)}</p>
          <h1 className="text-2xl font-bold">{profile?.displayName}</h1>
        </div>
        <Link to="/settings" aria-label="Settings" className="btn-icon border border-line bg-surface">
          <Icon name="user" className="size-5" />
        </Link>
      </header>

      <section className="card" aria-labelledby="pool-title">
        <h2 id="pool-title" className="text-sm font-medium text-muted">
          Main pool
        </h2>
        <p className="mt-1 text-lg font-semibold">No income recorded yet</p>
        <p className="mt-2 text-sm text-muted">
          Recording your salary in {profile?.currency} and allocating it to accounts arrives in Phase 1.
        </p>
      </section>

      <section className="card" aria-labelledby="next-title">
        <h2 id="next-title" className="font-semibold">
          What's coming
        </h2>
        <ul className="mt-2 list-disc space-y-1 pl-5 text-sm text-muted">
          <li>Accounts (envelopes) with a fixed daily limit</li>
          <li>Quick-add expenses with a saved / exceeded result each day</li>
          <li>Weekly and monthly summaries with a heatmap</li>
          <li>Goals like "Buy a bike" with sweep-to-goal</li>
        </ul>
      </section>
    </div>
  );
}
