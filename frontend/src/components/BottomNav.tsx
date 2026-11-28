import { NavLink } from 'react-router-dom';
import { Icon } from './Icon';
import type { IconName } from '../lib/icons';

const tabs: { to: string; label: string; icon: IconName }[] = [
  { to: '/', label: 'Home', icon: 'home' },
  { to: '/accounts', label: 'Accounts', icon: 'wallet' },
  { to: '/goals', label: 'Goals', icon: 'target' },
  { to: '/insights', label: 'Insights', icon: 'chart' },
];

function Tab({ to, label, icon }: (typeof tabs)[number]) {
  return (
    <NavLink
      to={to}
      end={to === '/'}
      className={({ isActive }) =>
        `flex min-h-14 flex-1 flex-col items-center justify-center gap-0.5 text-xs font-medium ${
          isActive ? 'text-brand' : 'text-muted'
        }`
      }
    >
      <Icon name={icon} className="size-6" />
      {label}
    </NavLink>
  );
}

export function BottomNav({ onAdd }: { onAdd: () => void }) {
  return (
    <nav
      aria-label="Main"
      className="fixed inset-x-0 bottom-0 z-40 border-t border-line bg-surface/95 backdrop-blur"
    >
      <div className="mx-auto flex max-w-md items-stretch px-2 pb-[env(safe-area-inset-bottom)]">
        {tabs.slice(0, 2).map((t) => (
          <Tab key={t.to} {...t} />
        ))}
        <div className="flex flex-1 items-center justify-center">
          <button
            type="button"
            onClick={onAdd}
            aria-label="Add expense"
            className="-mt-6 flex size-14 items-center justify-center rounded-full bg-brand text-white shadow-lg shadow-brand/30 active:scale-95"
          >
            <Icon name="plus" className="size-7" />
          </button>
        </div>
        {tabs.slice(2).map((t) => (
          <Tab key={t.to} {...t} />
        ))}
      </div>
    </nav>
  );
}
