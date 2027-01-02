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

  it("gives a right-clicked card's menu the keys while it is open, so a shortcut never plays under it", () => {
    const menuUi = { ...ui, cardMenuAt: { waiting: false } } as unknown as UiState;
    const press = (key: string) => ({ ...ESCAPE, key, code: key.toUpperCase().charCodeAt(0) });
    const idle = playing({ prompt: { priority: true, ok: { label: '', enabled: true } } });
    expect(keyCommand(ESCAPE, idle, menuUi, KEYS, {})).toBe('closeCardMenu');
    expect(keyCommand(press('c'), idle, menuUi, KEYS, {})).toBe('cardText');
    expect(keyCommand(press(' '), idle, menuUi, KEYS, {})).toBeNull();
    expect(keyCommand(press('1'), idle, menuUi, KEYS, {})).toBeNull();
    const asked = playing({ request: { kind: 'choices', max: 1, atX: 5, atY: 5, options: [{ label: 'Play land' }] } as Partial<Request> });
    expect(keyCommand(press('1'), asked, menuUi, KEYS, {})).toBe('pickCardMenu1');
    expect(keyCommand(press('2'), asked, menuUi, KEYS, {})).toBeNull();
  });

  it('closes a card pinned open on Escape before it cancels the prompt', () => {
    const prompt = { cancel: { label: '', enabled: true } } as Partial<Prompt>;
    expect(keyCommand(ESCAPE, playing({ prompt }), { ...ui, inspect: true } as UiState, KEYS, {})).toBe('closeInspect');
  });
});

describe('rebind', () => {
  it('swaps the keys of two actions so no key does two things, and refuses a reserved key', () => {
    expect(rebind(KEYS, 'ok', 'F')).toEqual({ ok: 'f', nextFace: ' ', cardText: 'c' });
    expect(rebind(KEYS, 'ok', 'Enter')).toEqual(KEYS);
  });
});
