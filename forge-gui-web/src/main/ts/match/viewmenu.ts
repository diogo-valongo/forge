// Opens a card's right-click menu. Its last part, which reads or enlarges the card, is there at any time. The part above it holds what the card can do now.
// With priority the host lists those actions, and its list is drawn in this menu's place (questions.tsx). In any other prompt the page lists them itself,
// so a right-click never picks a target or declares an attacker by surprise

import { changeUi, ui } from '../ui';
import { closeInspect, hoverCard, isViewable } from '../preview';
import { deref, game, type Model } from '../model';
import type { CardView } from '../protocol';
import { t } from '../text';
import { choosingAttackers, declaringBlocks } from './combatdrag';

/** One action in the upper part of the menu. */
export interface MenuAction { label: string; run: () => void }

/** An open card menu. at is the element the card's preview is opened from. */
export interface CardMenuAt {
  at: HTMLElement;
  x: number;
  y: number;
  actions: MenuAction[];
  /** The host was asked for the card's actions. The menu stays closed for a moment, so the actions do not push its items down under the pointer. */
  waiting: boolean;
}

/** The menu whose list the host still owes, and until when it can come. */
let owed: { menu: CardMenuAt; until: number } | null = null;
const OWED_MS = 5000;

/** How long the menu waits for the host's list. A card with no actions gets no answer, so the menu then opens without them. */
const LIST_WAIT_MS = 250;

/** Opens the menu for el at the pointer. askHost sends the click whose answer is the list of the card's actions. */
export function openViewMenu(el: HTMLElement, e: MouseEvent, actions: MenuAction[] = [], askHost?: () => void, wait = false): void {
  e.preventDefault();
  // The same card was just right-clicked, and its list is on the way
  if (owed && owed.menu === ui.cardMenuAt && owed.menu.waiting && owed.menu.at === el) return;
  if (ui.inspect) closeInspect();
  // The pointer is still over the card, so its preview would stay open and cover the menu
  hoverCard(null);
  const menu: CardMenuAt = { at: el, x: e.clientX, y: e.clientY, actions, waiting: !!askHost && wait };
  // A face-down card of another player cannot be read, and may have nothing to do either
  if (askHost || actions.length || isViewable(el)) changeUi(u => { u.cardMenuAt = menu; });
  askHost?.();
  if (askHost) owed = { menu, until: performance.now() + OWED_MS };
  if (menu.waiting) {
    setTimeout(() => {
      menu.waiting = false;
      if (ui.cardMenuAt === menu) changeUi(() => {});
    }, LIST_WAIT_MS);
  }
}

/** Called for every card click sent, because its answer then belongs to that click. */
export function forgetOwedList(): void {
  owed = null;
}

/** Called when a card's list of actions arrives. Whether the player has already closed the menu it was for. */
export function listAbandoned(): boolean {
  const late = owed;
  owed = null;
  return !!late && performance.now() < late.until && ui.cardMenuAt !== late.menu;
}

/** What a right-clicked card of the table can do when the player has no priority. click answers the prompt as a left click does, and uncommit as a right-click. */
export function promptActions(model: Model, el: HTMLElement, click: () => void, uncommit: () => void): MenuAction[] {
  const card = model.objects.get(Number(el.dataset.key)) as CardView | undefined;
  if (!card || !model.prompt || model.spectating) return [];
  const mine = model.localPlayers.includes(deref(model, card.Controller)?.$key ?? NaN);
  const committed = mine && !!game(model) && ((choosingAttackers(model) && !!card.Attacking) || (declaringBlocks(model) && !!card.Blocking));
  if (committed) return [{ label: t('lblRemoveFromCombat'), run: uncommit }];
  return el.classList.contains('selectable') || el.classList.contains('playable') ? [{ label: t('lblWebCardMenuChoose'), run: click }] : [];
}
