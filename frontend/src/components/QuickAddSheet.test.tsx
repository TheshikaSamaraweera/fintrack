import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { queryKeys } from '../api/endpoints';
import type { Account } from '../api/types';
import { account, category, renderWithData } from '../test/render';
import { list, remove } from '../lib/offlineQueue';
import { QuickAddSheet } from './QuickAddSheet';

function json(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

describe('QuickAddSheet', () => {
  const fetchMock = vi.fn<typeof fetch>();
  const categories = [category('c-rent', 'Rent', 0, 0), category('c-food', 'Food', 12, 1), category('c-fuel', 'Fuel', 3, 2)];

  beforeEach(() => {
    fetchMock.mockReset();
    vi.stubGlobal('fetch', fetchMock);
    localStorage.clear();
  });
  afterEach(() => vi.unstubAllGlobals());

  it('orders categories by recent use, and asks for amount and category before saving', async () => {
    renderWithData(<QuickAddSheet open onOpenChange={() => {}} />, { accounts: [account()], categories });
    const chips = screen.getAllByRole('button', { pressed: false }).map((b) => b.textContent);
    expect(chips.slice(0, 3)).toEqual(['Food', 'Fuel', 'Rent']);
    await userEvent.click(screen.getByRole('button', { name: 'Save expense' }));
    expect(screen.getByText(/Enter an amount/)).toBeInTheDocument();
    expect(screen.getByText('Choose a category')).toBeInTheDocument();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('suggests a category from the note while none is picked', async () => {
    fetchMock.mockImplementation((input) =>
      Promise.resolve(
        String(input).includes('/categories/suggest?note=kottu')
          ? json(200, { categoryId: 'c-fuel', source: 'MODEL', confidence: 0.9 })
          : json(200, { categoryId: 'c-food', source: 'MOST_USED', confidence: null }),
      ),
    );
    renderWithData(<QuickAddSheet open onOpenChange={() => {}} />, { accounts: [account()], categories });
    await userEvent.click(screen.getByRole('button', { name: /Add note/ }));
    await userEvent.type(screen.getByLabelText(/Note/), 'kottu');

    const chip = await screen.findByRole('button', { name: /Fuel\s*Suggested/ }, { timeout: 2000 });
    const chips = screen.getAllByRole('button', { pressed: false }).map((b) => b.textContent);
    expect(chips[0]).toBe('FuelSuggested'); // moved first
    await userEvent.click(chip);
    expect(screen.getByRole('button', { name: 'Fuel' })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.queryByText('Suggested')).not.toBeInTheDocument();
  });

  it('saves optimistically with an Idempotency-Key and closes at once', async () => {
    let resolve: (r: Response) => void = () => {};
    fetchMock.mockImplementation((input) =>
      String(input).endsWith('/expenses') ? new Promise((r) => (resolve = r)) : Promise.resolve(json(200, [])),
    );
    const onOpenChange = vi.fn();
    const { client } = renderWithData(<QuickAddSheet open onOpenChange={onOpenChange} />, {
      accounts: [account()],
      categories,
    });

    await userEvent.type(screen.getByLabelText(/Amount/), '1200');
    await userEvent.click(screen.getByRole('button', { name: /Food/ }));
    await userEvent.click(screen.getByRole('button', { name: 'Save expense' }));

    expect(onOpenChange).toHaveBeenCalledWith(false);
    await waitFor(() => expect(client.getQueryData<Account[]>(queryKeys.accounts)?.[0]?.balance).toBe('48800.00'));
    const [url, init] = fetchMock.mock.calls.find(([u]) => String(u).endsWith('/expenses')) ?? [];
    expect(url).toBe('/api/v1/expenses');
    expect((init?.headers as Record<string, string>)['Idempotency-Key']).toMatch(/[0-9a-f-]{36}/);
    expect(JSON.parse(String(init?.body))).toMatchObject({ accountId: 'acc-1', amount: '1200.00', categoryId: 'c-food' });
    resolve(json(201, {}));
  });

  it('rolls back and reopens with the draft when the server rejects it', async () => {
    // Refetches after the failure never answer, so the cache shows exactly what the rollback restored.
    fetchMock.mockImplementation((input) =>
      String(input).endsWith('/expenses')
        ? Promise.resolve(json(409, { status: 409, code: 'PERIOD_CLOSED', detail: 'closed' }))
        : new Promise<Response>(() => {}),
    );
    const onOpenChange = vi.fn();
    const { client } = renderWithData(<QuickAddSheet open onOpenChange={onOpenChange} />, {
      accounts: [account()],
      categories,
    });
    await userEvent.type(screen.getByLabelText(/Amount/), '99');
    await userEvent.click(screen.getByRole('button', { name: /Food/ }));
    await userEvent.click(screen.getByRole('button', { name: 'Save expense' }));

    await waitFor(() => expect(onOpenChange).toHaveBeenLastCalledWith(true));
    expect(client.getQueryData<Account[]>(queryKeys.accounts)?.[0]?.balance).toBe('50000.00');
    expect(screen.getByLabelText(/Amount/)).toHaveValue('99');
    expect(screen.getByRole('alert')).toHaveTextContent(/month is closed/);
  });

  it('offline: keeps the expense on the device with its key and keeps the optimistic balance', async () => {
    for (const item of await list()) await remove(item.key);
    vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(false);
    const onOpenChange = vi.fn();
    const { client } = renderWithData(<QuickAddSheet open onOpenChange={onOpenChange} />, {
      accounts: [account()],
      categories,
    });
    await userEvent.type(screen.getByLabelText(/Amount/), '250');
    await userEvent.click(screen.getByRole('button', { name: /Food/ }));
    await userEvent.click(screen.getByRole('button', { name: 'Save expense' }));

    await waitFor(async () => expect(await list()).toHaveLength(1));
    const [queued] = await list();
    expect(queued?.body).toMatchObject({ accountId: 'acc-1', amount: '250.00', categoryId: 'c-food' });
    expect(queued?.body.occurredAt).toMatch(/^\d{4}-\d{2}-\d{2}T/);
    expect(queued?.key).toMatch(/[0-9a-f-]{36}/);
    expect(fetchMock.mock.calls.some(([u]) => String(u).endsWith('/expenses'))).toBe(false);
    expect(client.getQueryData<Account[]>(queryKeys.accounts)?.[0]?.balance).toBe('49750.00');
    expect(onOpenChange).not.toHaveBeenCalledWith(true);
    vi.restoreAllMocks();
  });
});
