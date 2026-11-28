import { describe, expect, it, vi, beforeEach, afterEach } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { queryKeys } from '../api/endpoints';
import { PROFILE } from '../test/render';
import { OnboardingPage } from './OnboardingPage';

function renderStep(step: number, pool = '60000.00') {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  client.setQueryData(queryKeys.profile, PROFILE);
  client.setQueryData(queryKeys.pool, { balance: pool, incomeThisPeriod: pool, allocatedThisPeriod: '0.00', yearMonth: '2026-11' });
  client.setQueryData(queryKeys.accounts, []);
  render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[`/onboarding?step=${step}`]} future={{ v7_startTransition: true, v7_relativeSplatPath: true }}>
        <Routes>
          <Route path="/onboarding" element={<OnboardingPage />} />
          <Route path="/" element={<p>Home</p>} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe('OnboardingPage', () => {
  beforeEach(() => vi.stubGlobal('fetch', vi.fn(() => new Promise<Response>(() => {}))));
  afterEach(() => vi.unstubAllGlobals());

  it('step 3 shows what is left in the pool as amounts are allocated, and blocks over-allocation', async () => {
    renderStep(3);
    expect(screen.getByText('Step 3 of 4 · Split your money into envelopes')).toBeInTheDocument();
    expect(screen.getByText(/60,000\.00/)).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText('Amount to allocate to Personal'), '50000');
    expect(screen.getByText(/10,000\.00/)).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText('Amount to allocate to Family'), '20000');
    expect(screen.getByText(/more than your main pool/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Create accounts' }));
    expect(fetch).not.toHaveBeenCalled();
  });

  it('an onboarded user who opens step 1 goes home', () => {
    renderStep(1);
    expect(screen.getByText('Home')).toBeInTheDocument();
  });
});
