import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { AnomalyAlert } from '../api/types';
import { renderWithData } from '../test/render';
import { AnomalyCard } from './AnomalyCard';

const alert: AnomalyAlert = {
  id: 'a1',
  accountId: 'acc-1',
  accountName: 'Personal',
  categoryId: 'c1',
  categoryName: 'Food',
  scope: 'DAY',
  businessDate: '2026-11-28',
  observed: '2100.00',
  baseline: '800.00',
  ratio: '2.62',
  message: 'Food on Saturday was 2,100 — 2.6× your usual Saturday (≈ 800).',
  label: null,
  createdAt: '2026-11-29T00:00:00Z',
  sources: ['RULE'],
};

describe('AnomalyCard', () => {
  const fetchMock = vi.fn<typeof fetch>();
  beforeEach(() => {
    fetchMock.mockReset();
    fetchMock.mockResolvedValue(new Response('{}', { status: 200, headers: { 'Content-Type': 'application/json' } }));
    vi.stubGlobal('fetch', fetchMock);
  });
  afterEach(() => vi.unstubAllGlobals());

  it('says when the pattern model found it too', () => {
    const { unmount } = renderWithData(<AnomalyCard alert={alert} />);
    expect(screen.queryByText(/pattern model/)).not.toBeInTheDocument();
    unmount();
    renderWithData(<AnomalyCard alert={{ ...alert, sources: ['RULE', 'ML'] }} />);
    expect(screen.getByText('Also found by your pattern model')).toBeInTheDocument();
  });

  it('marks alerts only the model found', () => {
    renderWithData(<AnomalyCard alert={{ ...alert, sources: ['ML'] }} />);
    expect(screen.getByText('Found by your pattern model')).toBeInTheDocument();
  });

  it('shows the specific message and records "One-time"', async () => {
    renderWithData(<AnomalyCard alert={alert} />);
    expect(screen.getByText(alert.message)).toBeInTheDocument();
    const oneTime = screen.getByRole('button', { name: 'One-time' });
    expect(oneTime).toHaveAttribute('aria-pressed', 'false');
    await userEvent.click(oneTime);
    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
    const [url, init] = fetchMock.mock.calls[0] ?? [];
    expect(String(url)).toContain('/insights/anomalies/a1/label');
    expect(JSON.parse(String(init?.body))).toEqual({ label: 'ONE_TIME' });
  });

  it('shows the current label as pressed', () => {
    renderWithData(<AnomalyCard alert={{ ...alert, label: 'EXPECTED' }} />);
    expect(screen.getByRole('button', { name: 'Expected' })).toHaveAttribute('aria-pressed', 'true');
  });
});
