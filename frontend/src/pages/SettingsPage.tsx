import { useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Link, useNavigate } from 'react-router-dom';
import { profileApi, queryKeys } from '../api/endpoints';
import type { WeekStart } from '../api/types';
import { useAuth } from '../auth/useAuth';
import { useProfile } from '../hooks/useProfile';
import { Icon } from '../components/Icon';
import { ProfileForm } from '../components/ProfileForm';
import { SENSITIVITIES } from '../lib/labels';

export function SettingsPage() {
  const { data: profile } = useProfile();
  const { logout } = useAuth();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const [saved, setSaved] = useState(false);
  const update = useMutation({
    mutationFn: profileApi.update,
    onSuccess: (data) => {
      queryClient.setQueryData(queryKeys.profile, data);
      setSaved(true);
    },
  });

  return (
    <div className="flex flex-col gap-4">
      <header className="flex items-center gap-2">
        <Link to="/" aria-label="Back" className="btn-icon -ml-2">
          <Icon name="back" className="size-6" />
        </Link>
        <h1 className="text-2xl font-bold">Settings</h1>
      </header>

      <section className="card" aria-labelledby="profile-title">
        <h2 id="profile-title" className="mb-4 font-semibold">
          Profile
        </h2>
        {profile && (
          <ProfileForm
            key={profile.timeZone}
            submitLabel="Save"
            initial={{
              displayName: profile.displayName,
              currency: profile.currency,
              timeZone: profile.timeZone,
              weekStart: profile.weekStart as WeekStart | undefined,
            }}
            onSubmit={async (values) => {
              setSaved(false);
              await update.mutateAsync(values);
            }}
          />
        )}
        {saved && (
          <p role="status" className="mt-3 text-sm text-saved">
            ✓ Saved
          </p>
        )}
      </section>

      {profile?.onboarded && (
        <section className="card" aria-labelledby="alerts-title">
          <h2 id="alerts-title" className="font-semibold">
            Spending alerts
          </h2>
          <p className="mt-1 text-sm text-muted">How unusual a day must be before we point it out.</p>
          <div role="radiogroup" aria-label="Alert sensitivity" className="mt-3 grid grid-cols-3 gap-2">
            {SENSITIVITIES.map((s) => {
              const selected = (profile.anomalySensitivity ?? 'NORMAL') === s.value;
              return (
                <button
                  key={s.value}
                  type="button"
                  role="radio"
                  aria-checked={selected}
                  disabled={update.isPending}
                  onClick={() =>
                    update.mutate({
                      displayName: profile.displayName ?? '',
                      currency: profile.currency ?? 'LKR',
                      timeZone: profile.timeZone ?? 'UTC',
                      weekStart: profile.weekStart,
                      locale: profile.locale,
                      anomalySensitivity: s.value,
                    })
                  }
                  className={`min-h-14 rounded-xl border px-2 text-sm ${
                    selected ? 'border-brand bg-brand/10 font-semibold text-brand' : 'border-line'
                  }`}
                >
                  {s.label}
                  <span className="block text-xs font-normal text-muted">{s.hint}</span>
                </button>
              );
            })}
          </div>
        </section>
      )}

      <Link to="/settings/categories" className="card flex min-h-14 items-center gap-3">
        <Icon name="tag" className="size-5 text-muted" />
        <span className="flex-1 font-medium">Categories</span>
        <Icon name="chevron" className="size-5 text-muted" />
      </Link>

      <button
        type="button"
        className="btn-secondary"
        onClick={async () => {
          await logout();
          navigate('/login', { replace: true });
        }}
      >
        Log out
      </button>
    </div>
  );
}
