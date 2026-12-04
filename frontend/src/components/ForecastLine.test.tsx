import { describe, expect, it } from 'vitest';
import { screen } from '@testing-library/react';
import { renderWithData } from '../test/render';
import { ForecastLine } from './ForecastLine';

describe('ForecastLine', () => {
  it('says the account is on track with what should be left', () => {
    renderWithData(
      <ForecastLine
        forecast={{ projectedSpend: '45700.00', projectedBalance: '4300.00', overspendBy: null, computedAt: '' }}
      />,
    );
    const status = screen.getByRole('status', { name: 'Month-end forecast' });
    expect(status).toHaveTextContent(/Projected month-end spend.*45,700/);
    expect(status).toHaveTextContent(/On track — about .*4,300.* left at month end/);
  });

  it('says a likely overspend in words, not only color', () => {
    renderWithData(
      <ForecastLine
        forecast={{ projectedSpend: '47990.00', projectedBalance: '-2990.00', overspendBy: '2990.00', computedAt: '' }}
      />,
    );
    expect(screen.getByRole('status')).toHaveTextContent(/Likely to overspend by .*2,990/);
  });

  it('shows nothing without a recent forecast', () => {
    const { container } = renderWithData(<ForecastLine forecast={null} />);
    expect(container).toBeEmptyDOMElement();
  });
});
