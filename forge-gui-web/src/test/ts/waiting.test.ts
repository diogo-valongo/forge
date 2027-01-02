import { expect, test } from 'vitest';
import { createModel, type Model } from '../../main/ts/model';
import { otherWaitedOn, waitsOnMe } from '../../main/ts/match/phasebar';
import type { Prompt } from '../../main/ts/protocol';

const ME = 1;
const ANA = 2;
const BETO = 3;
const GAME = 9;

/** A table where the named player had priority last. */
function table(turn: number, priority: number, others = [ANA]): Model {
  const model = createModel();
  const keys = [ME, ...others];
  for (const key of keys) model.objects.set(key, { $key: key, $type: 'PlayerView', HasPriority: key === priority } as never);
  model.objects.set(GAME, { $key: GAME, Players: keys.map(ref => ({ ref })), PlayerTurn: { ref: turn } } as never);
  model.root = GAME;
  model.localPlayers = [ME];
  return model;
}

const prompt = (enabled: boolean): Prompt => ({ priority: false, ok: { enabled }, cancel: { enabled: false }, selectable: [], selectablePlayers: [], selectableStack: [] }) as unknown as Prompt;

test('while the opponent declares blockers on your turn, the game waits on them, though you had priority last', () => {
  const model = table(ME, ME);
  model.prompt = prompt(false);
  expect(waitsOnMe(model)).toBe(false);
  expect(otherWaitedOn(model)?.$key).toBe(ANA);
});

test('the game waits on you when your prompt can be answered', () => {
  const model = table(ANA, ANA);
  model.prompt = prompt(true);
  expect(waitsOnMe(model)).toBe(true);
});

test('with more players, it is the one who has priority, then the one whose turn it is, and nobody when neither is another player', () => {
  expect(otherWaitedOn(table(ANA, BETO, [ANA, BETO]))?.$key).toBe(BETO);
  expect(otherWaitedOn(table(ANA, ME, [ANA, BETO]))?.$key).toBe(ANA);
  expect(otherWaitedOn(table(ME, ME, [ANA, BETO]))).toBeUndefined();
});
