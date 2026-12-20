// The Gauntlet page, for constructed and Commander gauntlets against the computer: saved gauntlets, Forge's contests, and a new quick
// gauntlet. It is drawn in the Limited page's place and with its styles, so it adds no page of its own to index.html.
// Kept in its own folder, apart from the upstream module's files, so that syncing with upstream touches as little as possible.

import { useEffect, useState } from 'preact/hooks';
import { Shelf } from '../shelf';
import { BackButton, backStep, HeadControls, PageHeader, PhoneHead, SetupHead, WAY_NAMES } from '../header';
import { isPortrait } from '../form';
import { changeUi } from '../ui';
import type { Actions } from '../actions';
import type { Model } from '../model';
import type { DeckSummary, GauntletRow, Gauntlets } from '../protocol';
import { t } from '../text';

/** Desktop's quick gauntlet starts with three opponents and allows up to fifty. */
const FIRST_OPPONENTS = 3;
const MOST_OPPONENTS = 50;

export function Gauntlet({ model, actions }: { model: Model; actions: Actions }) {
  const [creating, setCreating] = useState(false);
  const page = model.gauntlets;
  const commander = !!page?.commander;
  const leave = (choice: 'play' | null) => { changeUi(u => { u.menuChoice = choice; }); actions.gauntletLeave(); };
  const trail = [
    { label: t('lblStart'), go: () => leave(null) },
    { label: WAY_NAMES.play, go: () => leave('play') },
    { label: t('lblGauntlet'), go: creating ? () => setCreating(false) : undefined },
    ...(creating ? [{ label: t('lblWebGauntletNew') }] : []),
  ];
  const title = creating ? t('lblWebGauntletNew') : t('lblWebGauntletTitle');
  return (
    <div class="limited-page gauntlet-page">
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
      <SetupHead trail={trail} title={title} sub={creating ? undefined : t('lblWebGauntletIntro')}
        aside={(
          <span class="count" role="group" aria-label={t('lblWebGauntletKind')}>
            <button aria-pressed={!commander} onClick={() => actions.gauntletOpen(false)}>{t('lblConstructed')}</button>
            <button aria-pressed={commander} onClick={() => actions.gauntletOpen(true)}>{t('lblCommander')}</button>
          </span>
        )} />
      {model.error && <p class="limited-error">{model.error}</p>}
      {!page
        ? <p class="muted pools-wait">{t('lblWebGauntletReading')}</p>
        : creating
          ? <QuickSetup page={page} actions={actions} error={model.error} />
          : <div class="setup gauntlet-body"><Saved page={page} actions={actions} create={() => setCreating(true)} /></div>}
    </div>
  );
}

/** A gauntlet as the shelf shows it: by its title. file is the name the server knows it by. */
type Shown = GauntletRow & { file: string };
const shown = (rows: GauntletRow[]): Shown[] => rows.map(g => ({ ...g, file: g.name, name: g.title }));

/** Saved gauntlets, then Forge's contests. */
function Saved({ page, actions, create }: { page: Gauntlets; actions: Actions; create: () => void }) {
  return (
    <>
      <Shelf rows={shown(page.saved)} cls={() => 'ev'}
        create={{ title: t('lblWebGauntletNew'), line: t('lblWebGauntletNewLine'), go: create }}
        sub={g => g.changed && <span class="sub">{g.changed}</span>}
        mid={g => <Progress g={g} />}
        foot={g => <button class="primary" onClick={() => actions.gauntletResume(g.file)}>
          {g.completed > 0 && g.completed < g.opponents ? t('lblWebGauntletContinue') : t('lblPlay')}</button>}
        remove={{ item: t('lblWebGauntletDelete'), ask: () => t('lblWebGauntletDeleteAsk'), keep: t('lblKeep'), go: g => actions.gauntletDelete(g.file) }} />
      {page.contests.length > 0 && <Contests page={page} actions={actions} />}
    </>
  );
}

function Progress({ g }: { g: GauntletRow }) {
  const next = g.rounds[g.completed];
  return (
    <>
      {g.deck && <span class="ev-line deck">{t('lblWebGauntletYourDeck', g.deck)}</span>}
      <span class="ev-line dim">{t('lblWebGauntletBeaten', g.completed, g.opponents)}</span>
      {next && <span class="ev-line dim">{t('lblWebGauntletNext', next.name)}</span>}
    </>
  );
}

/** Forge's contests. A contest without a deck of its own is played with a deck the player picks here. */
function Contests({ page, actions }: { page: Gauntlets; actions: Actions }) {
  const [deck, setDeck] = useState<string>('');
  const needsDeck = page.contests.some(c => !c.deck);
  return (
    <section class="gauntlet-contests">
      <h3 class="kicker">{t('lblWebGauntletContests')}</h3>
      {needsDeck && (
        <label class="gauntlet-field">
          <span>{t('lblWebGauntletContestDeck')}</span>
          <DeckSelect decks={page.decks} value={deck} onChange={setDeck} />
        </label>
      )}
      <Shelf rows={shown(page.contests)} cls={() => 'ev'}
        sub={() => null}
        mid={g => <Progress g={g} />}
        foot={g => <button class="primary" disabled={!g.deck && !deck} onClick={() => actions.gauntletContest(g.file, g.deck ? undefined : deck)}>
          {t('lblPlay')}</button>} />
    </section>
  );
}

/** A new quick gauntlet: the player's deck, how many opponents, and the kinds of deck they are drawn from. */
function QuickSetup({ page, actions, error }: { page: Gauntlets; actions: Actions; error: string | null }) {
  const [deck, setDeck] = useState('');
  const [opponents, setOpponents] = useState(FIRST_OPPONENTS);
  const [kinds, setKinds] = useState<string[]>(() => page.kinds.map(k => k.id));
  // Building the opponents' decks takes a moment. Until the match opens or an error comes back, a second click would build them again
  const [busy, setBusy] = useState(false);
  useEffect(() => setBusy(false), [error]);
  const toggle = (id: string) => setKinds(kinds.includes(id) ? kinds.filter(k => k !== id) : [...kinds, id]);
  const ready = !!deck && kinds.length > 0 && !busy;
  return (
    <div class="setup gauntlet-setup">
      <label class="gauntlet-field">
        <span>{t('lblWebSetupYourDeck')}</span>
        <DeckSelect decks={page.decks} value={deck} onChange={setDeck} />
      </label>
      <div class="gauntlet-field">
        <span>{t('lblWebSetupOpponents')}</span>
        <span class="stepper">
          <button class="step" disabled={opponents <= 1} aria-label={t('lblWebLimitedOneOpponentFewer')} onClick={() => setOpponents(opponents - 1)}>&minus;</button>
          <span class="n">{opponents}</span>
          <button class="step" disabled={opponents >= MOST_OPPONENTS} aria-label={t('lblWebLimitedOneOpponentMore')} onClick={() => setOpponents(opponents + 1)}>+</button>
        </span>
      </div>
      <fieldset class="gauntlet-field gauntlet-kinds">
        <legend>{t('lblWebGauntletKinds')}</legend>
        {page.kinds.map(k => (
          <label key={k.id} class="check">
            <input type="checkbox" checked={kinds.includes(k.id)} onChange={() => toggle(k.id)} /> {k.name}
          </label>
        ))}
      </fieldset>
      <div class="opp-foot">
        <span class="say">{t('lblWebGauntletQuickSay', opponents)}</span>
        <button class="primary" disabled={!ready} onClick={() => { setBusy(true); actions.gauntletQuick(deck, opponents, kinds); }}>
          {t('lblWebGauntletStart')}</button>
      </div>
    </div>
  );
}

/** The decks the player may bring, grouped by where they come from. Generated decks are left out: a gauntlet keeps the player's deck. */
function DeckSelect({ decks, value, onChange }: { decks: DeckSummary[]; value: string; onChange: (key: string) => void }) {
  const usable = decks.filter(d => !d.generated);
  const sources = [...new Set(usable.map(d => d.source))];
  return (
    <select value={value} onChange={e => onChange((e.target as HTMLSelectElement).value)}>
      <option value="" disabled>{t('lblWebGauntletPickDeck')}</option>
      {sources.map(s => (
        <optgroup key={s} label={s}>
          {usable.filter(d => d.source === s).map(d => <option key={d.key} value={d.key}>{d.name}</option>)}
        </optgroup>
      ))}
    </select>
  );
}
