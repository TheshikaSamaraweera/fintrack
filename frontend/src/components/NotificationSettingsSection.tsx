import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { pushApi, queryKeys } from '../api/endpoints';
import type { NotificationSettings, NotificationType } from '../api/types';
import { PUSH_TYPES } from '../lib/labels';
import { disablePush, enablePush, pushState, type PushState } from '../lib/push';
import { ErrorText } from './ErrorText';

const HOURS = [17, 18, 19, 20, 21, 22, 23];

const STATE_TEXT: Record<PushState, string> = {
  unsupported: "This browser can't receive push notifications. You'll still see everything in the app.",
  'needs-install': 'On iPhone and iPad, add FinTrack to your Home Screen (Share → Add to Home Screen) first.',
  blocked: 'Notifications are blocked for FinTrack in your browser settings.',
  off: 'Push notifications are off on this device.',
  on: 'Push notifications are on for this device.',
};

/** Push on this device, push types, and the evening reminder hour (SPEC §4.15, §4.17). */
export function NotificationSettingsSection() {
  const qc = useQueryClient();
  const config = useQuery({ queryKey: queryKeys.pushConfig, queryFn: pushApi.config });
  const settings = useQuery({ queryKey: queryKeys.notificationSettings, queryFn: pushApi.settings });
  const [state, setState] = useState<PushState | null>(null);
  const [tested, setTested] = useState<number | null>(null);

  useEffect(() => {
    void pushState().then(setState).catch(() => setState('unsupported'));
  }, []);

  const toggle = useMutation({
    mutationFn: async () => (state === 'on' ? disablePush() : enablePush(config.data?.publicKey ?? '')),
    onSuccess: async (next) => {
      setState(next);
      await qc.invalidateQueries({ queryKey: queryKeys.notificationSettings });
    },
  });
  const test = useMutation({ mutationFn: pushApi.test, onSuccess: (r) => setTested(r.sent) });
  const save = useMutation({
    mutationFn: (s: { eveningHour: number | null; pushTypes: NotificationType[] }) => pushApi.saveSettings(s),
    onSuccess: (data) => qc.setQueryData(queryKeys.notificationSettings, data),
  });

  const s: NotificationSettings | undefined = settings.data;
  const serverPush = config.data?.enabled ?? false;
  const update = (patch: Partial<Pick<NotificationSettings, 'eveningHour' | 'pushTypes'>>) => {
    if (!s) return;
    save.mutate({ eveningHour: s.eveningHour, pushTypes: s.pushTypes, ...patch });
  };

  return (
    <section className="card flex flex-col gap-4" aria-labelledby="notif-title">
      <h2 id="notif-title" className="font-semibold">
        Notifications
      </h2>

      <div>
        <p className="text-sm" role="status">
          {!serverPush ? 'Push notifications are not set up on this server.' : state ? STATE_TEXT[state] : 'Checking…'}
        </p>
        {serverPush && (state === 'on' || state === 'off') && (
          <div className="mt-3 grid grid-cols-2 gap-2">
            <button
              type="button"
              className={state === 'on' ? 'btn-secondary' : 'btn-primary'}
              disabled={toggle.isPending}
              onClick={() => toggle.mutate()}
            >
              {state === 'on' ? 'Turn off here' : 'Turn on here'}
            </button>
            <button type="button" className="btn-secondary" disabled={state !== 'on' || test.isPending} onClick={() => test.mutate()}>
              Send a test
            </button>
          </div>
        )}
        {tested !== null && (
          <p className="mt-2 text-sm text-muted" role="status">
            {tested > 0 ? 'Sent — it should arrive in a few seconds.' : 'No device received it. Try turning push off and on again.'}
          </p>
        )}
        <ErrorText error={toggle.error ?? test.error} />
      </div>

      {s && (
        <>
          <div>
            <label htmlFor="evening-hour" className="field-label">
              Evening reminder to log spending
            </label>
            <select
              id="evening-hour"
              value={s.eveningHour ?? ''}
              onChange={(e) => update({ eveningHour: e.target.value === '' ? null : Number(e.target.value) })}
              className="field-input"
            >
              <option value="">Off</option>
              {HOURS.map((h) => (
                <option key={h} value={h}>
                  {`${h}:00`}
                </option>
              ))}
            </select>
            <p className="mt-1 text-sm text-muted">Sent within the hour, and only if you haven't logged anything that day.</p>
          </div>

          <fieldset>
            <legend className="field-label">Send as push</legend>
            <div className="flex flex-col">
              {PUSH_TYPES.map((t) => (
                <label key={t.value} className="flex min-h-11 items-center gap-3 text-sm">
                  <input
                    type="checkbox"
                    checked={s.pushTypes.includes(t.value)}
                    onChange={(e) =>
                      update({
                        pushTypes: e.target.checked ? [...s.pushTypes, t.value] : s.pushTypes.filter((x) => x !== t.value),
                      })
                    }
                    className="size-5 accent-[var(--color-brand)]"
                  />
                  {t.label}
                </label>
              ))}
            </div>
            <p className="mt-1 text-sm text-muted">Everything still appears in the app's notification list.</p>
          </fieldset>
          <ErrorText error={save.error} />
        </>
      )}
    </section>
  );
}
