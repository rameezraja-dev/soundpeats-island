// SOUNDPEATS Air5 state: battery, noise control and quick settings.
//
// Some changes take effect without a reply, so a write is never repeated: it is
// confirmed by reading the value back (see confirmed-setting.js).

import { Emitter } from './emitter.js';
import { ConfirmedSetting } from './confirmed-setting.js';
import {
  Command, encodeFrame, FrameParser, decodeSwitch, decodeValue, decodeBattery, decodeAncLevel, decodeFirmware,
} from './soundpeats-protocol.js';

// A bud can read as empty right after connecting, so look again soon.
const BATTERY_POLL_MS = 15_000;
// Requests sent right after the channel opens go unanswered.
const SETTLE_MS = 600;
const READ_GAP_MS = 150;
const REREAD_MS = 3_500;

const NOISE_MODES = { 0: 'off', 1: 'anc' };
const ANC_LEVELS = [1, 2, 3, 4, 5];

const BATTERY = {
  [Command.GET_BATTERY_LEFT]: 'left',
  [Command.GET_BATTERY_RIGHT]: 'right',
  [Command.GET_BATTERY_CASE]: 'case',
};
const TOGGLES = {
  gameMode: { get: Command.GET_GAME_MODE, set: Command.SET_GAME_MODE },
  touchLock: { get: Command.GET_TOUCH_LOCK, set: Command.SET_TOUCH_LOCK },
};
const READS = [
  ...Object.keys(BATTERY).map(Number),
  Command.GET_NOISE_MODE, Command.GET_ANC_LEVEL, Command.GET_FIRMWARE,
  Command.GET_GAME_MODE, Command.GET_TOUCH_LOCK, Command.GET_DUAL,
];

// null means the earbuds haven't reported it (yet).
function emptyState() {
  return {
    connected: false,
    name: null,
    address: null,
    battery: { left: null, right: null, case: null }, // { level }
    noiseMode: null, // 'anc' | 'off'
    ancLevel: null, // 1 to 5, while noise cancellation is on
    noisePending: false,
    quick: { gameMode: null, touchLock: null, firmware: null, pending: { gameMode: false, touchLock: false } },
    dual: { enabled: null, pending: false },
  };
}

class SoundpeatsDevice extends Emitter {
  constructor(bridge) {
    super();
    this.bridge = bridge;
    this.parser = new FrameParser();
    this.state = emptyState();
    this.timers = new Set();
    this.batteryTimer = null;
    this.answered = new Set();
    this.level = null; // reported even while noise cancellation is off
    this.confirmedMode = null;
    this.confirmedLevel = null;

    const same = (report, target) => report === target;
    this.mode = new ConfirmedSetting({
      read: () => this.#send(Command.GET_NOISE_MODE),
      matches: same,
      onTimeout: () => this.#showNoise(this.confirmedMode),
    });
    this.ancLevel = new ConfirmedSetting({
      read: () => this.#send(Command.GET_ANC_LEVEL),
      matches: same,
      onTimeout: () => {
        this.level = this.confirmedLevel;
        this.#showNoise();
      },
    });
    this.toggles = {};
    for (const [name, { get }] of Object.entries(TOGGLES)) {
      this.toggles[name] = new ConfirmedSetting({
        read: () => this.#send(get),
        matches: same,
        onTimeout: () => this.#showToggle(name, this.state.quick[name], false),
      });
    }
    this.dual = new ConfirmedSetting({
      read: () => this.#send(Command.GET_DUAL),
      matches: same,
      onTimeout: () => this.#update({ dual: { ...this.state.dual, pending: false } }),
    });

    bridge.on('connected', (info) => this.#onConnected(info));
    bridge.on('disconnected', () => this.#onDisconnected());
    bridge.on('data', (chunk) => this.#onData(chunk));
  }

  getState() {
    return structuredClone(this.state);
  }

  setNoiseMode(mode) {
    const code = Object.keys(NOISE_MODES).find((key) => NOISE_MODES[key] === mode);
    if (!this.state.connected || code === undefined || this.#noisePending || mode === this.state.noiseMode) return false;
    this.#send(Command.SET_NOISE_MODE, [Number(code)]);
    this.mode.begin(mode);
    this.#showNoise(mode);
    return true;
  }

  setAncLevel(level) {
    if (this.state.noiseMode !== 'anc' || !ANC_LEVELS.includes(level) || this.#noisePending || level === this.level) return false;
    this.#send(Command.SET_ANC_LEVEL, [level]);
    this.ancLevel.begin(level);
    this.level = level;
    this.#showNoise();
    return true;
  }

  // name: 'gameMode' | 'touchLock'
  setQuickToggle(name, on) {
    const spec = TOGGLES[name];
    if (!this.state.connected || !spec || this.toggles[name].pending || this.state.quick[name] === on) return;
    this.#send(spec.set, [on ? 1 : 0]);
    this.toggles[name].begin(on);
    this.#showToggle(name, on, true);
  }

  setDualConnection(on) {
    if (!this.state.connected || this.dual.pending || this.state.dual.enabled === on) return;
    this.#send(Command.SET_DUAL, [on ? 1 : 0]);
    this.dual.begin(on);
    this.#update({ dual: { ...this.state.dual, enabled: on, pending: true } });
  }

  refreshPanel() {
    this.#read(READS.filter((command) => command !== Command.GET_FIRMWARE));
  }

  get #noisePending() {
    return this.mode.pending || this.ancLevel.pending;
  }

  #showNoise(mode = this.state.noiseMode) {
    this.#update({
      noiseMode: mode,
      ancLevel: mode === 'anc' ? this.level : null,
      noisePending: this.#noisePending,
    });
  }

  #showToggle(name, value, pending) {
    const { quick } = this.state;
    this.#update({ quick: { ...quick, [name]: value, pending: { ...quick.pending, [name]: pending } } });
  }

  #send(command, payload = []) {
    if (this.state.connected) this.bridge.write(encodeFrame(command, payload));
  }

  // Staggered so the earbuds aren't flooded.
  #read(commands, delay = 0) {
    commands.forEach((command, i) => this.#later(() => this.#send(command), delay + i * READ_GAP_MS));
  }

  #later(fn, delay) {
    const timer = setTimeout(() => {
      this.timers.delete(timer);
      fn();
    }, delay);
    this.timers.add(timer);
  }

  #update(patch) {
    this.state = { ...this.state, ...patch };
    this.emit('change', this.getState());
  }

  #onConnected({ name, address = null }) {
    this.#reset();
    this.state = { ...emptyState(), connected: true, name, address };
    this.emit('change', this.getState());
    this.#read(READS, SETTLE_MS);
    // Replies are occasionally dropped: ask once more for whatever is missing.
    this.#later(() => this.#read(READS.filter((command) => !this.answered.has(command))), REREAD_MS);
    this.batteryTimer = setInterval(() => this.#read(Object.keys(BATTERY).map(Number)), BATTERY_POLL_MS);
  }

  #onDisconnected() {
    this.#reset();
    if (!this.state.connected) return;
    this.state = emptyState();
    this.emit('change', this.getState());
  }

  #onData(chunk) {
    if (!this.state.connected) return;
    for (const { command, payload } of this.parser.push(chunk)) {
      this.answered.add(command);
      this.#onReply(command, payload);
    }
  }

  #onReply(command, payload) {
    if (BATTERY[command]) {
      this.#update({ battery: { ...this.state.battery, [BATTERY[command]]: decodeBattery(payload) } });
      return;
    }
    if (command === Command.GET_FIRMWARE) {
      this.#update({ quick: { ...this.state.quick, firmware: decodeFirmware(payload) || null } });
      return;
    }
    if (command === Command.GET_NOISE_MODE) {
      const mode = NOISE_MODES[decodeValue(payload)];
      if (!mode) return;
      this.confirmedMode = mode;
      if (this.mode.accept(mode)) this.#showNoise(mode);
      return;
    }
    if (command === Command.GET_ANC_LEVEL) {
      const level = decodeAncLevel(payload);
      if (level === null) return;
      this.confirmedLevel = level;
      if (!this.ancLevel.accept(level)) return;
      this.level = level;
      this.#showNoise();
      return;
    }
    const on = decodeSwitch(payload);
    if (on === null) return;
    if (command === Command.GET_DUAL) {
      if (this.dual.accept(on)) this.#update({ dual: { ...this.state.dual, enabled: on, pending: false } });
      return;
    }
    for (const [name, { get }] of Object.entries(TOGGLES)) {
      if (command === get && this.toggles[name].accept(on)) this.#showToggle(name, on, false);
    }
  }

  #reset() {
    for (const timer of this.timers) clearTimeout(timer);
    this.timers.clear();
    clearInterval(this.batteryTimer);
    this.batteryTimer = null;
    for (const setting of [this.mode, this.ancLevel, this.dual, ...Object.values(this.toggles)]) setting.reset();
    this.parser.reset();
    this.answered.clear();
    this.level = null;
    this.confirmedMode = null;
    this.confirmedLevel = null;
  }
}

export { SoundpeatsDevice };
