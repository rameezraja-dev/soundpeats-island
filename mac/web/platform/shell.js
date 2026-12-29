// `shell`: everything the UI needs from outside the page.
//
// The earbud logic (web/core) runs here in the web view; the app shell
// (src-tauri) provides the window, tray, system symbols and the Bluetooth
// transport.

import { SoundpeatsDevice } from '../core/soundpeats-device.js';
import { BluetoothBridge } from './bluetooth-bridge.js';

const { invoke } = window.__TAURI__.core;
const { listen } = window.__TAURI__.event;

// The shell reports the product name in `init`.
let appName = 'Soundpeats Mac';

const bridge = new BluetoothBridge({ invoke, listen });
const device = new SoundpeatsDevice(bridge);
const panelListeners = [];
const islandListeners = [];
let islandState;

// ---- tray tooltip -----------------------------------------------------------

let tooltip = null;
device.on('change', (state) => {
  const next = state.connected ? `${appName} · ${state.name}` : appName;
  if (next === tooltip) return;
  tooltip = next;
  invoke('set_tooltip', { text: next });
});

// ---- start-up ---------------------------------------------------------------

async function init() {
  await listen('popover:shown', () => {
    device.refreshPanel();
    for (const cb of panelListeners) cb();
  });
  await listen('island:state', ({ payload }) => {
    islandState = payload;
    for (const cb of islandListeners) cb(payload);
  });

  const info = await invoke('init');
  appName = info.appName;
  await bridge.start();
  return { ...info, island: islandState === undefined ? info.island : islandState, device: device.getState() };
}

const shell = {
  init,
  setHeight: (height, preview) => invoke('set_height', { height, preview }),
  onPanelShown: (cb) => panelListeners.push(cb),
  onIsland: (cb) => islandListeners.push(cb),
  setIslandMode: (mode) => invoke('set_island_mode', { mode }),
  setIslandHit: (width, height) => invoke('set_island_hit', { width, height }),
  onIslandHover: (cb) => listen('island:hover', ({ payload }) => cb(payload)),
  // { value: 'island' | 'menubar', asked }, or null on a Mac without a notch.
  placement: () => invoke('placement'),
  setPlacement: (placement) => invoke('set_placement', { placement }),
  dismiss: () => invoke('dismiss_panel'),
  quit: () => invoke('quit'),
  openBluetoothSettings: () => invoke('open_bluetooth_settings'),

  onDeviceState: (cb) => device.on('change', cb),
  setNoiseMode: (mode) => device.setNoiseMode(mode),
  setAncLevel: (level) => device.setAncLevel(level),
  setQuickToggle: (name, on) => device.setQuickToggle(name, on),
  setDualConnection: (on) => device.setDualConnection(on),
};

export { shell };
