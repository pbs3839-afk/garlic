#!/usr/bin/env node
import { spawnSync } from 'node:child_process';
import { mkdirSync, rmSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright';

const skillDir = join(dirname(fileURLToPath(import.meta.url)), '..');
const control = process.env.GARLIC_VERIFY_CONTROL || join(skillDir, 'bin', 'control-garlic');
const outDir = process.env.GARLIC_VERIFY_OUT_DIR || join(skillDir, 'artifacts', 'approve-proposal');
const homeTimeout = Number(process.env.GARLIC_VERIFY_HOME_TIMEOUT_MS || 15000);

function sh(args) {
  const r = spawnSync(control, args, { encoding: 'utf8' });
  if (r.status !== 0) {
    process.stderr.write(r.stderr || r.stdout || `control-garlic ${args.join(' ')} failed\n`);
    process.exit(r.status || 1);
  }
  return (r.stdout || '').trim();
}

mkdirSync(outDir, { recursive: true });
rmSync(join(outDir, 'PROOF.txt'), { force: true });
sh(['doctor']);
const url = sh(['url']);

const browser = await chromium.launch({ headless: true });
const page = await browser.newPage({ viewport: { width: 1280, height: 800 } });

async function snap(name) {
  const text = await page.locator('body').innerText();
  writeFileSync(join(outDir, `${name}.aria.txt`), `url: ${page.url()}\n\n${text}\n`);
  await page.screenshot({ path: join(outDir, `${name}.png`), fullPage: true });
}

try {
  await page.goto(url, { waitUntil: 'domcontentloaded' });
  const reviewStart = page.getByRole('link', { name: /^검토 시작/ });
  try {
    await reviewStart.first().waitFor({ state: 'visible', timeout: homeTimeout });
  } catch (error) {
    const detail = error instanceof Error ? error.message : String(error);
    throw new Error(`loaded home did not show 검토 시작; not claiming success (${detail})`);
  }
  await snap('01-project-home');
  await reviewStart.first().click();

  const heading = page.getByRole('heading', { level: 2 }).first();
  await heading.waitFor({ state: 'visible', timeout: 15000 });
  const titleBefore = (await heading.textContent())?.trim() || '';
  writeFileSync(join(outDir, 'proposal-title-before.txt'), titleBefore + '\n');
  await snap('02-review-before-approve');

  const approve = page.getByRole('button', { name: /승인/ });
  await approve.first().waitFor({ state: 'visible' });
  if (!(await approve.first().isEnabled())) {
    throw new Error('approve button is disabled; cannot approve this proposal');
  }
  await approve.first().click();
  const status = page.getByRole('status').filter({ hasText: /승인했어요:/ });
  await status.first().waitFor({ state: 'visible', timeout: 10000 });
  const statusText = (await status.first().textContent())?.trim() || '';
  writeFileSync(join(outDir, 'status-after-approve.txt'), statusText + '\n');
  await snap('03-review-after-approve');

  if (!/승인했어요:/.test(statusText)) {
    throw new Error(`expected 승인했어요 status, got: ${statusText}`);
  }

  writeFileSync(
    join(outDir, 'PROOF.txt'),
    [
      `feature: approve-proposal`,
      `entry: /p/game?mock=owner → 검토 시작`,
      `url: ${page.url()}`,
      `proposal_before: ${titleBefore}`,
      `status: ${statusText}`,
      `artifacts: ${outDir}`,
      '',
    ].join('\n'),
  );
  process.stdout.write(`approve-proposal proof ok\n${outDir}\n`);
} catch (error) {
  process.stderr.write(`${error instanceof Error ? error.message : error}\n`);
  process.exitCode = 1;
} finally {
  await browser.close();
}
