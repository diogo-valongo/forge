import { describe, expect, it } from 'vitest';
import { explain, TERMS } from '../../main/ts/match/glossary';
import { setText, t } from '../../main/ts/text';
import type { KeywordText } from '../../main/ts/protocol';
import engine from '../../../../forge-game/src/main/java/forge/game/keyword/Keyword.java?raw';
import portuguese from '../../../../forge-gui/res/languages/pt-BR.properties?raw';

const ids = (rules: string, name = 'Test Card', keywords: KeywordText[] = []) => explain(rules, [name], keywords).map(e => e.id);

describe('explain', () => {
  // Fails when an upstream sync adds a keyword the page has no explanation for
  it('explains every keyword the engine has', () => {
    const all = [...engine.matchAll(/^ {4}([A-Z_]+)\("[^"]/gm)].map(m => m[1]).filter(k => !k.startsWith('MAYFLASH'));
    expect(all.length).toBeGreaterThan(150);
    expect(all.filter(k => !TERMS.some(term => term.id === k))).toEqual([]);
  });

  it('has a name and an explanation for every term, in English and in Portuguese', () => {
    for (const { key } of TERMS) {
      expect(t(key)).toMatch(/^[^:]+: .+/);
      expect(portuguese).toMatch(new RegExp(`^${key}=[^:]+: .+`, 'm'));
    }
  });

  it('finds keywords in a keyword line, on another creature and on a token, in the order they appear', () => {
    expect(ids('Flying, first strike\nWhen this creature enters, create a 1/1 Bird creature token with vigilance. Scry 2.'))
      .toEqual(['FLYING', 'FIRST_STRIKE', 'VIGILANCE', 'SCRY']);
    expect(ids('Ward {2}\nInvestigate, then create a Treasure token.')).toEqual(['WARD', 'INVESTIGATE', 'TREASURE']);
    expect(ids('Basic landcycling {1}{G}\nSwampwalk')).toEqual(['TYPECYCLING', 'LANDWALK']);
  });

  it('takes no term from reminder text, a name or the name of a counter', () => {
    expect(ids('Blitz {R} (It gains haste and "When this creature dies, draw a card.")')).toEqual(['BLITZ']);
    expect(ids('Storm Crow gets +1/+1.', 'Storm Crow')).toEqual([]);
    expect(ids('Search your library for a card named Fear of Death. Put an echo counter on it.')).toEqual([]);
    expect(ids('Put a flying counter on target creature.')).toEqual(['FLYING']);
    expect(ids('Flash\nCounter target spell.', 'Flash')).toEqual(['FLASH']);
  });

  it('tells terms that share a word apart', () => {
    expect(ids('Partner with Toothy, Imaginary Friend')).toEqual(['PARTNER_WITH']);
    expect(ids('Manifest dread.')).toEqual(['MANIFEST_DREAD']);
    expect(ids('Destroy target planeswalker. Equipped creature gets +1/+1.')).toEqual([]);
  });

  it('adds the keywords the game gave the card, once each', () => {
    const gained = [{ title: 'Flying', reminder: '', keyword: 'FLYING' }, { title: 'Trample', reminder: '', keyword: 'TRAMPLE' }] as KeywordText[];
    expect(ids('Flying', 'Test Card', gained)).toEqual(['FLYING', 'TRAMPLE']);
  });

  it('writes symbols as the page draws them', () => {
    expect(explain('Convoke', ['x'])[0].text).toContain('{1}');
  });

  // Last, because it changes the language of the page
  it('names a keyword in Forge\'s language and as the card\'s picture has it', () => {
    const ward = /^lblWebKwWard=(.+)$/m.exec(portuguese)![1];
    setText('pt-BR', { lblWebKwWard: ward });
    expect(explain('Ward {2}', ['x'])[0]).toMatchObject({ name: 'Salvaguarda', printed: 'Ward' });
  });
});
