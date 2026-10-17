// Picks light or dark before the page paints, so it never flashes the wrong colors.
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
