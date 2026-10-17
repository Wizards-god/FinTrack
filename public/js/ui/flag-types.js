// The kinds of "needs a look" flags the nightly sync can put on a transaction, and how each is shown.

export const FLAG_TYPES = [
  {
    type: 'needs_receipt',
    shortLabel: 'Receipt', // on the little pill in transaction lists
    title: 'Needs a receipt', // as a heading in Review and in the detail sheet
    hint: 'Upload the receipt (photo, screenshot or PDF) to your FinTrack folder. Claude matches it by amount and date, and writes what you bought onto the transaction.',
  },
  {
    type: 'unclear',
    shortLabel: 'Unclear',
    title: 'Unclear',
    hint: 'Claude couldn’t tell what this was. Copy the note line, finish it, and save it as a .txt in your FinTrack folder.',
  },
  {
    type: 'check',
    shortLabel: 'Check',
    title: 'Check my guess',
    hint: 'Probably right, but worth a glance. Only write a note if the guess is wrong.',
  },
  {
    type: 'unmatched',
    shortLabel: 'Unmatched',
    title: 'Unmatched',
    hint: 'Something that didn’t line up during the sync.',
  },
];

const flagTypeNamed = (type) => FLAG_TYPES.find((flagType) => flagType.type === type);

export const flagShortLabel = (type) => flagTypeNamed(type)?.shortLabel || 'Review';
export const flagTitle = (type) => flagTypeNamed(type)?.title || 'Review';
