// The error pages (404.html, 429.html) show a different line each visit. The lines live in the page's
// data-quips attribute, and the first one is already in the page, so it reads fine without scripts.

const line = document.querySelector('[data-quips]');
if (line) {
  try {
    const quips = JSON.parse(line.dataset.quips);
    line.textContent = quips[Math.floor(Math.random() * quips.length)];
  } catch {
    // A broken list: keep the line that's already there.
  }
}
