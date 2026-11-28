// A small PDF writer: just enough to lay out the spending report. Pages of text, rectangles and
// lines, in the two Helvetica fonts every PDF reader has built in. No library, no font files.
//
// How a PDF file is put together (version 1.4, the plain kind with no compression):
//
//   %PDF-1.4                       the header
//   1 0 obj << … >> endobj         numbered objects: the catalog, the page list, fonts, each page
//   2 0 obj << … >> endobj         and the drawing instructions ("content stream") for each page
//   …
//   xref                           a table saying where each object starts, as a byte offset
//   trailer << … >>                which object is the catalog, and which holds the title and author
//   startxref 1234 %%EOF           where the xref table starts, so a reader can find everything else
//
// PDF measures in points (72 to the inch) from the BOTTOM-left corner of the page, y going up.
// That's awkward for laying out a report that flows downwards, so this file's drawing functions
// take TOP-left coordinates (y going down, like a web page) and flip them on the way out.

/** US Letter, in points: 8.5 × 11 inches. */
export const PAGE_WIDTH = 612;
export const PAGE_HEIGHT = 792;

/** The two fonts, by the names the drawing functions use. Both are among the 14 fonts every PDF reader must have. */
const FONTS = {
  regular: { resourceName: 'F1', baseFont: 'Helvetica' },
  bold: { resourceName: 'F2', baseFont: 'Helvetica-Bold' },
};

const ELLIPSIS = '…';

// A rounded corner drawn with one Bézier curve: the control points sit this far along each edge
// (as a fraction of the radius) to make the curve as close to a quarter circle as possible.
const BEZIER_CIRCLE_FACTOR = 0.5523;

/* -------------------------------------------------------------------------- */
/* Glyph widths                                                               */
/* -------------------------------------------------------------------------- */

// How wide each character is, in thousandths of the font size, copied from Adobe's font metrics
// files (Helvetica.afm and Helvetica-Bold.afm). With these we can measure text exactly, which is
// what makes right-aligned amounts and "…" truncation line up.
//
// The tables are indexed by WinAnsi code (the Windows "ANSI" character set the fonts are told to
// use), from 32 (space) to 255 (ÿ), sixteen to a row. The few codes WinAnsi leaves unused
// have a width of 0.

const HELVETICA_WIDTHS = [
  278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278,  // 32: space ! " # $ % & ' ( ) * + , - . /
  556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556,  // 48: 0–9 : ; < = > ?
  1015, 667, 667, 722, 722, 667, 611, 778, 722, 278, 500, 667, 556, 833, 722, 778,  // 64: @ A–O
  667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556,  // 80: P–Z [ \ ] ^ _
  333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556,  // 96: ` a–o
  556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584, 0,  // 112: p–z { | } ~ (unused)
  556, 0, 222, 556, 333, 1000, 556, 556, 333, 1000, 667, 333, 1000, 0, 611, 0,  // 128: € (unused) ‚ ƒ „ … † ‡ ˆ ‰ Š ‹ Œ (unused) Ž (unused)
  0, 222, 222, 333, 333, 350, 556, 1000, 333, 1000, 500, 333, 944, 0, 500, 667,  // 144: (unused) ‘ ’ “ ” • – — ˜ ™ š › œ (unused) ž Ÿ
  278, 333, 556, 556, 556, 556, 260, 556, 333, 737, 370, 556, 584, 333, 737, 333,  // 160: no-break space ¡ ¢ £ ¤ ¥ ¦ § ¨ © ª « ¬ soft hyphen ® ¯
  400, 584, 333, 333, 333, 556, 537, 278, 333, 333, 365, 556, 834, 834, 834, 611,  // 176: ° ± ² ³ ´ µ ¶ · ¸ ¹ º » ¼ ½ ¾ ¿
  667, 667, 667, 667, 667, 667, 1000, 722, 667, 667, 667, 667, 278, 278, 278, 278,  // 192: À Á Â Ã Ä Å Æ Ç È É Ê Ë Ì Í Î Ï
  722, 722, 778, 778, 778, 778, 778, 584, 778, 722, 722, 722, 722, 667, 667, 611,  // 208: Ð Ñ Ò Ó Ô Õ Ö × Ø Ù Ú Û Ü Ý Þ ß
  556, 556, 556, 556, 556, 556, 889, 500, 556, 556, 556, 556, 278, 278, 278, 278,  // 224: à á â ã ä å æ ç è é ê ë ì í î ï
  556, 556, 556, 556, 556, 556, 556, 584, 611, 556, 556, 556, 556, 500, 556, 500,  // 240: ð ñ ò ó ô õ ö ÷ ø ù ú û ü ý þ ÿ
];

const HELVETICA_BOLD_WIDTHS = [
  278, 333, 474, 556, 556, 889, 722, 238, 333, 333, 389, 584, 278, 333, 278, 278,  // 32: space ! " # $ % & ' ( ) * + , - . /
  556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 333, 333, 584, 584, 584, 611,  // 48: 0–9 : ; < = > ?
  975, 722, 722, 722, 722, 667, 611, 778, 722, 278, 556, 722, 611, 833, 722, 778,  // 64: @ A–O
  667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 333, 278, 333, 584, 556,  // 80: P–Z [ \ ] ^ _
  333, 556, 611, 556, 611, 556, 333, 611, 611, 278, 278, 556, 278, 889, 611, 611,  // 96: ` a–o
  611, 611, 389, 556, 333, 611, 556, 778, 556, 556, 500, 389, 280, 389, 584, 0,  // 112: p–z { | } ~ (unused)
  556, 0, 278, 556, 500, 1000, 556, 556, 333, 1000, 667, 333, 1000, 0, 611, 0,  // 128: € (unused) ‚ ƒ „ … † ‡ ˆ ‰ Š ‹ Œ (unused) Ž (unused)
  0, 278, 278, 500, 500, 350, 556, 1000, 333, 1000, 556, 333, 944, 0, 500, 667,  // 144: (unused) ‘ ’ “ ” • – — ˜ ™ š › œ (unused) ž Ÿ
  278, 333, 556, 556, 556, 556, 280, 556, 333, 737, 370, 556, 584, 333, 737, 333,  // 160: no-break space ¡ ¢ £ ¤ ¥ ¦ § ¨ © ª « ¬ soft hyphen ® ¯
  400, 584, 333, 333, 333, 611, 556, 278, 333, 333, 365, 556, 834, 834, 834, 611,  // 176: ° ± ² ³ ´ µ ¶ · ¸ ¹ º » ¼ ½ ¾ ¿
  722, 722, 722, 722, 722, 722, 1000, 722, 667, 667, 667, 667, 278, 278, 278, 278,  // 192: À Á Â Ã Ä Å Æ Ç È É Ê Ë Ì Í Î Ï
  722, 722, 778, 778, 778, 778, 778, 584, 778, 722, 722, 722, 722, 667, 667, 611,  // 208: Ð Ñ Ò Ó Ô Õ Ö × Ø Ù Ú Û Ü Ý Þ ß
  556, 556, 556, 556, 556, 556, 889, 556, 556, 556, 556, 556, 278, 278, 278, 278,  // 224: à á â ã ä å æ ç è é ê ë ì í î ï
  611, 611, 611, 611, 611, 611, 611, 584, 611, 611, 611, 611, 611, 556, 611, 556,  // 240: ð ñ ò ó ô õ ö ÷ ø ù ú û ü ý þ ÿ
];

const FIRST_WIDTH_CODE = 32; // the tables start at the space character

const WIDTHS_BY_FONT = { regular: HELVETICA_WIDTHS, bold: HELVETICA_BOLD_WIDTHS };

/* -------------------------------------------------------------------------- */
/* Text encoding                                                              */
/* -------------------------------------------------------------------------- */

// JavaScript strings are Unicode, but these fonts only know the 218 characters of WinAnsi.
// Plain ASCII and the Latin-1 accents (é, ñ, ü…) have the same numbers in both. The rest of
// WinAnsi's punctuation lives at codes 128–159, listed here.
const WIN_ANSI_EXTRAS = {
  '€': 128, '‚': 130, 'ƒ': 131, '„': 132, '…': 133, '†': 134, '‡': 135, 'ˆ': 136, '‰': 137, 'Š': 138, '‹': 139, 'Œ': 140,
  'Ž': 142, '‘': 145, '’': 146, '“': 147, '”': 148, '•': 149, '–': 150, '—': 151, '˜': 152, '™': 153, 'š': 154,
  '›': 155, 'œ': 156, 'ž': 158, 'Ÿ': 159,
};

// Characters WinAnsi doesn't have but that have a close enough stand-in.
const STAND_INS = {
  '−': '-', // the real minus sign the app uses for amounts (core/format.js)
  '\u2009': ' ', // thin space
  '\u202f': ' ', // narrow no-break space, which some browsers put before "AM" and "PM"
  '\t': ' ',
  '\n': ' ',
};

const UNKNOWN_CHARACTER_CODE = 63; // "?", for anything with no WinAnsi equivalent (emoji, Chinese…)

/** One character → its WinAnsi code (a number from 32 to 255). */
function winAnsiCode(character) {
  const usable = STAND_INS[character] ?? character;
  const unicode = usable.codePointAt(0);

  const isPrintableAscii = unicode >= 32 && unicode <= 126;
  const isLatin1 = unicode >= 160 && unicode <= 255;
  if (isPrintableAscii || isLatin1) return unicode;

  return WIN_ANSI_EXTRAS[usable] ?? UNKNOWN_CHARACTER_CODE;
}

/** A string → the list of WinAnsi codes the fonts will draw. */
function toWinAnsiCodes(text) {
  const codes = [];
  for (const character of String(text ?? '')) codes.push(winAnsiCode(character)); // for…of walks whole characters, emoji included
  return codes;
}

/**
 * Writes text as a PDF string literal: "(Hello)". Brackets and backslashes need a backslash in
 * front, and everything outside plain ASCII is written as a three-digit octal code (\351 for é),
 * which keeps the whole file readable ASCII.
 */
function pdfStringLiteral(codes) {
  let literal = '(';
  for (const code of codes) {
    const character = String.fromCharCode(code);
    if (character === '(' || character === ')' || character === '\\') literal += `\\${character}`;
    else if (code < 32 || code > 126) literal += `\\${code.toString(8).padStart(3, '0')}`;
    else literal += character;
  }
  return `${literal})`;
}

/**
 * Text for the document information (title, author). Those can hold any Unicode, written as
 * UTF-16 in hexadecimal, after the FE FF marker that says so: "Hi" → <FEFF00480069>.
 */
function pdfUnicodeString(text) {
  let hex = 'FEFF';
  for (let index = 0; index < text.length; index++) {
    hex += text.charCodeAt(index).toString(16).toUpperCase().padStart(4, '0');
  }
  return `<${hex}>`;
}

/* -------------------------------------------------------------------------- */
/* Numbers and colors                                                         */
/* -------------------------------------------------------------------------- */

/** Numbers in the file: at most two decimals, no trailing zeros. 72 → "72", 10.456 → "10.46". */
function pdfNumber(value) {
  return String(Math.round(value * 100) / 100);
}

/** "#8a6528" → "0.541 0.396 0.157": PDF colors are red, green and blue from 0 to 1. */
function pdfColor(hexColor) {
  const hex = hexColor.replace('#', '');
  const channels = [0, 2, 4].map((start) => parseInt(hex.slice(start, start + 2), 16) / 255);
  return channels.map((channel) => String(Math.round(channel * 1000) / 1000)).join(' ');
}

/** A moment as a PDF date: "D:20261031142500-05'00'" (local time, then the offset from UTC). */
function pdfDate(date) {
  const twoDigits = (number) => String(number).padStart(2, '0');
  const offsetMinutes = -date.getTimezoneOffset(); // getTimezoneOffset is positive west of UTC, so flip it
  const offsetSign = offsetMinutes >= 0 ? '+' : '-';
  const offsetHours = twoDigits(Math.floor(Math.abs(offsetMinutes) / 60));
  const offsetRest = twoDigits(Math.abs(offsetMinutes) % 60);

  return `D:${date.getFullYear()}${twoDigits(date.getMonth() + 1)}${twoDigits(date.getDate())}`
    + `${twoDigits(date.getHours())}${twoDigits(date.getMinutes())}${twoDigits(date.getSeconds())}`
    + `${offsetSign}${offsetHours}'${offsetRest}'`;
}

/* -------------------------------------------------------------------------- */
/* Shapes                                                                     */
/* -------------------------------------------------------------------------- */

/**
 * The path of a rectangle with rounded corners, in PDF coordinates (left and bottom edges).
 * Straight edges with a quarter-circle curve at each corner, going round anticlockwise.
 */
function roundedRectanglePath(left, bottom, width, height, radius) {
  const right = left + width;
  const top = bottom + height;
  const handle = radius * BEZIER_CIRCLE_FACTOR;
  const point = (x, y) => `${pdfNumber(x)} ${pdfNumber(y)}`;

  return [
    `${point(left + radius, bottom)} m`,
    `${point(right - radius, bottom)} l`,
    `${point(right - radius + handle, bottom)} ${point(right, bottom + radius - handle)} ${point(right, bottom + radius)} c`,
    `${point(right, top - radius)} l`,
    `${point(right, top - radius + handle)} ${point(right - radius + handle, top)} ${point(right - radius, top)} c`,
    `${point(left + radius, top)} l`,
    `${point(left + radius - handle, top)} ${point(left, top - radius + handle)} ${point(left, top - radius)} c`,
    `${point(left, bottom + radius)} l`,
    `${point(left, bottom + radius - handle)} ${point(left + radius - handle, bottom)} ${point(left + radius, bottom)} c`,
    'h', // close the path
  ].join('\n');
}

/* -------------------------------------------------------------------------- */
/* The document                                                               */
/* -------------------------------------------------------------------------- */

/**
 * Starts an empty PDF. Call addPage(), draw on it, repeat, then toBlob().
 *
 *   const pdf = createPdfDocument({ title: 'Spending report', author: 'Sam' });
 *   pdf.addPage();
 *   pdf.text(54, 80, 'Hello', { font: 'bold', size: 24 });
 *   const file = pdf.toBlob();
 *
 * Every position is in points from the TOP-left corner of the page. Colors are '#rrggbb'.
 */
export function createPdfDocument({ title = '', author = '' } = {}) {
  // Each page is a list of drawing instructions, written out as its content stream at the end.
  const pages = [];
  let currentPage = null;
  // The clickable links on each page (same order as pages): { x, y, width, height, url }, from the top.
  const linksByPage = [];
  let currentLinks = null;

  function draw(instructions) {
    if (!currentPage) throw new Error('Call addPage() before drawing on the PDF.');
    currentPage.push(instructions);
  }

  /** How wide `text` is in points, in the given font and size. */
  function measureText(text, font = 'regular', size = 10) {
    const widths = WIDTHS_BY_FONT[font] || HELVETICA_WIDTHS;
    let thousandths = 0;
    for (const code of toWinAnsiCodes(text)) thousandths += widths[code - FIRST_WIDTH_CODE] || 0;
    return (thousandths * size) / 1000;
  }

  /** `text` if it fits in maxWidth; otherwise as much of it as fits, followed by "…". */
  function fitText(text, font = 'regular', size = 10, maxWidth = Infinity) {
    const fullText = String(text ?? '');
    if (measureText(fullText, font, size) <= maxWidth) return fullText;

    const characters = [...fullText];
    while (characters.length) {
      characters.pop();
      const shortened = `${characters.join('').trimEnd()}${ELLIPSIS}`;
      if (measureText(shortened, font, size) <= maxWidth) return shortened;
    }
    return '';
  }

  return {
    /** Starts a new page; everything drawn from now on goes on it. Returns its page number (1, 2, …). */
    addPage() {
      currentPage = [];
      currentLinks = [];
      pages.push(currentPage);
      linksByPage.push(currentLinks);
      return pages.length;
    },

    /** Goes back to an earlier page to draw more on it, e.g. "Page 2 of 5" once the page count is known. */
    goToPage(pageNumber) {
      if (!pages[pageNumber - 1]) throw new Error(`There is no page ${pageNumber}.`);
      currentPage = pages[pageNumber - 1];
      currentLinks = linksByPage[pageNumber - 1];
    },

    /**
     * Makes a rectangle of the current page clickable, opening `url` (draw the text that shows there
     * yourself). The rectangle's top-left corner is at (x, y), measured from the top like everything else.
     */
    link(x, y, width, height, url) {
      if (!currentLinks) throw new Error('Call addPage() before adding a link.');
      currentLinks.push({ x, y, width, height, url });
    },

    get pageCount() {
      return pages.length;
    },

    measureText,
    fitText,

    /**
     * Writes one line of text. `y` is the baseline (the line the letters sit on), from the top
     * of the page. align 'right' puts the END of the text at x; 'center' centers it on x.
     * Returns the text's width, for placing whatever comes next to it.
     */
    text(x, y, content, { font = 'regular', size = 10, color = '#000000', align = 'left' } = {}) {
      const width = measureText(content, font, size);
      let left = x;
      if (align === 'right') left = x - width;
      if (align === 'center') left = x - width / 2;

      const fontName = (FONTS[font] || FONTS.regular).resourceName;
      draw(`BT /${fontName} ${pdfNumber(size)} Tf ${pdfColor(color)} rg ${pdfNumber(left)} ${pdfNumber(PAGE_HEIGHT - y)} Td `
        + `${pdfStringLiteral(toWinAnsiCodes(content))} Tj ET`);
      return width;
    },

    /**
     * A rectangle with its top-left corner at (x, y). Give it a fill color, a stroke (outline)
     * color, or both. radius rounds the corners; a radius of half the height makes a pill or a dot.
     */
    rect(x, y, width, height, { fill = null, stroke = null, lineWidth = 1, radius = 0 } = {}) {
      if (!fill && !stroke) return;
      const bottom = PAGE_HEIGHT - y - height;
      const cornerRadius = Math.min(radius, width / 2, height / 2);

      const path = cornerRadius > 0
        ? roundedRectanglePath(x, bottom, width, height, cornerRadius)
        : `${pdfNumber(x)} ${pdfNumber(bottom)} ${pdfNumber(width)} ${pdfNumber(height)} re`;

      let paint = 'f'; // fill only
      if (stroke && !fill) paint = 'S'; // stroke only
      if (stroke && fill) paint = 'B'; // both

      const colors = [fill ? `${pdfColor(fill)} rg` : '', stroke ? `${pdfColor(stroke)} RG ${pdfNumber(lineWidth)} w` : ''].filter(Boolean).join(' ');
      draw(`${colors}\n${path}\n${paint}`);
    },

    /** A straight line. cap 'round' gives it rounded ends, so joined segments look like one line. */
    line(x1, y1, x2, y2, { color = '#000000', width = 1, cap = 'butt' } = {}) {
      const lineCap = cap === 'round' ? 1 : 0; // PDF's numbers for butt and round line ends
      draw(`${pdfColor(color)} RG ${pdfNumber(width)} w ${lineCap} J `
        + `${pdfNumber(x1)} ${pdfNumber(PAGE_HEIGHT - y1)} m ${pdfNumber(x2)} ${pdfNumber(PAGE_HEIGHT - y2)} l S`);
    },

    /** The finished file as bytes. */
    toBytes() {
      if (!pages.length) pages.push([]); // a PDF needs at least one page, even a blank one
      return serializeDocument(pages, linksByPage, { title, author });
    },

    /** The finished file, ready to download. */
    toBlob() {
      return new Blob([this.toBytes()], { type: 'application/pdf' });
    },
  };
}

/* -------------------------------------------------------------------------- */
/* Writing the file                                                           */
/* -------------------------------------------------------------------------- */

/**
 * Collects the file's bytes and keeps count of them, because the xref table at the end needs
 * the exact byte position where each object starts.
 */
function createByteWriter() {
  const chunks = [];
  let length = 0;

  return {
    get length() {
      return length;
    },

    /** Adds a string whose characters are all single bytes (0–255), as everything in this file is. */
    write(text) {
      const bytes = new Uint8Array(text.length);
      for (let index = 0; index < text.length; index++) bytes[index] = text.charCodeAt(index) & 0xff;
      chunks.push(bytes);
      length += bytes.length;
    },

    toBytes() {
      const result = new Uint8Array(length);
      let position = 0;
      for (const chunk of chunks) {
        result.set(chunk, position);
        position += chunk.length;
      }
      return result;
    },
  };
}

// Object numbers. Pages come after the fixed objects, two each: the page, then its content stream.
const CATALOG_OBJECT = 1;
const PAGE_LIST_OBJECT = 2;
const REGULAR_FONT_OBJECT = 3;
const BOLD_FONT_OBJECT = 4;
const INFO_OBJECT = 5;
const FIRST_PAGE_OBJECT = 6;

/** Turns the pages' drawing instructions, and their links (one list per page), into a complete PDF file. */
function serializeDocument(pages, linksByPage, { title, author }) {
  const file = createByteWriter();
  const objectOffsets = []; // objectOffsets[n] = the byte where object n starts

  function writeObject(number, body) {
    objectOffsets[number] = file.length;
    file.write(`${number} 0 obj\n${body}\nendobj\n`);
  }

  const pageObjectNumber = (pageIndex) => FIRST_PAGE_OBJECT + pageIndex * 2;
  const contentObjectNumber = (pageIndex) => FIRST_PAGE_OBJECT + pageIndex * 2 + 1;

  // The header. The second line has a few bytes above 127, the usual hint to file-transfer tools
  // that this file is binary and shouldn't have its line endings "fixed".
  file.write('%PDF-1.4\n%âãÏÓ\n');

  writeObject(CATALOG_OBJECT, `<< /Type /Catalog /Pages ${PAGE_LIST_OBJECT} 0 R >>`);

  const pageReferences = pages.map((_, pageIndex) => `${pageObjectNumber(pageIndex)} 0 R`).join(' ');
  writeObject(PAGE_LIST_OBJECT, `<< /Type /Pages /Kids [${pageReferences}] /Count ${pages.length} >>`);

  // The standard fonts aren't embedded; WinAnsiEncoding tells the reader which character each byte means.
  writeObject(REGULAR_FONT_OBJECT, `<< /Type /Font /Subtype /Type1 /BaseFont /${FONTS.regular.baseFont} /Encoding /WinAnsiEncoding >>`);
  writeObject(BOLD_FONT_OBJECT, `<< /Type /Font /Subtype /Type1 /BaseFont /${FONTS.bold.baseFont} /Encoding /WinAnsiEncoding >>`);

  writeObject(INFO_OBJECT, `<< /Title ${pdfUnicodeString(title)} /Author ${pdfUnicodeString(author)} `
    + `/Creator ${pdfUnicodeString('FinTrack')} /CreationDate (${pdfDate(new Date())}) >>`);

  const fontResources = `/Font << /${FONTS.regular.resourceName} ${REGULAR_FONT_OBJECT} 0 R /${FONTS.bold.resourceName} ${BOLD_FONT_OBJECT} 0 R >>`;

  pages.forEach((instructions, pageIndex) => {
    // Links are annotations on the page: a rectangle (from the bottom, as PDF counts) and the address it opens.
    const annotations = linksByPage[pageIndex].map((link) => {
      const rect = [link.x, PAGE_HEIGHT - link.y - link.height, link.x + link.width, PAGE_HEIGHT - link.y].map(pdfNumber).join(' ');
      return `<< /Type /Annot /Subtype /Link /Rect [${rect}] /Border [0 0 0] /A << /S /URI /URI ${pdfStringLiteral(toWinAnsiCodes(link.url))} >> >>`;
    });
    const annotationsEntry = annotations.length ? ` /Annots [${annotations.join(' ')}]` : '';
    writeObject(pageObjectNumber(pageIndex), `<< /Type /Page /Parent ${PAGE_LIST_OBJECT} 0 R /MediaBox [0 0 ${PAGE_WIDTH} ${PAGE_HEIGHT}] `
      + `/Resources << ${fontResources} >> /Contents ${contentObjectNumber(pageIndex)} 0 R${annotationsEntry} >>`);

    // Every instruction is plain ASCII (see pdfStringLiteral), so its length in characters is its length in bytes.
    const stream = instructions.join('\n');
    writeObject(contentObjectNumber(pageIndex), `<< /Length ${stream.length} >>\nstream\n${stream}\nendstream`);
  });

  // The cross-reference table: one 20-byte line per object, giving its byte offset.
  // Object 0 is a required placeholder at the head of the (empty) list of free objects.
  const objectCount = objectOffsets.length;
  const xrefOffset = file.length;
  let xref = `xref\n0 ${objectCount}\n0000000000 65535 f \n`;
  for (let number = 1; number < objectCount; number++) {
    xref += `${String(objectOffsets[number]).padStart(10, '0')} 00000 n \n`;
  }
  file.write(xref);

  file.write(`trailer\n<< /Size ${objectCount} /Root ${CATALOG_OBJECT} 0 R /Info ${INFO_OBJECT} 0 R >>\nstartxref\n${xrefOffset}\n%%EOF\n`);

  return file.toBytes();
}
