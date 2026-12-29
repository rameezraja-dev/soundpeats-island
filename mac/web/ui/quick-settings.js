// Quick Settings page: Control Center style tiles for game mode, touch lock and
// dual connection, plus the firmware version. Opened from the gear in the main
// header, with or without earbuds because it also holds the app's own settings;
// Back or Esc returns.
//
// Loaded as a classic script before renderer.js; exposes one global factory.

window.createQuickSettings = function createQuickSettings({ api, views }) {
  const $ = (id) => document.getElementById(id);
  const toggles = { gameMode: $('qs-game-mode'), touchLock: $('qs-touch-lock') };
  const dual = $('qs-dual');
  let state = null;

  $('settings').addEventListener('click', () => views.open('view-settings'));
  $('qs-back').addEventListener('click', () => views.back());

  for (const [name, tile] of Object.entries(toggles)) {
    tile.addEventListener('click', () => {
      if (!state || state.quick.pending[name]) return;
      api.setQuickToggle(name, !state.quick[name]);
    });
  }
  dual.addEventListener('click', () => {
    if (!state || state.dual.pending) return;
    api.setDualConnection(!state.dual.enabled);
  });

  function renderTile(tile, value, pending) {
    tile.setAttribute('aria-checked', String(Boolean(value)));
    tile.classList.toggle('on', Boolean(value));
    tile.querySelector('.qs-icon').classList.toggle('pending', pending);
    tile.querySelector('.qs-state').textContent = value === null ? '—' : value ? 'On' : 'Off';
  }

  function render(next) {
    state = next;
    if (!next.connected) return;
    const { quick } = next;
    for (const [name, tile] of Object.entries(toggles)) renderTile(tile, quick[name], quick.pending[name]);
    renderTile(dual, next.dual.enabled, next.dual.pending);
    $('qs-firmware').textContent = quick.firmware ?? '—';
  }

  return { render };
};
