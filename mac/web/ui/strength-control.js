// Noise-cancellation intensity, levels 1 to 5. Shown only while noise
// cancellation is on.
//
// Loaded as a classic script after segmented-control.js.

const ANC_LEVELS = [1, 2, 3, 4, 5];

window.createStrengthControl = function createStrengthControl({ onChange, lock }) {
  const root = document.getElementById('strength');
  const segmented = window.createSegmentedControl({
    container: document.getElementById('strength-segments'),
    items: ANC_LEVELS.map((level) => ({ value: String(level), label: String(level), title: `Level ${level}` })),
    lock,
    onSelect: (value) => onChange(Number(value)),
  });

  function render(state) {
    root.hidden = !state.connected || state.noiseMode !== 'anc';
    segmented.select(String(state.ancLevel), state.noisePending);
  }

  return { render };
};
