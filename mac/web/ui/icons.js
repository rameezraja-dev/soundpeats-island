// The panel's own icons, drawn as vectors: round-capped strokes, with dots
// standing in for the quiet parts. The rest are SF Symbols from the app shell
// (src-tauri/src/platform.rs).

const CENTER = 12;

const dot = (x, y, r = 1.15) => `<circle cx="${+x.toFixed(2)}" cy="${+y.toFixed(2)}" r="${r}" fill="#000" stroke="none"/>`;
const line = (d, width = 2) => `<path d="${d}" stroke-width="${width}"/>`;
const ring = (x, y, r, width = 2) => `<circle cx="${x}" cy="${y}" r="${r}" stroke-width="${width}"/>`;

function icon(body) {
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="#000" stroke-linecap="round" stroke-linejoin="round">${body}</svg>`;
  return `data:image/svg+xml,${encodeURIComponent(svg)}`;
}

function gear() {
  let teeth = '';
  for (let i = 0; i < 12; i += 1) {
    const a = (i * Math.PI) / 6;
    const at = (r) => `${(CENTER + r * Math.cos(a)).toFixed(2)} ${(CENTER + r * Math.sin(a)).toFixed(2)}`;
    teeth += `M${at(8)}L${at(10.8)}`;
    if (i % 4 === 0) teeth += `M${at(2.2)}L${at(7.6)}`;
  }
  return icon(ring(CENTER, CENTER, 7.7, 1.8) + ring(CENTER, CENTER, 2, 1.6) + line(teeth, 1.8));
}

export const ICONS = {
  // A dial turned all the way up.
  anc: icon(line('M3.34 18A10 10 0 1 1 20.66 18') + dot(CENTER, 13, 2.1)),
  off: icon(line('M3.7 3.7L20.3 20.3M10 3.1A9.2 9.2 0 0 1 21 13.9M2.9 10.2A9.2 9.2 0 0 0 5.6 18.6')),
  settings: gear(),
  back: icon(line('M21.5 12H3M12 3L3 12L12 21', 2.4)),
  touch: icon(
    line('M1.6 6.9C1.6 3.6 3.6 1.6 6.6 1.6', 1.8) + dot(9.5, 1.7, 1.3) + dot(1.6, 9.9, 1.3)
    + line('M9 22.4L3 13.8C2.2 12.5 3.6 11.3 4.8 12.3L7.4 14.5C8 15 8.5 14.7 8.5 14V6.7A1.6 1.6 0 0 1 11.7 6.7V13.6'
      + 'M11.7 10.4C13.3 9.7 14.8 10.5 14.8 12.1V15.4M14.8 11.8C16.4 11.2 17.9 12 17.9 13.6V16.8M17.9 13.4C19.6 12.9 21.3 14 21.3 15.9V22.6', 1.8)
  ),
  dual: icon(
    line('M12 3L22 9L12 15L2 9ZM12 9L22 15L12 21L2 15Z', 1.9) + dot(12, 6.3, 1) + dot(12, 17.7, 1)
  ),
};
