// Reusable macOS-style segmented control. Items: { value, label, title }.
// While a change is in flight the chosen segment shows a spinner and the
// shared lock blocks further clicks.
//
// Loaded as a classic script before the controls that use it.

window.createSegmentedControl = function createSegmentedControl({ container, items, lock, onSelect }) {
  function buildSegment({ value, label, title }) {
    const btn = document.createElement('button');
    btn.className = 'segment';
    btn.dataset.value = value;
    btn.setAttribute('role', 'radio');
    btn.title = title;

    const spinner = document.createElement('span');
    spinner.className = 'spinner';
    spinner.setAttribute('aria-hidden', 'true');

    const text = document.createElement('span');
    text.className = 'label';
    text.textContent = label;

    btn.append(spinner, text);
    return btn;
  }

  function select(value, pending = false) {
    for (const btn of container.children) {
      const selected = btn.dataset.value === value;
      btn.setAttribute('aria-checked', String(selected));
      btn.classList.toggle('pending', selected && pending);
      btn.setAttribute('aria-busy', String(selected && pending));
    }
  }

  container.replaceChildren(...items.map(buildSegment));
  container.addEventListener('click', (e) => {
    const btn = e.target.closest('.segment');
    if (!btn || lock.locked || btn.getAttribute('aria-checked') === 'true') return;
    lock.lock(); // no more changes until the earbuds confirm this one
    select(btn.dataset.value, true); // instant feedback; device state confirms
    onSelect(btn.dataset.value);
  });

  return { select };
};
