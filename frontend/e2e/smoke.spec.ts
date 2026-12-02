import { expect, test } from '@playwright/test';
import { registerAndOnboard } from './onboard';

test('register → onboarding wizard → quick-add an expense → see today result → goal progress', async ({ page }) => {
  await registerAndOnboard(page);

  // Home: pool and accounts
  await expect(page.getByText(/5,000\.00/).first()).toBeVisible();
  await page.getByRole('link', { name: /Personal/ }).click();

  // Quick-add from the account
  await page.getByRole('button', { name: 'Expense', exact: true }).click();
  await page.getByLabel(/Amount/).fill('1200');
  await page.getByRole('button', { name: /Food/ }).click();
  await page.getByRole('button', { name: 'Save expense' }).click();

  await expect(page.getByText(/300\.00 left/)).toBeVisible();
  await expect(page.getByText(/300\.00 left today/)).toBeVisible();
  await expect(page.getByRole('region', { name: 'Account summary' })).toContainText('48,800.00');

  // Goals: create one, add money from the pool, see the progress.
  await page.getByRole('link', { name: 'Goals' }).click();
  await page.getByRole('link', { name: 'New goal' }).click();
  await page.getByLabel('Name').fill('Bike');
  await page.getByLabel('Target amount').fill('20000');
  await page.getByRole('button', { name: 'Create goal' }).click();
  await expect(page.getByRole('heading', { name: 'Bike' })).toBeVisible();
  await page.getByRole('button', { name: 'Add money' }).click();
  await page.getByLabel('Amount').fill('5000');
  await page.getByRole('button', { name: 'Add to goal' }).click();
  await expect(page.getByLabel('Progress')).toContainText('25%');
  await expect(page.getByText('✓ Reached')).toBeVisible();
  await page.getByRole('link', { name: 'Back' }).click();
  await expect(page.getByRole('link', { name: 'Bike, 25% saved' })).toBeVisible();
});
