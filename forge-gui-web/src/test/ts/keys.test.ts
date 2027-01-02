import { describe, expect, it } from 'vitest';
import { keyCommand, rebind, type KeyBindings } from '../../main/ts/keys';
import { createModel } from '../../main/ts/model';
import type { Prompt, Request } from '../../main/ts/protocol';
import type { UiState } from '../../main/ts/ui';

const KEYS: KeyBindings = { ok: ' ', nextFace: 'f', cardText: 'c' };
const ESCAPE = { key: 'Escape', code: 27, ctrl: false, shift: false, alt: false, meta: false, typing: false };

function playing(over: { request?: Partial<Request>; prompt?: Partial<Prompt> }) {
  const model = createModel();
  model.screen = 'playing';
  if (over.request) model.requests.set(1, { t: 'request', id: 1, options: [], ...over.request } as Request);
  if (over.prompt) model.prompt = over.prompt as Prompt;
  return model;
}

const ui = { openZones: new Set(), requestFolded: null } as unknown as UiState;

describe('keyCommand', () => {
  it('folds a request laid out on the board on Escape, and never declines it', () => {
    expect(keyCommand(ESCAPE, playing({ request: { kind: 'order' } }), ui, KEYS, {})).toBe('foldRequest');
  });

  it("cancels the prompt on Escape, but never fires the alpha strike button that sits in Cancel's place", () => {
    expect(keyCommand(ESCAPE, playing({ prompt: { cancel: { label: '', enabled: true } } }), ui, KEYS, {})).toBe('cancel');
    expect(keyCommand(ESCAPE, playing({ prompt: { cancel: { label: '', enabled: true, kind: 'alphaStrike' } } }), ui, KEYS, {})).toBeNull();
  });
});

describe("a card's menu", () => {
  const at = { at: null, x: 0, y: 0, actions: [], waiting: false };
  const open = (over: object) => ({ openZones: new Set(), requestFolded: null, ...over }) as unknown as UiState;

  it('closes on Escape before the prompt is cancelled', () => {
    const model = playing({ prompt: { cancel: { label: '', enabled: true } } });
    expect(keyCommand(ESCAPE, model, open({ cardMenuAt: at }), KEYS, {})).toBe('closeViewMenu');
    expect(keyCommand(ESCAPE, model, open({ inspect: true }), KEYS, {})).toBe('closeInspect');
    // A menu that waits for the host's list is not on screen yet
    expect(keyCommand(ESCAPE, model, open({ cardMenuAt: { ...at, waiting: true } }), KEYS, {})).toBe('cancel');
  });

  it("gives the keys to the host's list once it is drawn in the menu's place", () => {
    const model = playing({ request: { kind: 'choices', max: 1, atX: 5, atY: 5, options: [{ label: 'Play land' }] } as Partial<Request> });
    expect(keyCommand(ESCAPE, model, open({ cardMenuAt: at }), KEYS, {})).toBe('closeCardMenu');
    expect(keyCommand({ ...ESCAPE, key: '1', code: 49 }, model, open({ cardMenuAt: at }), KEYS, {})).toBe('pickCardMenu1');
  });
});

describe('rebind', () => {
  it('swaps the keys of two actions so no key does two things, and refuses a reserved key', () => {
    expect(rebind(KEYS, 'ok', 'F')).toEqual({ ok: 'f', nextFace: ' ', cardText: 'c' });
    expect(rebind(KEYS, 'ok', 'Enter')).toEqual(KEYS);
  });
});
