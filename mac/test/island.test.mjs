import assert from 'node:assert/strict';
import test from 'node:test';
import { islandBattery } from '../web/ui/island.js';

test('the compact island reports the lowest available earbud battery, including zero', () => {
  const battery = { left: { level: 73 }, right: { level: 0 }, case: { level: 25 } };
  assert.deepEqual(islandBattery({ connected: true, battery }), {
    level: 0, label: 'Lowest earbud battery',
  });
  assert.equal(islandBattery({ connected: false, battery }), null);
});

test('the compact island identifies a partial read and falls back to the case', () => {
  const battery = { left: null, right: { level: 70 }, case: { level: 22 } };
  assert.deepEqual(islandBattery({ connected: true, battery }), {
    level: 70, label: 'Right earbud battery',
  });
  assert.deepEqual(islandBattery({ connected: true, battery: { ...battery, right: null } }), {
    level: 22, label: 'Case battery',
  });
});
