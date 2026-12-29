// The panel: renders device state from the earbud core (see platform/shell.js).

import { shell } from '../platform/shell.js';
import { createIsland } from './island.js';
import { createPlacement } from './placement.js';
import { ICONS } from './icons.js';

const LOW_BATTERY = 20;
// Created once the app shell has answered.
let strengthControl = null;
let quickSettings = null;
let island = null;
let lastState = null;

// One switch at a time across mode buttons and intensity segments.
const switchLock = window.createSwitchLock({
  onToggle: (locked) => document.getElementById('noise-section').classList.toggle('busy', locked),
});

const $ = (sel) => document.querySelector(sel);

function applySymbols(symbols) {
  for (const el of document.querySelectorAll('[data-sym]')) {
    const url = symbols[el.dataset.sym];
    if (url) el.style.setProperty('--sym', `url("${url}")`);
  }
}

function renderHeader(state) {
  $('#panel').classList.toggle('disconnected', !state.connected);
  $('#device-name').textContent = state.connected ? state.name : 'Connect your earbuds';
  $('#device-status').textContent = state.connected ? 'Connected' : 'Not connected';
}

function renderBattery(battery) {
  for (const part of ['left', 'right', 'case']) {
    const el = $(`.bud[data-part="${part}"]`);
    const info = battery[part];
    // No case data (e.g. case closed or out of range): drop the column so the
    // buds sit centred. Missing buds stay visible but dimmed.
    el.hidden = part === 'case' && !info;
    el.classList.toggle('unavailable', !info);
    el.classList.toggle('low', Boolean(info && info.level <= LOW_BATTERY));
    const pct = el.querySelector('.pct');
    pct.setAttribute('aria-label', info ? `${info.level}%` : 'Unavailable');
    pct.textContent = info ? `${info.level}%` : '—';
    el.style.setProperty('--level', info ? info.level : 0);
  }
}

function renderNoiseMode(mode) {
  for (const btn of document.querySelectorAll('.option')) {
    btn.setAttribute('aria-checked', String(btn.dataset.mode === mode));
  }
}

function renderNoise(state) {
  switchLock.sync(state.noisePending);
  renderNoiseMode(state.noiseMode);
  strengthControl.render(state);
}

function render(state) {
  lastState = state;
  island.render(state);
  renderHeader(state);
  renderBattery(state.battery);
  renderNoise(state);
  quickSettings.render(state);
}

async function main() {
  const { symbols, device, appName, appVersion, island: initialIsland } = await shell.init();
  document.title = appName;
  for (const attr of ['title', 'aria-label']) $('#quit').setAttribute(attr, `Quit ${appName}`);
  $('#qs-app-version').textContent = `App version ${appVersion}`;
  applySymbols({ ...symbols, ...ICONS });

  strengthControl = window.createStrengthControl({
    lock: switchLock,
    onChange: (level) => {
      if (!shell.setAncLevel(level)) renderNoise(lastState);
    },
  });
  const views = window.createViews({ mainId: 'view-main', onDismiss: shell.dismiss });
  quickSettings = window.createQuickSettings({ api: shell, views });
  island = createIsland({ api: shell, views, initial: initialIsland ?? null });
  createPlacement({ api: shell, views }).start(initialIsland ?? null);
  render(device);
  shell.onDeviceState(render);

  $('#noise-options').addEventListener('click', (e) => {
    const btn = e.target.closest('.option');
    if (!btn || switchLock.locked || btn.getAttribute('aria-checked') === 'true') return;
    switchLock.lock(); // no more changes until the buds confirm this one
    renderNoiseMode(btn.dataset.mode);
    if (!shell.setNoiseMode(btn.dataset.mode)) renderNoise(lastState);
  });
  $('#open-bluetooth').addEventListener('click', () => shell.openBluetoothSettings());
  $('#quit').addEventListener('click', () => shell.quit());

  // The glance shows the device row: picture, name and battery. The
  // full panel keeps growing for settings and other pages.
  const panel = $('#panel');
  const glance = ['.device-badge', '.header-text', '.battery'];
  let lastHeight;
  let lastPreview;
  const sizePanel = new ResizeObserver(() => {
    const bounds = panel.getBoundingClientRect();
    const height = Math.ceil(bounds.height);
    let preview = height;
    if (!panel.classList.contains('disconnected') && views.isOpen('view-main')) {
      const bottom = Math.max(...glance.map((sel) => {
        const el = $(`#view-main ${sel}`);
        return el?.getClientRects().length ? el.getBoundingClientRect().bottom : 0;
      }));
      if (bottom > bounds.top) preview = Math.min(height, Math.ceil(bottom - bounds.top + 20));
    }
    if (height === lastHeight && preview === lastPreview) return;
    lastHeight = height;
    lastPreview = preview;
    island.setBody(height, preview);
    shell.setHeight(height, preview);
  });
  sizePanel.observe(panel);
  for (const view of document.querySelectorAll('#panel > .view')) sizePanel.observe(view);
}

main();
