import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { Goal, SweepSuggestion } from '../api/types';
import { renderWithData } from '../test/render';
import { SweepSuggestionCard } from './SweepSuggestionCard';

const suggestion: SweepSuggestion = {
  id: 's1',
  accountId: 'acc-1',
  accountName: 'Personal',
  goalId: 'g1',
  goalName: 'Laptop',
  amount: '700.00',
  businessDate: '2026-11-24',
  expiresOn: '2026-11-27',
  status: 'PENDING',
  journalId: null,
  message: '',
};
const goal = (id: string, name: string): Goal => ({ id, name, status: 'ACTIVE', priority: 1 }) as Goal;

describe('SweepSuggestionCard', () => {
  const fetchMock = vi.fn<typeof fetch>();
  beforeEach(() => {
    fetchMock.mockReset();
    fetchMock.mockResolvedValue(new Response('{}', { status: 200, headers: { 'Content-Type': 'application/json' } }));
    vi.stubGlobal('fetch', fetchMock);
  });
  afterEach(() => vi.unstubAllGlobals());

  it('moves the money to another goal after "Change goal"', async () => {
    renderWithData(<SweepSuggestionCard suggestion={suggestion} goals={[goal('g1', 'Laptop'), goal('g2', 'Trip')]} />);
    expect(screen.getByText(/Move it to/)).toHaveTextContent('Move it to Laptop?');
    await userEvent.click(screen.getByRole('button', { name: 'Change goal' }));
    await userEvent.selectOptions(screen.getByLabelText('Goal'), 'g2');
    expect(screen.getByText(/Move it to/)).toHaveTextContent('Move it to Trip?');
    await userEvent.click(screen.getByRole('button', { name: 'Move it' }));
    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
    const [url, init] = fetchMock.mock.calls[0] ?? [];
    expect(String(url)).toContain('/sweep-suggestions/s1/accept');
    expect(JSON.parse(String(init?.body))).toEqual({ goalId: 'g2' });
  });

  it('can be dismissed', async () => {
    renderWithData(<SweepSuggestionCard suggestion={suggestion} goals={[goal('g1', 'Laptop')]} />);
    expect(screen.getByRole('button', { name: 'Change goal' })).toBeDisabled();
    await userEvent.click(screen.getByRole('button', { name: 'Dismiss' }));
    await waitFor(() => expect(String(fetchMock.mock.calls[0]?.[0])).toContain('/sweep-suggestions/s1/dismiss'));
  });
});
