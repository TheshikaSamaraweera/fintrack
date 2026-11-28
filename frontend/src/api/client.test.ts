import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError, request, setAccessToken, timing } from './client';
import { isWaking } from './serverStatus';

function json(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

describe('api client', () => {
  const fetchMock = vi.fn<typeof fetch>();
  let fakeNow = 0;

  beforeEach(() => {
    fetchMock.mockReset();
    vi.stubGlobal('fetch', fetchMock);
    fakeNow = 0;
    vi.spyOn(timing, 'now').mockImplementation(() => fakeNow);
    vi.spyOn(timing, 'sleep').mockImplementation(async (ms) => {
      fakeNow += ms;
    });
    setAccessToken(null);
  });

  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('retries a sleeping backend (503 / network error) and reports waking until it answers', async () => {
    const wakingDuringRetries: boolean[] = [];
    fetchMock
      .mockResolvedValueOnce(json(503, {}))
      .mockImplementationOnce(async () => {
        wakingDuringRetries.push(isWaking());
        throw new TypeError('Failed to fetch');
      })
      .mockImplementationOnce(async () => {
        wakingDuringRetries.push(isWaking());
        return json(200, { status: 'ok' });
      });

    await expect(request('/ping')).resolves.toEqual({ status: 'ok' });
    expect(fetchMock).toHaveBeenCalledTimes(3);
    expect(wakingDuringRetries).toEqual([true, true]);
    expect(isWaking()).toBe(false);
  });

  it('gives up after about 90 seconds with a network error', async () => {
    fetchMock.mockRejectedValue(new TypeError('Failed to fetch'));
    await expect(request('/ping')).rejects.toMatchObject({ code: 'NETWORK_ERROR' });
    expect(fakeNow).toBeLessThanOrEqual(90_000);
    expect(isWaking()).toBe(false);
  });

  it('maps problem responses to ApiError with code and field errors', async () => {
    fetchMock.mockResolvedValue(
      json(400, { code: 'VALIDATION_FAILED', detail: 'Request validation failed', errors: { currency: 'bad' } }),
    );
    const error = await request('/profile/onboarding', { method: 'POST', body: {} }).catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({ status: 400, code: 'VALIDATION_FAILED', fieldErrors: { currency: 'bad' } });
  });

  it('refreshes once on 401 and retries with the new token; concurrent calls share one refresh', async () => {
    setAccessToken('expired');
    let refreshCalls = 0;
    fetchMock.mockImplementation(async (input, init) => {
      const url = String(input);
      if (url.endsWith('/auth/refresh')) {
        refreshCalls++;
        return json(200, { accessToken: 'fresh' });
      }
      const auth = new Headers(init?.headers).get('Authorization');
      return auth === 'Bearer fresh' ? json(200, { ok: true }) : json(401, { code: 'UNAUTHORIZED' });
    });

    const results = await Promise.all([request('/profile'), request('/profile')]);
    expect(results).toEqual([{ ok: true }, { ok: true }]);
    expect(refreshCalls).toBe(1);
  });

  it('never sends the bearer token to auth endpoints', async () => {
    setAccessToken('secret');
    fetchMock.mockResolvedValue(json(200, {}));
    await request('/auth/login', { method: 'POST', body: {}, auth: false });
    const headers = new Headers(fetchMock.mock.calls[0]?.[1]?.headers);
    expect(headers.has('Authorization')).toBe(false);
    expect(String(fetchMock.mock.calls[0]?.[0])).toBe('/api/v1/auth/login');
  });
});
