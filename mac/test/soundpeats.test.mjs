import assert from 'node:assert/strict';
import test from 'node:test';
import { SoundpeatsDevice } from '../web/core/soundpeats-device.js';
import { Emitter } from '../web/core/emitter.js';
import { encodeFrame, FrameParser } from '../web/core/soundpeats-protocol.js';

const bytes = (hex) => Uint8Array.from(hex.split(' ').map((b) => parseInt(b, 16)));
const hex = (data) => Array.from(data, (b) => b.toString(16).padStart(2, '0')).join(' ');

function fixture(t) {
  t.mock.timers.enable({ apis: ['setTimeout', 'setInterval'] });
  const bridge = new Emitter();
  const writes = [];
  bridge.write = (data) => writes.push(hex(data));
  const earbuds = new SoundpeatsDevice(bridge);
  bridge.emit('connected', { name: 'SOUNDPEATS Air5', address: 'a' });
  t.after(() => bridge.emit('disconnected'));
  // Replies as captured from an Air5.
  const reply = (...frames) => frames.forEach((frame) => bridge.emit('data', bytes(frame)));
  return { bridge, earbuds, writes, reply, state: () => earbuds.getState() };
}

const ANC_OFF = 'ff 03 00 02 00 0a 83 10 00 00';
const ANC_ON = 'ff 03 00 02 00 0a 83 10 00 01';
const LEVEL_1 = 'ff 03 00 0b 00 0a 83 24 00 01 01 02 00 03 00 04 00 05 00';
const LEVEL_3 = 'ff 03 00 0b 00 0a 83 24 00 01 00 02 00 03 01 04 00 05 00';

test('SOUNDPEATS frames survive split and noisy streams', () => {
  assert.equal(hex(encodeFrame(0x0311, [1])), 'ff 04 00 01 00 0a 03 11 01');
  const parser = new FrameParser();
  assert.deepEqual(parser.push(bytes('12 ff ff 03 00 02 00')), []);
  assert.deepEqual(parser.push(bytes(`0a 83 06 00 5a ${ANC_ON}`)), [
    { command: 0x0306, payload: [0, 0x5a] },
    { command: 0x0310, payload: [0, 1] },
  ]);
});

test('Air5 reports battery, firmware and dual connection', (t) => {
  const { reply, state } = fixture(t);
  reply(
    'ff 03 00 02 00 0a 83 06 00 5a', 'ff 03 00 02 00 0a 83 07 00 5a', 'ff 03 00 02 00 0a 83 23 00 48',
    'ff 03 00 1c 00 0a 83 09 00 51 43 43 33 30 39 31 41 49 52 35 5f 32 30 32 34 31 32 30 35 5f 56 30 2e 33 2e 32',
    'ff 03 00 03 00 0a 83 14 00 00 01',
  );
  const { battery, quick, dual } = state();
  assert.deepEqual([battery.left.level, battery.right.level, battery.case.level], [90, 90, 72]);
  assert.equal(quick.firmware, 'QCC3091AIR5_20241205_V0.3.2');
  assert.equal(dual.enabled, true);
  reply('ff 03 00 02 00 0a 83 07 00 00');
  assert.equal(state().battery.right, null);
});

test('Air5 noise changes wait out stale reports and are written once', (t) => {
  const { earbuds, writes, reply, state } = fixture(t);
  reply(ANC_OFF, LEVEL_1);
  assert.equal(earbuds.setNoiseMode('transparency'), false);
  assert.equal(earbuds.setNoiseMode('anc'), true);
  reply(ANC_OFF);
  assert.equal(state().noisePending, true);
  assert.equal(state().noiseMode, 'anc');
  t.mock.timers.tick(1500);
  reply(ANC_ON);
  assert.equal(state().noisePending, false);
  assert.equal(state().ancLevel, 1);
  assert.equal(writes.filter((w) => w === 'ff 04 00 01 00 0a 03 11 01').length, 1);

  assert.equal(earbuds.setAncLevel(3), true);
  assert.equal(writes.at(-1), 'ff 04 00 01 00 0a 03 25 03');
  reply(LEVEL_3);
  assert.equal(state().ancLevel, 3);
  assert.equal(state().noisePending, false);
});

test('an unconfirmed Air5 change falls back to what the earbuds last reported', (t) => {
  const { earbuds, reply, state } = fixture(t);
  reply(ANC_OFF, LEVEL_1);
  earbuds.setNoiseMode('anc');
  t.mock.timers.tick(4000);
  assert.equal(state().noiseMode, 'off');
  assert.equal(state().noisePending, false);
});

test('Air5 game mode and touch lock confirm by read-back', (t) => {
  const { earbuds, writes, reply, state } = fixture(t);
  reply('ff 03 00 02 00 0a 83 0e 00 00', 'ff 03 00 02 00 0a 83 12 00 00');
  earbuds.setQuickToggle('gameMode', true);
  assert.equal(writes.at(-1), 'ff 04 00 01 00 0a 03 0f 01');
  assert.equal(state().quick.pending.gameMode, true);
  reply('ff 03 00 02 00 0a 83 0e 00 01');
  assert.equal(state().quick.gameMode, true);
  assert.equal(state().quick.pending.gameMode, false);
  earbuds.setQuickToggle('touchLock', true);
  assert.equal(writes.at(-1), 'ff 04 00 01 00 0a 03 13 01');
});

test('dual connection is written once and a disconnect clears the state', (t) => {
  const { bridge, earbuds, writes, reply, state } = fixture(t);
  reply('ff 03 00 03 00 0a 83 14 00 00 01');
  earbuds.setDualConnection(false);
  assert.equal(state().dual.pending, true);
  reply('ff 03 00 03 00 0a 83 14 00 00 00');
  assert.deepEqual(state().dual, { enabled: false, pending: false });
  assert.equal(writes.filter((w) => w.startsWith('ff 04 00 01 00 0a 03 15')).length, 1);
  bridge.emit('disconnected');
  assert.equal(state().connected, false);
  assert.equal(state().dual.enabled, null);
});

test('a bud that reads as empty after connecting shows up at the next battery check', (t) => {
  const { writes, reply, state } = fixture(t);
  t.mock.timers.tick(5000);
  reply('ff 03 00 02 00 0a 83 07 00 00');
  assert.equal(state().battery.right, null);
  writes.length = 0;
  t.mock.timers.tick(11000);
  assert.ok(writes.includes('ff 04 00 00 00 0a 03 07'));
  reply('ff 03 00 02 00 0a 83 07 00 64');
  assert.equal(state().battery.right.level, 100);
});
