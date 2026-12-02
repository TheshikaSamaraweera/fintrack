import { expect, type Page } from '@playwright/test';

/** Registers a fresh user and completes the 4-step wizard: Personal gets 50,000 with a 1,500 daily limit. */
export async function registerAndOnboard(page: Page): Promise<void> {
  const email = `e2e-${Date.now()}-${Math.floor(Math.random() * 1e6)}@example.com`;
  await page.goto('/register');
  await page.getByLabel('Email').fill(email);
  await page.getByLabel('Password').fill('correct-horse-battery');
  await page.getByRole('button', { name: /create account/i }).click();

  await expect(page.getByText('Step 1 of 4')).toBeVisible();
  await page.getByLabel(/name/i).first().fill('E2E');
  await page.getByLabel(/currency/i).fill('LKR');
  await page.getByLabel(/time zone/i).selectOption('Asia/Colombo');
  await page.getByRole('button', { name: 'Continue' }).click();

  await expect(page.getByText(/Step 2 of 4/)).toBeVisible();
  await page.getByLabel(/Received this month/).fill('60000');
  await page.getByRole('button', { name: 'Continue' }).click();

  await expect(page.getByText(/Step 3 of 4/)).toBeVisible();
  await page.getByLabel('Amount to allocate to Personal').fill('50000');
  await page.getByLabel('Amount to allocate to Family').fill('5000');
  await page.getByRole('button', { name: 'Create accounts' }).click();

  await expect(page.getByText(/Step 4 of 4/)).toBeVisible();
  await page.getByLabel('Personal').fill('1500');
  await page.getByRole('button', { name: 'Finish', exact: true }).click();
  await expect(page.getByRole('heading', { name: 'E2E' })).toBeVisible();
}
