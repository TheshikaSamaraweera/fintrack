import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ProfileForm } from './ProfileForm';
import { browserTimeZone } from '../lib/timeZone';

describe('ProfileForm', () => {
  it('pre-fills the browser time zone and submits normalized values', async () => {
    const onSubmit = vi.fn().mockResolvedValue(undefined);
    render(<ProfileForm submitLabel="Continue" onSubmit={onSubmit} />);

    expect(screen.getByLabelText('Time zone')).toHaveValue(browserTimeZone());

    await userEvent.type(screen.getByLabelText('Your name'), '  Navod ');
    await userEvent.clear(screen.getByLabelText('Currency'));
    await userEvent.type(screen.getByLabelText('Currency'), 'usd');
    await userEvent.click(screen.getByRole('button', { name: 'Continue' }));

    expect(onSubmit).toHaveBeenCalledWith(
      expect.objectContaining({ displayName: 'Navod', currency: 'USD', weekStart: 'MONDAY', timeZone: browserTimeZone() }),
    );
  });

  it('shows accessible validation errors and does not submit', async () => {
    const onSubmit = vi.fn();
    render(<ProfileForm submitLabel="Continue" onSubmit={onSubmit} />);
    await userEvent.clear(screen.getByLabelText('Currency'));
    await userEvent.type(screen.getByLabelText('Currency'), 'X1');
    await userEvent.click(screen.getByRole('button', { name: 'Continue' }));

    expect(await screen.findByText('Enter your name')).toBeInTheDocument();
    expect(screen.getByLabelText('Your name')).toHaveAttribute('aria-invalid', 'true');
    expect(screen.getByText(/3-letter currency code/)).toBeInTheDocument();
    expect(onSubmit).not.toHaveBeenCalled();
  });
});
