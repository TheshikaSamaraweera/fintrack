import { useMemo, useState } from 'react';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { ApiError } from '../api/client';
import type { ProfileRequest, WeekStart } from '../api/types';
import { browserTimeZone } from '../lib/timeZone';

const WEEK_DAYS: WeekStart[] = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY'];
const COMMON_CURRENCIES = ['LKR', 'USD', 'EUR', 'GBP', 'INR', 'AED', 'AUD', 'CAD', 'SGD', 'JPY'];

function supported(kind: 'timeZone' | 'currency'): string[] {
  try {
    return Intl.supportedValuesOf(kind);
  } catch {
    return [];
  }
}

const schema = z.object({
  displayName: z.string().trim().min(1, 'Enter your name').max(60, 'At most 60 characters'),
  currency: z
    .string()
    .trim()
    .toUpperCase()
    .regex(/^[A-Z]{3}$/, 'Use a 3-letter currency code, e.g. LKR'),
  timeZone: z.string().min(1, 'Choose your time zone'),
  weekStart: z.enum(['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY']),
});

type Values = z.infer<typeof schema>;
type FieldName = keyof Values;

interface Props {
  initial?: Partial<Values>;
  submitLabel: string;
  onSubmit: (values: ProfileRequest) => Promise<void>;
}

export function ProfileForm({ initial, submitLabel, onSubmit }: Props) {
  const [formError, setFormError] = useState<string | null>(null);
  const timeZones = useMemo(() => {
    const zones = supported('timeZone');
    const current = initial?.timeZone ?? browserTimeZone();
    return zones.includes(current) ? zones : [current, ...zones];
  }, [initial?.timeZone]);
  const currencies = useMemo(() => {
    const all = supported('currency');
    return [...COMMON_CURRENCIES, ...all.filter((c) => !COMMON_CURRENCIES.includes(c))];
  }, []);

  const {
    register,
    handleSubmit,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<Values>({
    resolver: zodResolver(schema),
    defaultValues: {
      displayName: initial?.displayName ?? '',
      currency: initial?.currency ?? 'LKR',
      timeZone: initial?.timeZone ?? browserTimeZone(),
      weekStart: initial?.weekStart ?? 'MONDAY',
    },
  });

  const submit = handleSubmit(async (values) => {
    setFormError(null);
    try {
      await onSubmit({ ...values, locale: navigator.language || 'en' });
    } catch (e) {
      if (e instanceof ApiError && Object.keys(e.fieldErrors).length > 0) {
        for (const [field, message] of Object.entries(e.fieldErrors)) {
          if (field in schema.shape) setError(field as FieldName, { message });
          else setFormError(message);
        }
      } else {
        setFormError(e instanceof Error ? e.message : 'Something went wrong. Try again.');
      }
    }
  });

  const fieldProps = (name: FieldName) => ({
    id: name,
    'aria-invalid': errors[name] ? true : undefined,
    'aria-describedby': errors[name] ? `${name}-error` : undefined,
  });
  const fieldError = (name: FieldName) =>
    errors[name] && (
      <p id={`${name}-error`} className="field-error">
        {errors[name]?.message}
      </p>
    );

  return (
    <form onSubmit={submit} noValidate className="flex flex-col gap-4">
      <div>
        <label htmlFor="displayName" className="field-label">
          Your name
        </label>
        <input autoComplete="given-name" className="field-input" {...fieldProps('displayName')} {...register('displayName')} />
        {fieldError('displayName')}
      </div>
      <div>
        <label htmlFor="currency" className="field-label">
          Currency
        </label>
        <input
          list="currency-options"
          autoCapitalize="characters"
          maxLength={3}
          className="field-input uppercase"
          {...fieldProps('currency')}
          {...register('currency')}
        />
        <datalist id="currency-options">
          {currencies.map((c) => (
            <option key={c} value={c} />
          ))}
        </datalist>
        {fieldError('currency')}
      </div>
      <div>
        <label htmlFor="timeZone" className="field-label">
          Time zone
        </label>
        <select className="field-input" {...fieldProps('timeZone')} {...register('timeZone')}>
          {timeZones.map((z) => (
            <option key={z} value={z}>
              {z.replaceAll('_', ' ')}
            </option>
          ))}
        </select>
        <p className="mt-1 text-xs text-muted">Your days close at midnight in this time zone.</p>
        {fieldError('timeZone')}
      </div>
      <div>
        <label htmlFor="weekStart" className="field-label">
          Week starts on
        </label>
        <select className="field-input" {...fieldProps('weekStart')} {...register('weekStart')}>
          {WEEK_DAYS.map((d) => (
            <option key={d} value={d}>
              {d.charAt(0) + d.slice(1).toLowerCase()}
            </option>
          ))}
        </select>
        {fieldError('weekStart')}
      </div>
      {formError && (
        <p role="alert" className="rounded-xl bg-exceeded/10 px-3 py-2 text-sm text-exceeded">
          {formError}
        </p>
      )}
      <button type="submit" className="btn-primary mt-2" disabled={isSubmitting}>
        {isSubmitting ? 'Saving…' : submitLabel}
      </button>
    </form>
  );
}
