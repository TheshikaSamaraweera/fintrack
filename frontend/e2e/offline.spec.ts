import { expect, test, type Page } from '@playwright/test';
import { registerAndOnboard } from './onboard';

/**
 * Phase 3 acceptance (SPEC §11): expenses added offline sync without duplicates after reconnecting. The first
 * sync's response is also dropped on the way back, so the app must retry with the same Idempotency-Key.
 */
test('offline expenses sync once each after reconnecting, even when a response is lost', async ({ page, context }) => {
  await registerAndOnboard(page);
  await page.getByRole('link', { name: /Personal/ }).click();
  await expect(page.getByRole('region', { name: 'Account summary' })).toContainText('50,000.00');

  await context.setOffline(true);
  await addExpense(page, '100');
  await addExpense(page, '250');
  await expect(page.getByText(/2 expenses saved on this device/)).toBeVisible();
  await expect(page.getByRole('region', { name: 'Account summary' })).toContainText('49,650.00');

  // The server records the first sync request, but its response never reaches the app.
  let dropped = 0;
  const keys: string[] = [];
  await page.route('**/api/v1/expenses', async (route) => {
    keys.push(route.request().headers()['idempotency-key'] ?? '');
    if (dropped === 0) {
      dropped++;
      await route.fetch();
      await route.abort('connectionreset');
      return;
    }
    await route.continue();
  });
  await context.setOffline(false);
  await expect(page.getByText(/saved on this device/)).toBeHidden({ timeout: 30_000 });

  expect(keys.length).toBeGreaterThanOrEqual(3); // one retried
  expect(keys[1]).toBe(keys[0]); // the retry reused the key

  // Ask the server itself (the page's own cache could still show the optimistic numbers).
  const accountId = page.url().split('/accounts/')[1] ?? '';
  const refreshed = await page.request.post('/api/v1/auth/refresh');
  const token = ((await refreshed.json()) as { accessToken: string }).accessToken;
  const list = await page.request.get(`/api/v1/accounts/${accountId}/expenses`, {
    headers: { Authorization: `Bearer ${token}` },
  });
  const items = ((await list.json()) as { items: { amount: string }[] }).items;
  expect(items.map((i) => i.amount).sort()).toEqual(['100.00', '250.00']);

  // And the app refetched them after syncing.
  await expect(page.getByRole('region', { name: 'Account summary' })).toContainText('49,650.00');
  await expect(page.getByRole('link', { name: /Food/ })).toHaveCount(2);
});

async function addExpense(page: Page, amount: string) {
  await page.getByRole('button', { name: 'Expense', exact: true }).click();
  await page.getByLabel(/Amount/).fill(amount);
  await page.getByRole('button', { name: /Food/ }).click();
  await page.getByRole('button', { name: 'Save expense' }).click();
}
