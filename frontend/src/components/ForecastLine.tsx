import type { Forecast } from '../api/types';
import { Icon } from './Icon';
import { Money } from './Money';

/** Month-end projection from the nightly model (SPEC §11 Phase 4). Overspend is said in words, not just color. */
export function ForecastLine({ forecast }: { forecast: Forecast | null }) {
  if (!forecast) return null;
  const over = forecast.overspendBy !== null;
  return (
    <div
      role="status"
      aria-label="Month-end forecast"
      className={`flex gap-3 rounded-2xl border p-3 text-sm ${
        over ? 'border-exceeded/40 bg-exceeded/10' : 'border-line'
      }`}
    >
      <Icon name={over ? 'alert' : 'chart'} className={`size-5 shrink-0 ${over ? 'text-exceeded' : 'text-saved'}`} />
      <div>
        <p>
          Projected month-end spend <strong><Money amount={forecast.projectedSpend} /></strong>
        </p>
        {over ? (
          <p className="font-medium text-exceeded">
            Likely to overspend by <Money amount={forecast.overspendBy} />
          </p>
        ) : (
          <p className="text-muted">
            On track — about <Money amount={forecast.projectedBalance} /> left at month end
          </p>
        )}
      </div>
    </div>
  );
}
