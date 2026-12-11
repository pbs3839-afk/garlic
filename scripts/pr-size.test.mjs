import assert from 'node:assert/strict';
import { test } from 'node:test';
import { count, warning, LIMIT } from './pr-size.mjs';

test('기준을 넘으면 경고하고, big-pr 라벨이면 조용하다', () => {
  const numstat = [
    '300\t101\tsrc/main/java/garlic/A.java',
    '900\t0\tsrc/test/java/garlic/ATest.java',
    '50\t0\tmigrations/0035_x.sql',
    '500\t20\tweb/package-lock.json',
    '10\t0\tplugin/hooks/claim-check.test.mjs',
    '-\t-\tdocs/design/shot.png',
  ].join('\n');
  const { lines, skipped } = count(numstat);
  assert.equal(lines, LIMIT + 1);
  assert.equal(skipped.length, 5);
  assert.match(warning(lines), /401줄/);
  assert.equal(warning(lines, ['big-pr']), null);
  assert.equal(warning(LIMIT), null);
});
