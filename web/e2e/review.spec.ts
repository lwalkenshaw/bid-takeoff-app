import { expect, Page, test } from '@playwright/test';

const SCAN = 'scan-07-42-13-wall-panels.pdf';
const ROOF = 'spec-07-41-13-roof-panels.pdf';

/** The real thing: redirect to Keycloak, type the password there, come back with a token. */
async function logIn(page: Page): Promise<void> {
  await page.goto('/');
  await expect(page).toHaveURL(/\/realms\/bid-takeoff\/protocol\/openid-connect\/auth/);
  await page.locator('#username').fill('estimator');
  await page.locator('#password').fill('estimator');
  await page.locator('#kc-login').click();
  await expect(page.locator('.who')).toHaveText('Sam Estimator');
}

async function openReview(page: Page, filename: string): Promise<void> {
  await page.goto('/');
  await page.locator('tbody tr', { hasText: filename }).getByRole('link', { name: 'Review takeoff' }).click();
  await expect(page.locator('.crumbs')).toContainText(filename);
}

test('an estimator logs in through Keycloak and sees the uploaded documents and the services', async ({ page }) => {
  await logIn(page);

  await expect(page.locator('tbody tr', { hasText: ROOF })).toContainText('ready');
  await expect(page.locator('tbody tr', { hasText: SCAN })).toContainText('ready');
  // Four calls through the gateway with the token just obtained in the browser.
  await expect(page.locator('.services .dot-up')).toHaveCount(4);

  // A deep link survives a reload: the app goes back through Keycloak, which still has the session.
  await openReview(page, SCAN);
  await page.reload();
  await expect(page.locator('.crumbs')).toContainText(SCAN);

  await page.getByRole('button', { name: 'Log out' }).click();
  await expect(page).toHaveURL(/\/realms\/bid-takeoff\//);
  await expect(page.locator('#username')).toBeVisible();
});

test('reviewing the scanned document: source marked, items decided, takeoff posted to accounting', async ({ page }) => {
  await logIn(page);
  await openReview(page, SCAN);
  const rows = page.locator('.items tbody tr');
  await expect(rows).toHaveCount(2);

  if (await page.getByText('The takeoff is locked').isVisible()) {
    // The stack has been through this test before; what is left to check is that it stuck.
    await expect(page.locator('app-sync-panel')).toContainText('posted in accounting', { timeout: 120_000 });
    return;
  }

  // Selecting an item marks where it came from on the page, exactly as OCR read it.
  await rows.nth(0).click();
  await expect(page.locator('app-source-pane mark')).toContainText('8.200 SF');
  await expect(page.locator('app-source-pane .how')).toContainText('Read by OCR');
  await expect(page.locator('app-item-editor .quote')).toContainText('8.200 SF');

  // The page image is fetched with the token and shown.
  await page.getByRole('button', { name: 'Page image' }).click();
  await expect(page.locator('img.page-image')).toBeVisible();
  await page.getByRole('button', { name: 'Text as read' }).click();

  // A correction: the server checks it against the page again and keeps the audit trail.
  await page.locator('app-item-editor label', { hasText: 'Finish' }).locator('input').fill('SMP, Slate Blue (confirmed on A-301)');
  await page.getByRole('button', { name: 'Save changes' }).click();
  await expect(page.locator('app-item-editor .edits')).toContainText('finish');
  await expect(page.locator('app-item-editor .edits')).toContainText('estimator');

  await page.getByRole('button', { name: 'Approve', exact: true }).click();
  await expect(rows.nth(0)).toContainText('approved');
  // The next undecided item is selected automatically.
  await expect(rows.nth(1)).toHaveClass(/selected/);

  const send = page.getByRole('button', { name: 'Approve takeoff and send to accounting' });
  await expect(send).toBeDisabled();
  await page.locator('app-item-editor label', { hasText: 'Note' }).locator('input').fill('priced by the cladding sub');
  await page.getByRole('button', { name: 'Reject', exact: true }).click();
  await expect(rows.nth(1)).toContainText('rejected');

  await expect(send).toBeEnabled();
  await send.click();
  await expect(page.getByText('The takeoff is locked')).toBeVisible();
  // Through RabbitMQ to the sync service, past the mock's failures, and back by signed webhook.
  await expect(page.locator('app-sync-panel')).toContainText('posted in accounting', { timeout: 120_000 });
  await expect(page.locator('app-sync-panel .history')).toContainText('confirmed by webhook');
});

test('asking the roof spec a question shows a verified answer and marks its quote on the page', async ({ page }) => {
  await logIn(page);
  await openReview(page, ROOF);

  await page.getByRole('tab', { name: 'Ask the document' }).click();
  await page.getByRole('button', { name: 'How long is the finish warranty?' }).click();

  await expect(page.locator('.answer .text')).toContainText('20 years');
  await expect(page.locator('.answer .pill-ok').first()).toContainText('every quote found');
  await expect(page.locator('.hit').first()).toContainText('1.4 WARRANTY');
  await expect(page.locator('.hit').first()).toContainText('meaning #');

  await page.locator('.citation').click();
  await expect(page.locator('app-source-pane mark')).toContainText('20 year finish warranty');

  // Search only, with a word the document never uses: found by meaning.
  await page.locator('input[name=q]').fill('How long is the guarantee?');
  await page.getByRole('button', { name: 'Search only' }).click();
  await expect(page.locator('.hits')).toContainText('1.4 WARRANTY');

  // A question nobody recorded an answer for says how to ask it for real.
  await page.locator('input[name=q]').fill('What colour are the roof panels?');
  await page.getByRole('button', { name: 'Ask', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('LLM_MODE=live');
});
