import { expect, test } from 'vitest';
import { compareCosts, withTax } from '../../main/ts/match/castcost';

test('a cheaper or dearer cost is marked, and the same symbols in another order are not', () => {
  expect(compareCosts('{5}{U}{U}', '{2}{U}{U}')).toEqual({ now: '{2}{U}{U}', shift: 'down' });
  expect(compareCosts('{1}{R}', '{2}{R}')).toEqual({ now: '{2}{R}', shift: 'up' });
  expect(compareCosts('{G}{W}', '{W}{G}')).toEqual({ now: '{G}{W}', shift: '' });
  expect(compareCosts('{4}', '{0}')).toEqual({ now: '{0}', shift: 'down' });
});

test('a tax adds to the generic mana', () => {
  expect(withTax('{2}{G}', 2)).toBe('{4}{G}');
  expect(withTax('{G}', 2)).toBe('{2}{G}');
  expect(withTax('{G}', 0)).toBe('{G}');
});
