import { describe, expect, it } from 'vitest';
import { screen } from '@testing-library/react';
import { renderWithData } from '../test/render';
import { ResultBadge } from './ResultBadge';

describe('ResultBadge', () => {
  it('states the result in words and amount, not only color', () => {
    renderWithData(
      <>
        <ResultBadge status="SAVED" amount="300.00" />
        <ResultBadge status="EXCEEDED" amount="-500.00" />
        <ResultBadge status="ON_TARGET" amount="0.00" />
      </>,
    );
    expect(screen.getByText(/Saved/)).toHaveTextContent(/Saved\s+.*300\.00/);
    expect(screen.getByText(/Exceeded/)).toHaveTextContent(/Exceeded\s+.*500\.00/);
    expect(screen.getByText(/Exceeded/).textContent).not.toContain('−');
    expect(screen.getByText('On target')).toBeInTheDocument();
  });
});
