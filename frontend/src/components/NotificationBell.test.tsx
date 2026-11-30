import { describe, expect, it } from 'vitest';
import { screen } from '@testing-library/react';
import { queryKeys } from '../api/endpoints';
import { renderWithData } from '../test/render';
import { NotificationBell } from './NotificationBell';

describe('NotificationBell', () => {
  it('states the unread count in its label', async () => {
    const { client } = renderWithData(<NotificationBell />);
    client.setQueryData(queryKeys.notifications, { items: [], unreadCount: 3, nextCursor: null });
    expect(await screen.findByRole('link', { name: 'Notifications, 3 unread' })).toHaveAttribute(
      'href',
      '/notifications',
    );
    expect(screen.getByText('3')).toBeInTheDocument();
  });
});
