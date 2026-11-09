// Loads the Poppins font, and the Sanskrit one used for the verse at the foot of each page, from Google
// Fonts without holding up the page. The browser only downloads a font's letters once something on the page uses them.
//
// A plain stylesheet link in the page makes the browser wait for it before running any script, so on a
// connection that shows signal but moves no data, FinTrack would sit on its spinner even though every
// file it needs is saved on the device (see sw.js). Loaded this way, the page never waits for it: the
// text appears in the system font straight away and switches to Poppins once it has arrived. If it
// never arrives (offline), the system font simply stays.
//
// A plain script rather than a module, loaded in the <head> like theme.js, so it starts early.

(function loadPoppins() {
  const stylesheet = document.createElement('link');
  stylesheet.rel = 'stylesheet';
  stylesheet.href = 'https://fonts.googleapis.com/css2?family=Poppins:wght@400;500;600&family=Tiro+Devanagari+Sanskrit&display=swap';
  document.head.appendChild(stylesheet);
})();
