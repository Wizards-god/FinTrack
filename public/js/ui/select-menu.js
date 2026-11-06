// A dropdown that matches the app, for picking one choice from a list (the export sheet's period).
// The browser's own <select> looks different on every device and can't be styled when open, so this
// draws its own: a button showing the current choice, and below it a list of choices, grouped under
// small headings, with a check mark beside the chosen one.
//
// It follows the usual pattern for a listbox, so it works with a keyboard and a screen reader:
//   on the button: Enter, Space, ↓ or ↑ open the list
//   in the list:   ↑ ↓ move, Home / End jump to the ends, Enter or Space choose, Escape or Tab close
// Tapping outside the list closes it too.

import { escapeHtml } from '../core/dom.js';
import { ICONS } from '../icons.js';

/**
 * The dropdown's markup.
 *   id            the dropdown's id; its parts get ids built from it
 *   labelId       the id of the visible label naming the dropdown ("Period")
 *   groups        [{ heading, options: [{ value, label, buttonLabel? }] }]; a group without a heading has no
 *                 title line. buttonLabel is what the button shows once that option is chosen, when it
 *                 needs more than the list does ("October" under the heading "2026" → "October 2026").
 *   selectedValue the value chosen to begin with
 *   icon          an optional icon from icons.js shown at the start of the button
 */
export function selectMenuHtml({ id, labelId, groups, selectedValue, icon = '' }) {
  const allOptions = groups.flatMap((group) => group.options);
  const selectedOption = allOptions.find((option) => option.value === selectedValue) || allOptions[0];

  const groupsHtml = groups.map((group) => {
    const heading = group.heading ? `<li class="select-menu-heading" role="presentation">${escapeHtml(group.heading)}</li>` : '';
    const options = group.options.map((option) => optionHtml(id, option, option.value === selectedOption?.value)).join('');
    return heading + options;
  }).join('<li class="select-menu-divider" role="separator"></li>');

  return `<div class="select-menu" id="${escapeHtml(id)}" data-value="${escapeHtml(selectedOption?.value ?? '')}">
      <button type="button" class="select-menu-button" aria-haspopup="listbox" aria-expanded="false"
        aria-labelledby="${escapeHtml(labelId)} ${escapeHtml(id)}-current">
        ${icon}<span class="select-menu-current" id="${escapeHtml(id)}-current">${escapeHtml(buttonLabelOf(selectedOption))}</span>${ICONS.chevronDown}
      </button>
      <ul class="select-menu-list" role="listbox" tabindex="-1" aria-labelledby="${escapeHtml(labelId)}" hidden>${groupsHtml}</ul>
    </div>`;
}

/** What the button says for an option: its buttonLabel if it has one, else its label. */
function buttonLabelOf(option) {
  return option?.buttonLabel || option?.label || '';
}

/**
 * One choice in the list. Its id is made from the dropdown's id and the option's value, so
 * aria-activedescendant can point at it. A screen reader hears the full name (buttonLabel): it doesn't
 * see the year headings, so "October" alone wouldn't say which October.
 */
function optionHtml(menuId, option, isSelected) {
  return `<li class="select-menu-option" role="option" id="${escapeHtml(menuId)}-option-${escapeHtml(option.value)}"
      data-value="${escapeHtml(option.value)}" data-button-label="${escapeHtml(buttonLabelOf(option))}"
      aria-label="${escapeHtml(buttonLabelOf(option))}" aria-selected="${isSelected}">
      <span>${escapeHtml(option.label)}</span>${ICONS.check}
    </li>`;
}

/**
 * Makes a dropdown drawn by selectMenuHtml work. onChange(value) runs whenever a different choice is made.
 * Returns { value() } to read the current choice.
 */
export function attachSelectMenu(menuElement, { onChange = () => {} } = {}) {
  const button = menuElement.querySelector('.select-menu-button');
  const list = menuElement.querySelector('.select-menu-list');
  const currentLabel = menuElement.querySelector('.select-menu-current');
  const options = [...list.querySelectorAll('[role="option"]')];

  // The option the keyboard is on while the list is open. Focus stays on the list itself, and
  // aria-activedescendant tells a screen reader which option that is.
  let activeIndex = -1;

  const isOpen = () => !list.hidden;
  const selectedIndex = () => Math.max(0, options.findIndex((option) => option.dataset.value === menuElement.dataset.value));

  function moveTo(index) {
    activeIndex = Math.min(Math.max(index, 0), options.length - 1);
    options.forEach((option, optionIndex) => option.classList.toggle('active', optionIndex === activeIndex));
    list.setAttribute('aria-activedescendant', options[activeIndex].id);
    options[activeIndex].scrollIntoView({ block: 'nearest' });
  }

  function open() {
    list.hidden = false;
    button.setAttribute('aria-expanded', 'true');
    moveTo(selectedIndex());
    list.focus({ preventScroll: true });
    document.addEventListener('pointerdown', closeWhenPressedOutside, true);
  }

  function close({ returnFocus = true } = {}) {
    list.hidden = true;
    button.setAttribute('aria-expanded', 'false');
    document.removeEventListener('pointerdown', closeWhenPressedOutside, true);
    if (returnFocus) button.focus({ preventScroll: true });
  }

  function closeWhenPressedOutside(event) {
    if (!menuElement.contains(event.target)) close({ returnFocus: false });
  }

  function choose(index) {
    const option = options[index];
    const changed = option.dataset.value !== menuElement.dataset.value;
    options.forEach((each) => each.setAttribute('aria-selected', String(each === option)));
    menuElement.dataset.value = option.dataset.value;
    currentLabel.textContent = option.dataset.buttonLabel;
    close();
    if (changed) onChange(option.dataset.value);
  }

  button.addEventListener('click', () => (isOpen() ? close() : open()));

  button.addEventListener('keydown', (event) => {
    if (['ArrowDown', 'ArrowUp'].includes(event.key)) {
      event.preventDefault(); // otherwise the page scrolls
      open();
    }
  });

  list.addEventListener('click', (event) => {
    const option = event.target.closest('[role="option"]');
    if (option) choose(options.indexOf(option));
  });

  list.addEventListener('keydown', (event) => {
    switch (event.key) {
      case 'ArrowDown': moveTo(activeIndex + 1); break;
      case 'ArrowUp': moveTo(activeIndex - 1); break;
      case 'Home': moveTo(0); break;
      case 'End': moveTo(options.length - 1); break;
      case 'Enter':
      case ' ': choose(activeIndex); break;
      case 'Escape':
        // Only the list closes. Without this, the app's own Escape handler would close the whole sheet.
        event.stopPropagation();
        close();
        break;
      case 'Tab': close({ returnFocus: false }); return; // let Tab move on as usual
      default: return;
    }
    event.preventDefault();
  });

  return { value: () => menuElement.dataset.value };
}
