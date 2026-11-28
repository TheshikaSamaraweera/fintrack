import { expect, test } from '@playwright/test';

test('register → onboarding wizard → quick-add an expense → see today result', async ({ page }) => {
  const email = `e2e-${Date.now()}-${Math.floor(Math.random() * 1e6)}@example.com`;

  await page.goto('/register');
  await page.getByLabel('Email').fill(email);
  await page.getByLabel('Password').fill('correct-horse-battery');
  await page.getByRole('button', { name: /create account/i }).click();

  // Step 1: profile
  await expect(page.getByText('Step 1 of 4')).toBeVisible();
  await page.getByLabel(/name/i).first().fill('E2E');
  await page.getByLabel(/currency/i).fill('LKR');
  await page.getByLabel(/time zone/i).selectOption('Asia/Colombo');
  await page.getByRole('button', { name: 'Continue' }).click();

  // Step 2: income
  await expect(page.getByText(/Step 2 of 4/)).toBeVisible();
  await page.getByLabel(/Received this month/).fill('60000');
  await page.getByRole('button', { name: 'Continue' }).click();

  // Step 3: accounts + allocations
  await expect(page.getByText(/Step 3 of 4/)).toBeVisible();
  await page.getByLabel('Amount to allocate to Personal').fill('50000');
  await page.getByLabel('Amount to allocate to Family').fill('5000');
  await page.getByRole('button', { name: 'Create accounts' }).click();

  // Step 4: daily limit
  await expect(page.getByText(/Step 4 of 4/)).toBeVisible();
  await page.getByLabel('Personal').fill('1500');
  await page.getByRole('button', { name: 'Finish', exact: true }).click();

  // Home: pool and accounts
  await expect(page.getByRole('heading', { name: 'E2E' })).toBeVisible();
  await expect(page.getByText(/5,000\.00/).first()).toBeVisible();
  await page.getByRole('link', { name: /Personal/ }).click();

  // Quick-add from the account
  await page.getByRole('button', { name: 'Expense' }).click();
  await page.getByLabel(/Amount/).fill('1200');
  await page.getByRole('button', { name: /Food/ }).click();
  await page.getByRole('button', { name: 'Save expense' }).click();

  await expect(page.getByText(/300\.00 left/)).toBeVisible();
  await expect(page.getByText(/300\.00 left today/)).toBeVisible();
  await expect(page.getByText('Balance').locator('..')).toContainText('48,800.00');
});
