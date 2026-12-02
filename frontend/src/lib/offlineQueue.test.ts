import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../api/client';
import type { ExpenseRequest } from '../api/types';
import { enqueue, flush, list, redateToNow, remove } from './offlineQueue';

const body = (amount: string): ExpenseRequest => ({ accountId: 'acc', amount, categoryId: 'cat', excludedFromLimit: false });

describe('offline expense queue', () => {
  beforeEach(async () => {
    for (const item of await list()) await remove(item.key);
  });

  it('stamps "now" expenses with the time they were added and keeps them oldest first', async () => {
    await enqueue(body('100.00'), 'k1', new Date('2026-11-24T10:00:00Z'));
    await enqueue({ ...body('50.00'), occurredAt: '2026-11-20T06:30:00Z' }, 'k2', new Date('2026-11-24T11:00:00Z'));
    const items = await list();
    expect(items.map((i) => i.key)).toEqual(['k1', 'k2']);
    expect(items[0]?.body.occurredAt).toBe('2026-11-24T10:00:00.000Z');
    expect(items[1]?.body.occurredAt).toBe('2026-11-20T06:30:00Z');
  });

  it('sends each item with its own key and removes it once accepted', async () => {
    await enqueue(body('1.00'), 'a', new Date('2026-11-24T10:00:00Z'));
    await enqueue(body('2.00'), 'b', new Date('2026-11-24T10:01:00Z'));
    const send = vi.fn().mockResolvedValue({});
    expect(await flush(send)).toEqual({ synced: 2, failed: 0, interrupted: false });
    expect(send.mock.calls.map((c) => c[1])).toEqual(['a', 'b']);
    expect(await list()).toEqual([]);
  });

  it('stops on a network error and retries later with the same key', async () => {
    await enqueue(body('1.00'), 'a', new Date('2026-11-24T10:00:00Z'));
    await enqueue(body('2.00'), 'b', new Date('2026-11-24T10:01:00Z'));
    const offline = new ApiError({ status: 0, code: 'NETWORK_ERROR' });
    const send = vi.fn().mockResolvedValueOnce({}).mockRejectedValueOnce(offline).mockResolvedValue({});
    expect(await flush(send)).toEqual({ synced: 1, failed: 0, interrupted: true });
    expect((await list()).map((i) => i.key)).toEqual(['b']);
    expect(await flush(send)).toEqual({ synced: 1, failed: 0, interrupted: false });
    expect(send.mock.calls.map((c) => c[1])).toEqual(['a', 'b', 'b']);
  });

  it('keeps a rejected expense for the user, who can re-date it to today', async () => {
    await enqueue(body('1.00'), 'old', new Date('2026-10-31T18:00:00Z'));
    const closed = new ApiError({ status: 409, code: 'PERIOD_CLOSED', detail: 'closed' });
    expect(await flush(vi.fn().mockRejectedValue(closed))).toEqual({ synced: 0, failed: 1, interrupted: false });
    const [failed] = await list();
    expect(failed?.status).toBe('failed');
    expect(failed?.error?.code).toBe('PERIOD_CLOSED');

    const never = vi.fn();
    await flush(never);
    expect(never).not.toHaveBeenCalled();

    await redateToNow('old', 'new', new Date('2026-11-01T04:00:00Z'));
    const [again] = await list();
    expect(again).toMatchObject({ key: 'new', status: 'pending', body: { occurredAt: '2026-11-01T04:00:00.000Z' } });
  });

  it('runs one flush at a time', async () => {
    await enqueue(body('1.00'), 'a');
    let release: () => void = () => undefined;
    const send = vi.fn(() => new Promise<void>((r) => (release = r)));
    const first = flush(send);
    const second = flush(send);
    expect(second).toBe(first);
    await vi.waitFor(() => expect(send).toHaveBeenCalledTimes(1));
    release();
    await first;
  });
});
