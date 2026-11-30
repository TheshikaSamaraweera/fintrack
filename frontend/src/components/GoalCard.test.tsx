import { describe, expect, it } from 'vitest';
import { screen } from '@testing-library/react';
import type { Goal } from '../api/types';
import { renderWithData } from '../test/render';
import { GoalCard } from './GoalCard';

const goal: Goal = {
  id: 'g1',
  name: 'Laptop',
  icon: 'target',
  targetAmount: '120000.00',
  targetDate: '2027-05-24',
  priority: 1,
  status: 'ACTIVE',
  achievedAt: null,
  contributedLast30Days: '9000.00',
  projection: {
    saved: '30000.00',
    remaining: '90000.00',
    progressPercent: 25,
    requiredPerMonth: '15000.00',
    requiredPerDay: '500.00',
    pacePerDay: '300.00',
    projectedDate: '2027-08-28',
    pace: 'BEHIND',
    days: 96,
    statusLine: 'Behind by 96 days',
  },
};

describe('GoalCard', () => {
  it('shows progress, what is left and the status line', () => {
    renderWithData(<GoalCard goal={goal} />);
    expect(screen.getByRole('link', { name: 'Laptop, 25% saved' })).toHaveAttribute('href', '/goals/g1');
    expect(screen.getByText('25%')).toBeInTheDocument();
    expect(screen.getByText(/to go/)).toHaveTextContent('90,000.00 to go');
    expect(screen.getByText('Behind by 96 days')).toHaveClass('text-exceeded');
    expect(screen.getByText(/At your pace/)).toHaveTextContent('2027');
  });

  it('labels an achieved goal in text', () => {
    renderWithData(<GoalCard goal={{ ...goal, status: 'ACHIEVED' }} />);
    expect(screen.getByText('✓ Achieved')).toBeInTheDocument();
  });
});
