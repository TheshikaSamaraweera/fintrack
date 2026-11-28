import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { BottomNav } from './BottomNav';

describe('BottomNav', () => {
  it('shows the four tabs plus a centered add button, marking the active tab', async () => {
    const onAdd = vi.fn();
    render(
      <MemoryRouter initialEntries={["/goals"]} future={{ v7_startTransition: true, v7_relativeSplatPath: true }}>
        <BottomNav onAdd={onAdd} />
      </MemoryRouter>,
    );
    const nav = screen.getByRole('navigation', { name: 'Main' });
    const links = screen.getAllByRole('link').map((l) => l.textContent);
    expect(links).toEqual(['Home', 'Accounts', 'Goals', 'Insights']);
    expect(screen.getByRole('link', { name: 'Goals' })).toHaveAttribute('aria-current', 'page');
    expect(nav).toContainElement(screen.getByRole('button', { name: 'Add expense' }));

    await userEvent.click(screen.getByRole('button', { name: 'Add expense' }));
    expect(onAdd).toHaveBeenCalledOnce();
  });
});
