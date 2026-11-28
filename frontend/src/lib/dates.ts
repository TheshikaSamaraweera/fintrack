/** Business dates are "YYYY-MM-DD" strings in the user's time zone; these helpers never use the device zone. */

export function todayIn(timeZone: string | undefined, now = new Date()): string {
  try {
    return new Intl.DateTimeFormat('en-CA', { timeZone, year: 'numeric', month: '2-digit', day: '2-digit' }).format(now);
  } catch {
    return now.toISOString().slice(0, 10);
  }
}

/** Adds days to a YYYY-MM-DD date (calendar math in UTC so DST never shifts it). */
export function addDays(date: string, days: number): string {
  const d = new Date(`${date}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() + days);
  return d.toISOString().slice(0, 10);
}

/** The first day of the week containing {@code date}. weekStart: MONDAY…SUNDAY. */
export function startOfWeek(date: string, weekStart = 'MONDAY'): string {
  const order = ['SUNDAY', 'MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY'];
  const startIdx = Math.max(0, order.indexOf(weekStart));
  const dow = new Date(`${date}T00:00:00Z`).getUTCDay();
  return addDays(date, -((dow - startIdx + 7) % 7));
}

export function formatDay(date: string, locale?: string, opts: Intl.DateTimeFormatOptions = {}): string {
  return new Intl.DateTimeFormat(locale, { weekday: 'short', day: 'numeric', month: 'short', timeZone: 'UTC', ...opts })
    .format(new Date(`${date}T00:00:00Z`));
}

/** Converts a local date + time in the user's zone to an ISO instant with offset, for occurredAt. */
export function zonedDateTimeToIso(date: string, time: string, timeZone: string): string {
  const [y, m, d] = date.split('-').map(Number) as [number, number, number];
  const [hh, mm] = time.split(':').map(Number) as [number, number];
  const guess = Date.UTC(y, m - 1, d, hh, mm);
  const offset = zoneOffsetMinutes(timeZone, new Date(guess));
  let instant = guess - offset * 60_000;
  const offset2 = zoneOffsetMinutes(timeZone, new Date(instant));
  if (offset2 !== offset) instant = guess - offset2 * 60_000;
  return new Date(instant).toISOString();
}

function zoneOffsetMinutes(timeZone: string, at: Date): number {
  const parts = new Intl.DateTimeFormat('en-US', {
    timeZone,
    hourCycle: 'h23',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  }).formatToParts(at);
  const get = (t: string) => Number(parts.find((p) => p.type === t)?.value);
  const asUtc = Date.UTC(get('year'), get('month') - 1, get('day'), get('hour'), get('minute'));
  return Math.round((asUtc - (at.getTime() - at.getUTCSeconds() * 1000 - at.getUTCMilliseconds())) / 60_000);
}

/** Local time "HH:mm" of an instant in the user's zone. */
export function timeIn(iso: string, timeZone: string | undefined): string {
  return new Intl.DateTimeFormat('en-GB', { timeZone, hour: '2-digit', minute: '2-digit', hourCycle: 'h23' })
    .format(new Date(iso));
}
