import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { useState } from 'react';
import { ApiError } from '../api/client';
import type { Credentials } from '../api/endpoints';

const schema = z.object({
  email: z.string().trim().email('Enter a valid email'),
  password: z.string().min(8, 'At least 8 characters').max(128, 'At most 128 characters'),
});

interface Props {
  submitLabel: string;
  passwordAutoComplete: 'current-password' | 'new-password';
  onSubmit: (c: Credentials) => Promise<void>;
}

export function AuthForm({ submitLabel, passwordAutoComplete, onSubmit }: Props) {
  const [formError, setFormError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<Credentials>({ resolver: zodResolver(schema) });

  const submit = handleSubmit(async (values) => {
    setFormError(null);
    try {
      await onSubmit(values);
    } catch (e) {
      if (e instanceof ApiError) {
        for (const [field, message] of Object.entries(e.fieldErrors)) {
          if (field === 'email' || field === 'password') setError(field, { message });
        }
        setFormError(
          e.code === 'RATE_LIMITED' ? 'Too many attempts. Wait a minute and try again.' : e.message,
        );
      } else {
        setFormError('Something went wrong. Try again.');
      }
    }
  });

  return (
    <form onSubmit={submit} noValidate className="flex flex-col gap-4">
      <div>
        <label htmlFor="email" className="field-label">
          Email
        </label>
        <input
          id="email"
          type="email"
          inputMode="email"
          autoComplete="email"
          className="field-input"
          aria-invalid={errors.email ? true : undefined}
          aria-describedby={errors.email ? 'email-error' : undefined}
          {...register('email')}
        />
        {errors.email && (
          <p id="email-error" className="field-error">
            {errors.email.message}
          </p>
        )}
      </div>
      <div>
        <label htmlFor="password" className="field-label">
          Password
        </label>
        <input
          id="password"
          type="password"
          autoComplete={passwordAutoComplete}
          className="field-input"
          aria-invalid={errors.password ? true : undefined}
          aria-describedby={errors.password ? 'password-error' : undefined}
          {...register('password')}
        />
        {errors.password && (
          <p id="password-error" className="field-error">
            {errors.password.message}
          </p>
        )}
      </div>
      {formError && (
        <p role="alert" className="rounded-xl bg-exceeded/10 px-3 py-2 text-sm text-exceeded">
          {formError}
        </p>
      )}
      <button type="submit" className="btn-primary mt-2" disabled={isSubmitting}>
        {isSubmitting ? 'Please wait…' : submitLabel}
      </button>
    </form>
  );
}
