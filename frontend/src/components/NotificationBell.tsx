import { Link } from 'react-router-dom';
import { useNotifications } from '../hooks/useMoneyData';
import { Icon } from './Icon';

/** Link to the notification center with the unread count (text, not just a dot). */
export function NotificationBell() {
  const { data } = useNotifications();
  const unread = data?.unreadCount ?? 0;
  return (
    <Link
      to="/notifications"
      aria-label={unread ? `Notifications, ${unread} unread` : 'Notifications'}
      className="btn-icon relative border border-line bg-surface"
    >
      <Icon name="bell" className="size-5" />
      {unread > 0 && (
        <span
          className="absolute -right-1 -top-1 min-w-5 rounded-full bg-exceeded px-1 text-center text-xs font-bold leading-5 text-white"
          aria-hidden
        >
          {unread > 99 ? '99+' : unread}
        </span>
      )}
    </Link>
  );
}
