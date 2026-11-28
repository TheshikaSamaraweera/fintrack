import { describe, expect, it } from 'vitest';
import { screen } from '@testing-library/react';
import { renderWithData } from '../test/render';
import { LimitRing } from './LimitRing';

describe('LimitRing', () => {
  it('shows what is left under the limit', () => {
    renderWithData(
      <LimitRing today={{ date: '2026-11-24', limit: '1500.00', spent: '1200.00', remaining: '300.00', status: 'SAVED' }} />,
    );
    expect(screen.getByText(/300\.00 left/)).toBeInTheDocument();
    expect(screen.getByText(/of .*1,500\.00 today/)).toBeInTheDocument();
  });

  it('shows the overspend in text when the limit is exceeded', () => {
    renderWithData(
      <LimitRing today={{ date: '2026-11-25', limit: '1500.00', spent: '2000.00', remaining: '-500.00', status: 'EXCEEDED' }} />,
    );
    expect(screen.getByText(/Over by .*500\.00/)).toBeInTheDocument();
  });

  it('handles accounts without a limit', () => {
    renderWithData(<LimitRing today={{ date: '2026-11-25', limit: null, spent: '20.00', remaining: null, status: null }} />);
    expect(screen.getByText('No daily limit')).toBeInTheDocument();
  });
});
