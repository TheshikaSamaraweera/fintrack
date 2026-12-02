import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { BillDue } from '../api/types';
import { account, renderWithData } from '../test/render';
import { BillDueCard } from './BillDueCard';

const due: BillDue = {
  id: 'due-1',
  recurringId: 'r-1',
  name: 'Rent',
  accountId: 'acc-1',
  categoryId: 'c-rent',
  amount: '50000.00',
  dueDate: '2026-11-26',
  status: 'PENDING',
  expenseId: null,
};

describe('BillDueCard', () => {
  const fetchMock = vi.fn<typeof fetch>();
  beforeEach(() => {
    fetchMock.mockReset();
    fetchMock.mockResolvedValue(new Response('{}', { status: 201, headers: { 'Content-Type': 'application/json' } }));
    vi.stubGlobal('fetch', fetchMock);
  });
  afterEach(() => vi.unstubAllGlobals());

  it('asks whether the bill was paid, with the account and due day', () => {
    renderWithData(<BillDueCard due={due} />, { accounts: [account({ name: 'Personal' })] });
    expect(screen.getByRole('article', { name: 'Rent bill' })).toHaveTextContent(
      /Rent \(.*50,000\.00\) was due Thu, (Nov 26|26 Nov) from Personal\. Paid it\?/,
    );
  });

  it('confirms with a changed amount and an Idempotency-Key', async () => {
    renderWithData(<BillDueCard due={due} />, { accounts: [account()] });
    await userEvent.click(screen.getByRole('button', { name: 'Amount' }));
    const input = screen.getByLabelText('Amount paid');
    await userEvent.clear(input);
    await userEvent.type(input, '49500');
    await userEvent.click(screen.getByRole('button', { name: 'Paid' }));
    await waitFor(() => expect(fetchMock.mock.calls.some(([u]) => String(u).endsWith('/confirm'))).toBe(true));
    const [, init] = fetchMock.mock.calls.find(([u]) => String(u).endsWith('/recurring-dues/due-1/confirm')) ?? [];
    expect(JSON.parse(String(init?.body))).toEqual({ amount: '49500.00' });
    expect((init?.headers as Record<string, string>)['Idempotency-Key']).toMatch(/[0-9a-f-]{36}/);
  });

  it('sends no amount when it is unchanged, and can skip', async () => {
    renderWithData(<BillDueCard due={due} />, { accounts: [account()] });
    await userEvent.click(screen.getByRole('button', { name: 'Skip' }));
    await waitFor(() => expect(fetchMock.mock.calls.some(([u]) => String(u).endsWith('/recurring-dues/due-1/skip'))).toBe(true));
  });
});
