import { useInfiniteQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Link, useNavigate } from 'react-router-dom';
import { notificationsApi, queryKeys } from '../api/endpoints';
import type { AppNotification } from '../api/types';
import { Icon } from '../components/Icon';
import type { IconName } from '../lib/icons';

const ICONS: Record<AppNotification['type'], IconName> = {
  LIMIT_NEAR: 'alert',
  LIMIT_EXCEEDED: 'alert',
  WEEKLY_SUMMARY: 'chart',
  MONTHLY_SUMMARY: 'calendar',
  ANOMALY: 'alert',
  GOAL_MILESTONE: 'trophy',
  SALARY_EXPECTED: 'cash',
  EVENING_REMINDER: 'moon',
  BILL_DUE: 'repeat',
  FD_MATURITY: 'lock',
};

export function NotificationsPage() {
  const qc = useQueryClient();
  const navigate = useNavigate();
  const list = useInfiniteQuery({
    queryKey: [...queryKeys.notifications, 'all'],
    queryFn: ({ pageParam }) => notificationsApi.list(pageParam),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.nextCursor,
  });
  const invalidate = () => qc.invalidateQueries({ queryKey: queryKeys.notifications });
  const readAll = useMutation({
    mutationFn: notificationsApi.readAll,
    onSuccess: invalidate,
  });
  const read = useMutation({
    mutationFn: notificationsApi.read,
    onSuccess: invalidate,
  });
  const items = list.data?.pages.flatMap((p) => p.items) ?? [];
  const unread = list.data?.pages[0]?.unreadCount ?? 0;

  const open = (n: AppNotification) => {
    if (!n.read) read.mutate(n.id);
    if (n.link) navigate(n.link);
  };

  return (
    <div className="flex flex-col gap-4">
      <header className="flex items-center gap-2">
        <Link to="/" aria-label="Back" className="btn-icon -ml-2">
          <Icon name="back" className="size-6" />
        </Link>
        <h1 className="flex-1 text-2xl font-bold">Notifications</h1>
        {unread > 0 && (
          <button
            type="button"
            className="text-sm font-medium text-brand"
            onClick={() => readAll.mutate()}
            disabled={readAll.isPending}
          >
            Mark all read
          </button>
        )}
      </header>
      {list.isPending && <div className="card h-40 animate-pulse" aria-label="Loading" />}
      {list.isSuccess && items.length === 0 && (
        <p className="py-6 text-center text-sm text-muted">You're all caught up.</p>
      )}
      {items.length > 0 && (
        <ul className="card divide-y divide-line p-0">
          {items.map((n) => (
            <li key={n.id}>
              <button
                type="button"
                onClick={() => open(n)}
                className="flex w-full items-start gap-3 px-4 py-3 text-left"
              >
                <Icon
                  name={ICONS[n.type]}
                  className={`mt-0.5 size-5 shrink-0 ${n.read ? 'text-muted' : 'text-brand'}`}
                />
                <span className="min-w-0 flex-1">
                  <span className={`block ${n.read ? '' : 'font-semibold'}`}>
                    {!n.read && <span className="sr-only">Unread: </span>}
                    {n.title}
                  </span>
                  <span className="block text-sm text-muted">{n.body}</span>
                </span>
                {!n.read && <span className="mt-2 size-2.5 shrink-0 rounded-full bg-brand" aria-hidden />}
              </button>
            </li>
          ))}
        </ul>
      )}
      {list.hasNextPage && (
        <button
          type="button"
          className="btn-secondary"
          onClick={() => void list.fetchNextPage()}
          disabled={list.isFetchingNextPage}
        >
          Load more
        </button>
      )}
    </div>
  );
}
