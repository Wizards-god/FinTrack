// The footer at the very bottom of every page: links to About, Privacy, Terms and the source code, and
// who made FinTrack. The plain pages (about.html, privacy.html, terms.html, 404.html, 429.html) carry the
// same markup, written out, since they don't run the app.

/** The footer's HTML. */
export function siteFooterHtml() {
  return `<footer class="site-footer">
    <nav aria-label="About FinTrack"><a href="/about">About</a><a href="/privacy">Privacy</a><a href="/terms">Terms</a><a href="https://github.com/Wizards-god/FinTrack" rel="noopener">Source ↗</a></nav>
    <p>Designed &amp; built by <a href="https://parjanya.me" rel="noopener">Parjanya Shankar</a></p>
  </footer>`;
}
