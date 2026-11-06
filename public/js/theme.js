// Picks light or dark before the page paints, so it never flashes the wrong colors. It also
// switches on privacy mode ("Hide amounts") here if you left it on, so your numbers never flash either.
// This is a plain script (not a module) on purpose: modules load too late for that.
//
// Order of preference: the theme you chose last time, then your device's setting, then dark.
(function chooseThemeBeforeFirstPaint() {
  var savedTheme = null;
  try {
    savedTheme = JSON.parse(localStorage.getItem('ft.theme'));
  } catch (error) {
    // Storage is blocked (private window, strict settings). Fall back to the device setting.
  }

  var theme = savedTheme;
  if (theme !== 'light' && theme !== 'dark') {
    theme = window.matchMedia('(prefers-color-scheme: light)').matches ? 'light' : 'dark';
  }

  document.documentElement.dataset.theme = theme;
  document.documentElement.style.colorScheme = theme;
})();

// Privacy mode is the same attribute that ui/privacy.js sets when you press "Hide amounts".
// The key is STORAGE_KEYS.privacyMode in core/storage.js; it holds true while amounts are hidden.
(function hideAmountsBeforeFirstPaint() {
  var amountsHidden = false;
  try {
    amountsHidden = JSON.parse(localStorage.getItem('ft.privacy')) === true;
  } catch (error) {
    // Storage is blocked. Amounts show, as they would for anyone who never turned privacy on.
  }

  if (amountsHidden) document.documentElement.dataset.privacy = 'on';
})();
