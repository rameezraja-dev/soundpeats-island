// SOUNDPEATS packet framing. Protocol details referenced from OpenPeats
// (github.com/Wasabules/OpenPeats) and checked against a SOUNDPEATS Air5.
//
// Frame layout:
//   [0]    0xFF start byte
//   [1]    version (4 when sending, 3 in replies)
//   [2]    flags
//   [3]    payload length
//   [4..5] vendor (0x00 0x0A)
//   [6..7] command, big-endian; replies set the top bit
//   [8..]  payload, no checksum

const START_BYTE = 0xff;
const HEADER_LENGTH = 8;
const REPLY_BIT = 0x8000;

const Command = {
  GET_BATTERY_LEFT: 0x0306,
  GET_BATTERY_RIGHT: 0x0307,
  GET_BATTERY_CASE: 0x0323,
  GET_FIRMWARE: 0x0309,
  GET_NOISE_MODE: 0x0310,
  SET_NOISE_MODE: 0x0311,
  GET_ANC_LEVEL: 0x0324,
  SET_ANC_LEVEL: 0x0325,
  GET_GAME_MODE: 0x030e,
  SET_GAME_MODE: 0x030f,
  GET_TOUCH_LOCK: 0x0312,
  SET_TOUCH_LOCK: 0x0313,
  GET_DUAL: 0x0314,
  SET_DUAL: 0x0315,
};

function encodeFrame(command, payload = []) {
  return Uint8Array.from([
    START_BYTE, 0x04, 0x00, payload.length, 0x00, 0x0a, command >> 8, command & 0xff, ...payload,
  ]);
}

// Turns a byte stream into replies: { command, payload }, where command is the
// GET the reply answers. Changes are also reported under their GET command.
class FrameParser {
  constructor() {
    this.reset();
  }

  push(chunk) {
    this.buffer.push(...chunk);
    const frames = [];
    for (;;) {
      const start = this.buffer.indexOf(START_BYTE);
      if (start === -1) {
        this.reset();
        break;
      }
      this.buffer.splice(0, start);
      if (this.buffer.length < HEADER_LENGTH) break;
      const [, version, , length, vendorHigh, vendorLow, high, low] = this.buffer;
      if ((version !== 3 && version !== 4) || vendorHigh !== 0x00 || vendorLow !== 0x0a) {
        this.buffer.shift(); // not a frame start: resynchronise
        continue;
      }
      if (this.buffer.length < HEADER_LENGTH + length) break;
      const frame = this.buffer.splice(0, HEADER_LENGTH + length);
      const command = (high << 8) | low;
      if (command & REPLY_BIT) {
        frames.push({ command: command & ~REPLY_BIT, payload: frame.slice(HEADER_LENGTH) });
      }
    }
    return frames;
  }

  reset() {
    this.buffer = [];
  }
}

// Single values sit in the last byte.
const decodeValue = (payload) => payload.at(-1) ?? null;

function decodeSwitch(payload) {
  const value = decodeValue(payload);
  return value === 0 || value === 1 ? value === 1 : null;
}

// Charging isn't reported. A bud that is away reads as 0 or out of range.
function decodeBattery(payload) {
  const level = decodeValue(payload);
  return level > 0 && level <= 100 ? { level } : null;
}

// One header byte, then [level, active] pairs.
function decodeAncLevel(payload) {
  for (let i = 1; i + 1 < payload.length; i += 2) {
    if (payload[i + 1] === 1) return payload[i];
  }
  return null;
}

function decodeFirmware(payload) {
  return String.fromCharCode(...payload.slice(1)).replace(/[\0 ]+$/, '');
}

export {
  Command, encodeFrame, FrameParser, decodeSwitch, decodeValue, decodeBattery, decodeAncLevel, decodeFirmware,
};
