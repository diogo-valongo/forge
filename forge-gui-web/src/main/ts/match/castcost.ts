// What a card costs to cast now, beside the cost printed on it (Forja-Mágica)

import { commanderTax, deref, type Model } from '../model';
import type { CardView, PlayerView } from '../protocol';
import { manaValue } from './gamerules';

export interface CastCost {
  /** The cost to pay now. It is the printed cost when nothing changes it. */
  now: string;
  /** Whether that is less ('down') or more ('up') than the printed cost, or neither (''). */
  shift: '' | 'down' | 'up';
}

/** Adds generic mana to a mana cost, as a tax does. {2}{G} with 2 more is {4}{G}. */
export function withTax(cost: string, tax: number): string {
  if (!tax) return cost;
  const generic = /^\{(\d+)\}/.exec(cost);
  return generic ? `{${Number(generic[1]) + tax}}${cost.slice(generic[0].length)}` : `{${tax}}${cost}`;
}

const symbols = (cost: string): string => (cost.match(/\{[^}]*\}/g) ?? []).sort().join('');

/** Compares the cost the game worked out with the printed one. The game may list the same symbols in another order, which is no change. */
export function compareCosts(printed: string, now: string): CastCost {
  if (symbols(printed) === symbols(now)) return { now: printed, shift: '' };
  const less = manaValue(now) - manaValue(printed);
  return { now, shift: less < 0 ? 'down' : less > 0 ? 'up' : '' };
}

/** The game works the cost out for cards in a hand and the command zone. It already includes the commander tax. */
export function castCost(model: Model, card: CardView, printed: string): CastCost {
  if (card.CastCost && (card.Zone === 'Hand' || card.Zone === 'Command')) return compareCosts(printed, card.CastCost);
  const tax = card.Zone === 'Command' ? commanderTax(deref(model, card.Owner) as PlayerView | undefined, card) : 0;
  return compareCosts(printed, withTax(printed, tax));
}
