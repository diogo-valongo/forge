// The Puzzle page: every puzzle Forge ships, with a search, difficulty filters and the chosen puzzle's details beside the list.
// It is drawn in the Limited page's place, like the Gauntlet page. Kept in its own folder so syncing with upstream touches as little as possible.

import { useMemo, useState } from 'preact/hooks';
import { BackButton, backStep, HeadControls, PageHeader, PhoneHead, SetupHead } from '../header';
import { isPortrait } from '../form';
import { changeUi } from '../ui';
import type { Actions } from '../actions';
import type { Model } from '../model';
import type { PuzzleRow } from '../protocol';
import { t } from '../text';
import type { TextKey } from '../text.gen';

// The difficulties the puzzle files use, easiest first, and their names
const DIFFICULTIES: [string, TextKey][] = [
  ['Common', 'lblWebPuzzleCommon'], ['Uncommon', 'lblWebPuzzleUncommon'], ['Rare', 'lblWebPuzzleRare'],
  ['Mythic', 'lblWebPuzzleMythic'], ['Special', 'lblWebPuzzleSpecial'],
];
const difficultyName = (d: string | null | undefined) => {
  const known = DIFFICULTIES.find(([id]) => id === d);
  return known ? t(known[1]) : (d ?? '');
};

// The two goals most puzzles use. Any other goal is shown in the puzzle's own words
const GOALS: Record<string, TextKey> = { win: 'lblWebPuzzleGoalWin', survive: 'lblWebPuzzleGoalSurvive' };
const goalName = (g: string) => (GOALS[g.toLowerCase()] ? t(GOALS[g.toLowerCase()]) : g);

export function PuzzlePage({ model, actions }: { model: Model; actions: Actions }) {
  const [query, setQuery] = useState('');
  const [difficulty, setDifficulty] = useState<string | null>(null);
  const [hideSolved, setHideSolved] = useState(false);
  const [chosen, setChosen] = useState<string | null>(null);
  const all = model.puzzles?.puzzles ?? null;
  const leave = () => { changeUi(u => { u.menuChoice = null; }); actions.puzzleLeave(); };
  const trail = [{ label: t('lblStart'), go: leave }, { label: t('lblWebPuzzleName') }];
  const title = t('lblWebPuzzleTitle');
  const shown = useMemo(() => {
    const words = query.trim().toLowerCase();
    return (all ?? []).filter(p => (!difficulty || p.difficulty === difficulty) && (!hideSolved || !p.solved)
      && (!words || p.name.toLowerCase().includes(words) || (p.description ?? '').toLowerCase().includes(words)));
  }, [all, query, difficulty, hideSolved]);
  const solved = all?.filter(p => p.solved).length ?? 0;
  const current = shown.find(p => p.file === chosen) ?? shown[0] ?? null;
  return (
    <div class="limited-page puzzle-page">
      {isPortrait()
        ? <PhoneHead back={backStep(trail)} title={title} />
        : (
          <PageHeader class="limited-head">
            <div class="head-right">
              <HeadControls />
              <BackButton trail={trail} />
            </div>
          </PageHeader>
        )}
      <SetupHead trail={trail} title={title} sub={t('lblWebPuzzleIntro')}
        aside={all && <span class="puzzle-progress">{t('lblWebPuzzleSolvedCount', String(solved), String(all.length))}</span>} />
      {model.error && <p class="limited-error">{model.error}</p>}
      {!all
        ? <p class="muted pools-wait">{t('lblWebPuzzleReading')}</p>
        : (
          <div class="puzzle-body">
            <div class="puzzle-tools">
              <input type="search" class="puzzle-search" placeholder={t('lblWebPuzzleSearch')} aria-label={t('lblWebPuzzleSearch')} value={query}
                onInput={e => setQuery(e.currentTarget.value)} />
              <span class="count" role="group" aria-label={t('lblDifficulty')}>
                <button aria-pressed={difficulty === null} onClick={() => setDifficulty(null)}>{t('lblWebPuzzleAll')}</button>
                {DIFFICULTIES.map(([id, key]) => <button key={id} aria-pressed={difficulty === id} onClick={() => setDifficulty(id)}>{t(key)}</button>)}
              </span>
              <label class="puzzle-hide"><input type="checkbox" checked={hideSolved} onChange={e => setHideSolved(e.currentTarget.checked)} />{t('lblWebPuzzleHideSolved')}</label>
            </div>
            <div class="puzzle-split">
              <ul class="puzzle-list" role="listbox" aria-label={title}>
                {shown.map(p => (
                  <li key={p.file} role="option" aria-selected={p === current}>
                    <button class={p === current ? 'puzzle-item on' : 'puzzle-item'} onClick={() => setChosen(p.file)} onDblClick={() => actions.puzzleStart(p.file)}>
                      <span class={`puzzle-tier ${(p.difficulty ?? '').toLowerCase()}`} title={difficultyName(p.difficulty)} />
                      <span class="puzzle-name">{p.name}</span>
                      {p.solved && <span class="puzzle-done" title={t('lblWebPuzzleSolved')}>✓</span>}
                    </button>
                  </li>
                ))}
                {!shown.length && <li class="muted puzzle-none">{t('lblWebPuzzleNoMatch')}</li>}
              </ul>
              {current && <Details puzzle={current} start={() => actions.puzzleStart(current.file)} />}
            </div>
          </div>
        )}
    </div>
  );
}

/** The chosen puzzle: its facts as chips, its story, and the button that starts it. */
function Details({ puzzle, start }: { puzzle: PuzzleRow; start: () => void }) {
  return (
    <section class="puzzle-details">
      <h3>{puzzle.name}</h3>
      <div class="facts">
        {puzzle.difficulty && <span class={`fact tier ${puzzle.difficulty.toLowerCase()}`}>{difficultyName(puzzle.difficulty)}</span>}
        {puzzle.goal && <span class="fact">{t('lblWebPuzzleGoal', goalName(puzzle.goal))}</span>}
        {puzzle.turns > 0 && <span class="fact">{t('lblWebPuzzleTurns', String(puzzle.turns))}</span>}
        {puzzle.opponent && <span class="fact">{t('lblWebPuzzleOpponent', puzzle.opponent)}</span>}
        {puzzle.solved && <span class="fact solved">✓ {t('lblWebPuzzleSolved')}</span>}
      </div>
      {puzzle.humanControl && <p class="puzzle-warn">{t('lblWebPuzzleHumanControl')}</p>}
      <div class="puzzle-story">{puzzle.description ?? ''}</div>
      <div class="puzzle-go">
        <button class="primary" onClick={start}>{t(puzzle.solved ? 'lblWebPuzzlePlayAgain' : 'lblWebPuzzleStart')}</button>
        <span class="muted">{t('lblWebPuzzleEnglishNote')}</span>
      </div>
    </section>
  );
}
