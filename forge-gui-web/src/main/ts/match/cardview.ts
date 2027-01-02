// The menu of a right-clicked card (Forja-Mágica). It opens on any card at any time: what the card can do comes from the host when the player may act,
// and the ways to look at the card are always there. questions.tsx draws it

import { inspectCard } from '../preview';
import { changeUi, ui } from '../ui';

/** How long the menu waits for the host's actions, so they do not push the other items down under the pointer. */
const WAIT_MS = 250;

/** Opens the menu of el's card. asked is true when the host was asked what the card can do. A card the viewer may not see has nothing to look at, so it gets no menu. */
export function openCardMenu(el: HTMLElement, e: { clientX: number; clientY: number }, asked = false): void {
  if (!el.dataset.zoom) return;
  const key = el.dataset.key ? Number(el.dataset.key) : null;
  const at = { el, key, x: e.clientX, y: e.clientY, waiting: asked };
  changeUi(u => { u.cardMenuAt = at; });
  if (asked) {
    setTimeout(() => {
      if (ui.cardMenuAt === at && at.waiting) changeUi(() => { at.waiting = false; });
    }, WAIT_MS);
  }
}

export const closeCardMenu = (): void => changeUi(u => { u.cardMenuAt = null; });

/** The card's element now. The board may have drawn the card somewhere else since the click. */
const drawn = (el: HTMLElement): HTMLElement => (el.isConnected || !el.dataset.key ? el
  : document.querySelector<HTMLElement>(`#match [data-zoom][data-key="${el.dataset.key}"]`) ?? el);

/** Pins the card open, large, in the middle of the window. */
export const enlarge = (el: HTMLElement): void => inspectCard(drawn(el));

/** Turns every card's preview to its text in the player's language, or back to the picture, and shows this card that way. */
export function turnToText(el: HTMLElement): void {
  changeUi(u => { u.cardText = !u.cardText; });
  enlarge(el);
}

/** Cards drawn outside the board's own code (the command zone, planes, a dialog's pictures) get the menu too. */
export function initCardMenu(): void {
  document.addEventListener('contextmenu', e => {
    if (e.defaultPrevented || !(e.target instanceof Element)) return;
    const el = e.target.closest<HTMLElement>('[data-zoom]');
    if (!el?.dataset.zoom || !document.querySelector('#match:not([hidden])') || !el.closest('#match, #dialog-layer')) return;
    e.preventDefault();
    openCardMenu(el, e);
  });
}
