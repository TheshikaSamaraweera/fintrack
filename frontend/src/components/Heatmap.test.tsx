import { describe, expect, it } from 'vitest';
import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { HeatDay } from '../api/types';
import { renderWithData } from '../test/render';
import { Heatmap } from './Heatmap';

const day = (date: string, over: Partial<HeatDay>): HeatDay => ({
  date,
  kind: 'NO_LIMIT',
  spent: '0.00',
  limit: null,
  result: null,
  intensity: 0,
  ...over,
});

const days: HeatDay[] = [
  day('2026-11-01', { kind: 'SAVED', spent: '500.00', limit: '1000.00', result: '500.00', intensity: 2 }), // a Sunday
  day('2026-11-02', { kind: 'EXCEEDED', spent: '1900.00', limit: '1000.00', result: '-900.00', intensity: 4 }),
  day('2026-11-03', { kind: 'TODAY', spent: '120.00', limit: '1000.00' }),
  day('2026-11-04', { kind: 'FUTURE', spent: null, limit: '1000.00' }),
];

describe('Heatmap', () => {
  it('marks saved and exceeded days with a sign, not only color', () => {
    renderWithData(<Heatmap days={days} weekStart="MONDAY" locale="en-GB" />);
    const saved = screen.getByRole('button', { name: /Sun 1 Nov: saved/ });
    expect(saved).toHaveTextContent('1+');
    expect(screen.getByRole('button', { name: /Mon 2 Nov: over by/ })).toHaveTextContent('2−');
  });

  it('places the first day under its weekday', () => {
    const { container } = renderWithData(<Heatmap days={days} weekStart="MONDAY" />);
    const grid = container.querySelectorAll('.grid-cols-7')[1];
    // 1 Nov 2026 is a Sunday: six empty cells before it when weeks start on Monday.
    expect(grid?.querySelectorAll(':scope > span:empty').length).toBe(6);
  });

  it('shows the numbers for a tapped day', async () => {
    renderWithData(<Heatmap days={days} locale="en-GB" />);
    await userEvent.click(screen.getByRole('button', { name: /Mon 2 Nov/ }));
    expect(screen.getByRole('status')).toHaveTextContent(/over by .*900\.00 \(spent .*1,900\.00 of .*1,000\.00\)/);
  });
});
