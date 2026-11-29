// Tests for a11y-filter.js. Run with: node --test a11y-filter.test.js (no browser needed).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { sortAxeResults } from './a11y-filter.js';

const violation = (id, ...targets) => ({ id, nodes: targets.map((target) => ({ target: [target] })) });

test('a problem listed by rule and element is tolerated', () => {
  const { fresh, stale } = sortAxeResults([violation('color-contrast', '.a')], [{ rule: 'color-contrast', target: '.a' }], 'computer-dark');
  assert.deepEqual(fresh, []);
  assert.deepEqual(stale, []);
});

test('a new element breaking a known rule is still reported, and only that element', () => {
  const { fresh } = sortAxeResults([violation('color-contrast', '.a', '.b')], [{ rule: 'color-contrast', target: '.a' }], 'computer-dark');
  assert.equal(fresh.length, 1);
  assert.deepEqual(fresh[0].nodes.map((node) => node.target[0]), ['.b']);
});

test('a known element under a different rule is reported', () => {
  const { fresh } = sortAxeResults([violation('link-name', '.a')], [{ rule: 'color-contrast', target: '.a' }], 'computer-dark');
  assert.equal(fresh.length, 1);
});

test('a known entry that matches nothing is stale', () => {
  const entry = { rule: 'color-contrast', target: '.gone' };
  const { fresh, stale } = sortAxeResults([], [entry], 'computer-dark');
  assert.deepEqual(fresh, []);
  assert.deepEqual(stale, [entry]);
});

test('elements inside frames match on the whole path', () => {
  const nested = { id: 'x', nodes: [{ target: ['iframe', '.a'] }] };
  const { fresh } = sortAxeResults([nested], [{ rule: 'x', target: 'iframe .a' }], 'computer-dark');
  assert.deepEqual(fresh, []);
});

test('an entry for the other layout is ignored, and is not reported as stale', () => {
  const entry = { rule: 'color-contrast', target: '.a', project: 'computer-dark' };
  const { fresh, stale } = sortAxeResults([], [entry], 'phone-light');
  assert.deepEqual(fresh, []);
  assert.deepEqual(stale, []);
  assert.equal(sortAxeResults([violation('color-contrast', '.a')], [entry], 'phone-light').fresh.length, 1);
});
