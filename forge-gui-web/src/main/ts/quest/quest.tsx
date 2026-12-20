// The Quest page: the current quest's standing, the saved quests, and the form that starts a new one.
// It is drawn in the Limited page's place, like the Gauntlet and Puzzle pages. Kept in its own folder so syncing with upstream touches as little as possible.

import { useEffect, useState } from 'preact/hooks';
import { Shelf } from '../shelf';
import { BackButton, backStep, HeadControls, PageHeader, PhoneHead, SetupHead } from '../header';
import { isPortrait } from '../form';
import { changeUi, ui } from '../ui';
import type { Actions } from '../actions';
import type { Model } from '../model';
import type { QuestPrepareOp, QuestResult, QuestRow, QuestStanding, QuestWorldChoice, Quests } from '../protocol';
import { Bazaar } from './bazaar';
import { Drafts } from './drafts';
import { Shop } from './shop';
import { Travel, Unlocked, Unlocks } from './world';
import { t } from '../text';
import type { TextKey } from '../text.gen';

const DIFFICULTIES: TextKey[] = ['lblWebQuestEasy', 'lblWebQuestMedium', 'lblWebQuestHard', 'lblWebQuestExpert'];
const difficultyName = (d: number) => (DIFFICULTIES[d] ? t(DIFFICULTIES[d]) : String(d));
/** Desktop starts a new quest in this world unless another is picked. */
const MAIN_WORLD = 'Main world';
const LONGEST_NAME = 40;
/** The life a new quest starts its duels with, as QuestAssets.getLife works it out. */
const startingLife = (fantasy: boolean, commander: boolean) => (fantasy ? 15 : 20) + (commander ? 20 : 0);

export function QuestPage({ model, actions }: { model: Model; actions: Actions }) {
  const [creating, setCreating] = useState(false);
  const page = model.quests;
  // The answer to a new quest says it was made, and the form closes
  useEffect(() => { if (page?.made) setCreating(false); }, [page]);
  const leave = () => { changeUi(u => { u.menuChoice = null; u.questDrafts = false; }); actions.questLeave(); };
  // The tournaments stay open across the draft and the matches, which take this page down. So the choice is kept outside it
  const inDrafts = ui.questDrafts && !!page?.current;
  const openDrafts = () => { changeUi(u => { u.questDrafts = true; }); actions.questDrafts(); };
  useEffect(() => { if (ui.questDrafts && !model.questDrafts) actions.questDrafts(); }, []);
  // The shop or the bazaar is shown once the server has answered this visit. before is what an earlier visit left in the model
  const [visit, setVisit] = useState<{ place: 'shop' | 'bazaar'; before: unknown } | null>(null);
  const shop = visit?.place === 'shop' && page?.current && model.questShop !== visit.before ? model.questShop : null;
  const bazaar = visit?.place === 'bazaar' && page?.current && model.questBazaar !== visit.before ? model.questBazaar : null;
  const openShop = () => { setVisit({ place: 'shop', before: model.questShop }); actions.questShop(); };
  const openBazaar = () => { setVisit({ place: 'bazaar', before: model.questBazaar }); actions.questBazaar(); };
  // The quest's credits, cards and decks have changed with the trades, so the page is read again
  const comeBack = () => { setVisit(null); changeUi(u => { u.questDrafts = false; }); actions.questOpen(); };
  const place = inDrafts ? t('lblWebQuestDraftTitle') : visit ? t(visit.place === 'shop' ? 'lblWebQuestShop' : 'lblWebQuestBazaar') : null;
  const trail = [
    { label: t('lblStart'), go: leave },
    { label: t('lblWebQuestName'), go: creating ? () => setCreating(false) : visit || inDrafts ? comeBack : undefined },
    ...(creating ? [{ label: t('lblWebQuestNew') }] : place ? [{ label: place }] : []),
  ];
  const title = creating ? t('lblWebQuestNew') : place ?? t('lblWebQuestTitle');
  const sub = creating ? undefined : inDrafts ? t('lblWebQuestDraftLine')
    : visit ? t(visit.place === 'shop' ? 'lblWebQuestShopLine' : 'lblWebQuestBazaarLine') : t('lblWebQuestIntro');
  return (
    <div class="limited-page quest-page">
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
      <SetupHead trail={trail} title={title} sub={sub} />
      {model.error && <p class="limited-error">{model.error}</p>}
      {!page
        ? <p class="muted pools-wait">{t('lblWebQuestReading')}</p>
        : creating
          ? <NewQuest page={page} actions={actions} error={model.error} />
          : inDrafts
            ? (model.questDrafts ? <Drafts drafts={model.questDrafts} actions={actions} error={model.error} /> : <p class="muted pools-wait">{t('lblWebQuestDraftReading')}</p>)
            : visit?.place === 'shop'
            ? (shop ? <Shop shop={shop} catalog={model.questCatalog} actions={actions} error={model.error} /> : <p class="muted pools-wait">{t('lblWebQuestShopReading')}</p>)
            : visit
              ? (bazaar ? <Bazaar bazaar={bazaar} actions={actions} error={model.error} /> : <p class="muted pools-wait">{t('lblWebQuestBazaarReading')}</p>)
              : (
                <div class="setup quest-body">
                  {page.result && <Result result={page.result} actions={actions} />}
                  {page.unlocked && <Unlocked unlocked={page.unlocked} />}
                  <Standing quest={page.current} worlds={page.worlds} actions={actions} openShop={openShop} openBazaar={openBazaar} openDrafts={openDrafts} />
                  <h3 class="kicker">{t('lblWebQuestSaved')}</h3>
                  <Shelf rows={page.saved} cls={q => (q.name === page.current?.name ? 'ev quest-current' : 'ev')}
                    create={{ title: t('lblWebQuestNew'), line: t('lblWebQuestNewLine'), go: () => setCreating(true) }}
                    sub={q => <span class="sub">{kindLine(q)}</span>}
                    mid={q => (
                      <>
                        <span class="ev-line dim">{t('lblWebQuestRecord', q.wins, q.losses)}</span>
                        <span class="ev-line dim">{t('lblWebQuestCreditsLine', q.credits)}</span>
                        {q.world && <span class="ev-line dim">{q.world}</span>}
                      </>
                    )}
                    foot={q => (q.name === page.current?.name
                      ? <span class="quest-is-current">✓ {t('lblWebQuestIsCurrent')}</span>
                      : <button class="primary" onClick={() => actions.questLoad(q.name)}>{t('lblWebQuestOpen')}</button>)}
                    remove={{ item: t('lblWebQuestDelete'), ask: () => t('lblWebQuestDeleteAsk'), keep: t('lblKeep'), go: q => actions.questDelete(q.name) }} />
                </div>
              )}
    </div>
  );
}

/** A quest's mode, rules and difficulty in one line. */
function kindLine(q: QuestRow | QuestStanding): string {
  return [t(q.fantasy ? 'lblFantasy' : 'lblClassic'), q.commander ? t('lblCommander') : null, difficultyName(q.difficulty)].filter(Boolean).join(' · ');
}

/** The current quest as a row of figures. With no quest open, it says how to open one. */
function Standing({ quest, worlds, actions, openShop, openBazaar, openDrafts }: {
  quest?: QuestStanding | null; worlds: QuestWorldChoice[]; actions: Actions; openShop: () => void; openBazaar: () => void; openDrafts: () => void;
}) {
  if (!quest) {
    return <section class="quest-standing none"><b>{t('lblWebQuestNone')}</b><span class="muted">{t('lblWebQuestNoneLine')}</span></section>;
  }
  const stats: [string, string | number][] = [
    [t('lblCredits'), quest.credits], [t('lblLife'), quest.life], [t('lblWebQuestLevel'), quest.level], [t('lblWins'), quest.wins],
    [t('lblLosses'), quest.losses], [t('lblWebQuestStreak'), `${quest.streak} (${quest.bestStreak})`], [t('lblWebQuestCards'), quest.cards],
    [t('lblWebQuestDecks'), quest.decks.length],
  ];
  return (
    <section class="quest-standing">
      <header>
        <span class="quest-kicker">{t('lblWebQuestCurrent')}</span>
        <h3>{quest.name}</h3>
        <div class="facts">
          <span class="fact">{kindLine(quest)}</span>
          {quest.world && <span class="fact">{quest.world}</span>}
          {quest.format && quest.format !== quest.world && <span class="fact">{quest.format}</span>}
        </div>
      </header>
      <dl class="quest-stats">
        {stats.map(([name, value]) => <div key={name}><dt>{name}</dt><dd>{value}</dd></div>)}
      </dl>
      <Decks quest={quest} actions={actions} />
      {quest.prep && <Prep quest={quest} actions={actions} />}
      <Duels quest={quest} actions={actions} />
      <Challenges quest={quest} actions={actions} />
      <div class="quest-decks quest-shop-door">
        <h4>{t('lblWebQuestShop')}</h4>
        <div class="quest-deck-new">
          <span class="muted">{t('lblWebQuestShopLine')}</span>
          <button class="primary" onClick={openShop}>{t('lblWebQuestShopOpen')}</button>
        </div>
      </div>
      {quest.prep && (
        <div class="quest-decks quest-shop-door">
          <h4>{t('lblWebQuestBazaar')}</h4>
          <div class="quest-deck-new">
            <span class="muted">{t('lblWebQuestBazaarLine')}</span>
            <button class="primary" onClick={openBazaar}>{t('lblWebQuestBazaarOpen')}</button>
          </div>
        </div>
      )}
      <div class="quest-decks quest-shop-door">
        <h4>{t('lblWebQuestDraftTitle')}</h4>
        <div class="quest-deck-new">
          <span class="muted">{t('lblWebQuestDraftLine')}</span>
          <button class="primary" onClick={openDrafts}>{t('lblWebQuestDraftOpen')}</button>
        </div>
      </div>
      <Unlocks quest={quest} actions={actions} />
      <Travel quest={quest} worlds={worlds} actions={actions} />
    </section>
  );
}

const DUEL_LEVELS: Record<string, TextKey> = { EASY: 'lblWebQuestEasy', MEDIUM: 'lblWebQuestMedium', HARD: 'lblWebQuestHard', EXPERT: 'lblWebQuestExpert' };

/** The opponents the quest offers now. A duel needs a deck that can be played. */
function Duels({ quest, actions }: { quest: QuestStanding; actions: Actions }) {
  const used = quest.decks.find(d => d.name === quest.deck);
  const blocked = !used ? t('lblWebQuestDuelNoDeck') : used.problem ? t('lblWebQuestDuelBadDeck', used.name, used.problem) : null;
  // The match takes a moment to open. Until the page changes, a second click would ask for a second duel
  const [starting, setStarting] = useState<number | null>(null);
  useEffect(() => setStarting(null), [quest]);
  return (
    <div class="quest-decks quest-duels">
      <h4>{t('lblWebQuestDuelsTitle')} <span class="muted">{t('lblWebQuestDuelsLength', quest.matchLength)}</span></h4>
      {blocked && <p class="quest-deck-no">{blocked}</p>}
      <ul>
        {quest.duels.map((d, i) => (
          <li key={`${i}-${d.title}`}>
            <span class="quest-deck-text">
              <b>{d.random ? t('lblWebQuestDuelRandom') : d.title}</b>
              {!d.random && <span class={`quest-level ${d.difficulty.toLowerCase()}`}>{DUEL_LEVELS[d.difficulty] ? t(DUEL_LEVELS[d.difficulty]) : d.difficulty}</span>}
              {d.random ? <span class="muted quest-duel-about">{t('lblWebQuestDuelRandomLine')}</span>
                : d.description && <span class="muted quest-duel-about">{d.description}</span>}
            </span>
            <span class="quest-deck-acts">
              <button class="primary" disabled={!!blocked || starting !== null} onClick={() => { setStarting(i); actions.questDuel(i); }}>
                {t(starting === i ? 'lblWebQuestDuelStarting' : 'lblWebQuestDuelPlay')}
              </button>
            </span>
          </li>
        ))}
      </ul>
    </div>
  );
}

/** What a Fantasy quest takes into its next match: the plant, a pet and the match length its charms allow. */
function Prep({ quest, actions }: { quest: QuestStanding; actions: Actions }) {
  const prep = quest.prep!;
  const set = (op: QuestPrepareOp, value?: string) => actions.questPrepare(op, value);
  const nothing = prep.plant == null && prep.pets.length === 0 && prep.matchLengths.length < 2;
  return (
    <div class="quest-decks quest-prep">
      <h4>{t('lblWebQuestPrepTitle')} <span class="muted">{t('lblWebQuestPrepAbout')}</span></h4>
      {nothing
        ? <p class="muted">{t('lblWebQuestPrepNothing')}</p>
        : (
          <div class="quest-prep-row">
            {prep.plant != null && (
              <label class="quest-prep-check">
                <input type="checkbox" checked={prep.plant} onChange={e => set('plant', String(e.currentTarget.checked))} />{t('lblWebQuestPrepPlant')}
              </label>
            )}
            {prep.pets.length > 0 && (
              <label class="quest-prep-field">
                <span>{t('lblWebQuestPrepPet')}</span>
                <select value={prep.pet ?? ''} onChange={e => set('pet', e.currentTarget.value || undefined)}>
                  <option value="">{t('lblWebQuestPrepNoPet')}</option>
                  {prep.pets.map(p => <option key={p} value={p}>{p}</option>)}
                </select>
              </label>
            )}
            {prep.matchLengths.length > 1 && (
              <span class="quest-prep-field">
                <span>{t('lblWebQuestPrepMatch')}</span>
                <span class="count" role="group" aria-label={t('lblWebQuestPrepMatch')}>
                  {prep.matchLengths.map(n => (
                    <button type="button" key={n} aria-pressed={quest.matchLength === n} onClick={() => set('matchLength', String(n))}>{t('lblWebQuestPrepBestOf', n)}</button>
                  ))}
                </span>
              </span>
            )}
          </div>
        )}
    </div>
  );
}

/** The challenges the quest offers now: duels under their own rules, for a bounty. Wins unlock them one at a time. */
function Challenges({ quest, actions }: { quest: QuestStanding; actions: Actions }) {
  const used = quest.decks.find(d => d.name === quest.deck);
  const noDeck = !used ? t('lblWebQuestDuelNoDeck') : used.problem ? t('lblWebQuestDuelBadDeck', used.name, used.problem) : null;
  const [starting, setStarting] = useState<number | null>(null);
  useEffect(() => setStarting(null), [quest]);
  const zeppelin = quest.prep?.zeppelin ?? 0;
  const next = quest.challengeIn === 1 ? t('lblWebQuestChallengesNext1') : quest.challengeIn > 1 ? t('lblWebQuestChallengesNextN', quest.challengeIn) : null;
  return (
    <div class="quest-decks quest-duels quest-challenges">
      <h4>{t('lblWebQuestChallengesTitle')} <span class="muted">{t('lblWebQuestChallengesAbout')}</span></h4>
      {quest.challenges.length === 0 && <p class="muted">{next ?? t('lblWebQuestChallengesNone')}</p>}
      {zeppelin > 0 && (
        <div class="quest-deck-new">
          <button disabled={zeppelin !== 1} title={t('lblWebQuestZeppelinLine')} onClick={() => actions.questPrepare('zeppelin')}>{t('lblWebQuestZeppelin')}</button>
          <span class="muted">{t(zeppelin === 1 ? 'lblWebQuestZeppelinLine' : 'lblWebQuestZeppelinUsed')}</span>
        </div>
      )}
      <ul>
        {quest.challenges.map((c, i) => {
          // A challenge that hands out its deck needs none of the quest's
          const blocked = c.ownDeck ? noDeck : null;
          return (
            <li key={`${i}-${c.title}`}>
              <span class="quest-deck-text">
                <b>{c.title}</b>
                <span class={`quest-level ${c.difficulty.toLowerCase()}`}>{DUEL_LEVELS[c.difficulty] ? t(DUEL_LEVELS[c.difficulty]) : c.difficulty}</span>
                {c.description && <span class="muted quest-duel-about">{c.description}</span>}
                <span class="quest-challenge-facts">
                  <span class="fact prize">{c.cards > 0 ? t('lblWebQuestChallengeRewardCards', c.reward, c.cards) : t('lblWebQuestChallengeReward', c.reward)}</span>
                  <span class="fact">{t('lblWebQuestChallengeOpponentLife', c.opponentLife)}</span>
                  {c.life != null && <span class="fact">{t('lblWebQuestChallengeLife', c.life)}</span>}
                  {!c.ownDeck && <span class="fact">{t('lblWebQuestChallengeFixedDeck')}</span>}
                  <span class="fact">{t(c.persistent ? 'lblWebQuestChallengePersistent' : c.repeatable ? 'lblWebQuestChallengeRepeat' : 'lblWebQuestChallengeOnce')}</span>
                </span>
                {blocked && <span class="quest-deck-no quest-duel-about">{blocked}</span>}
              </span>
              <span class="quest-deck-acts">
                <button class="primary" disabled={!!blocked || starting !== null} onClick={() => { setStarting(i); actions.questChallenge(i); }}>
                  {t(starting === i ? 'lblWebQuestDuelStarting' : 'lblWebQuestChallengePlay')}
                </button>
              </span>
            </li>
          );
        })}
      </ul>
    </div>
  );
}

/** How the last duel ended and what it paid. It stays until it is closed or another duel starts. */
function Result({ result, actions }: { result: QuestResult; actions: Actions }) {
  const [closed, setClosed] = useState(false);
  if (closed) return null;
  const title = result.left ? t('lblWebQuestResultLeft', result.opponent) : t(result.won ? 'lblWebQuestResultWon' : 'lblWebQuestResultLost', result.opponent);
  return (
    <section class={`quest-result ${result.won ? 'won' : 'lost'}`}>
      <header>
        <h3>{title}</h3>
        <button onClick={() => { setClosed(true); actions.questResultSeen(); }}>{t('lblOK')}</button>
      </header>
      {result.rewards.map((r, i) => (
        <div class="quest-reward" key={i}>
          {r.title && <b>{r.title}</b>}
          {r.message && <p>{r.message}</p>}
          {r.cards.length > 0 && <p class="quest-reward-cards">{r.cards.map((c, n) => <span key={n} class="fact">{c}</span>)}</p>}
        </div>
      ))}
    </section>
  );
}

/** The current quest's decks: which one its duels use, and the way into the deck editor. */
function Decks({ quest, actions }: { quest: QuestStanding; actions: Actions }) {
  const [name, setName] = useState('');
  const [removing, setRemoving] = useState<string | null>(null);
  // The deck being renamed, and the name typed for it
  const [renaming, setRenaming] = useState<{ deck: string; to: string } | null>(null);
  const newName = renaming?.to.trim() ?? '';
  const nameTaken = !!renaming && quest.decks.some(d => d.name !== renaming.deck && d.name.toLowerCase() === newName.toLowerCase());
  const rename = () => {
    if (!renaming || !newName || nameTaken) return;
    if (newName !== renaming.deck) actions.questDeckRename(renaming.deck, newName);
    setRenaming(null);
  };
  const wanted = name.trim();
  const taken = quest.decks.some(d => d.name.toLowerCase() === wanted.toLowerCase());
  const create = () => { actions.questDeck('create', wanted); setName(''); };
  return (
    <div class="quest-decks">
      <h4>{t('lblWebQuestDecksTitle')}</h4>
      {quest.decks.length === 0 && <p class="muted">{t('lblWebQuestDecksNone')}</p>}
      <ul>
        {quest.decks.map(d => (
          <li key={d.name} class={d.name === quest.deck ? 'used' : undefined}>
            <span class="quest-deck-text">
              <b>{d.name}</b>
              <span class="muted">{t('lblWebQuestDeckCards', d.cards)}</span>
              {d.problem ? <span class="quest-deck-no">{d.problem}</span> : <span class="quest-deck-yes">{t('lblWebQuestDeckReady')}</span>}
            </span>
            {renaming?.deck === d.name
              ? (
                <form class="quest-deck-acts" onSubmit={e => { e.preventDefault(); rename(); }}>
                  {nameTaken && <span class="quest-deck-no">{t('lblWebQuestDeckTaken', newName)}</span>}
                  <input class="quest-name" value={renaming.to} maxLength={LONGEST_NAME} autocomplete="off" aria-label={t('lblWebQuestDeckRename', d.name)}
                    ref={el => { if (el && document.activeElement !== el && !el.dataset.shown) { el.dataset.shown = '1'; el.focus(); el.select(); } }}
                    onInput={e => setRenaming({ deck: d.name, to: e.currentTarget.value })}
                    onKeyDown={e => { if (e.key === 'Escape') setRenaming(null); }} />
                  <button type="submit" class="primary" disabled={!newName || nameTaken}>{t('lblSave')}</button>
                  <button type="button" onClick={() => setRenaming(null)}>{t('lblCancel')}</button>
                </form>
              )
              : removing === d.name
              ? (
                <span class="quest-deck-acts">
                  <span class="muted">{t('lblWebQuestDeckDeleteAsk')}</span>
                  <button class="danger" onClick={() => { setRemoving(null); actions.questDeck('delete', d.name); }}>{t('lblDelete')}</button>
                  <button onClick={() => setRemoving(null)}>{t('lblKeep')}</button>
                </span>
              )
              : (
                <span class="quest-deck-acts">
                  {d.name === quest.deck
                    ? <span class="quest-is-current">✓ {t('lblWebQuestDeckUsed')}</span>
                    : <button onClick={() => actions.questDeck('use', d.name)}>{t('lblWebQuestDeckUse')}</button>}
                  <button class="primary" onClick={() => actions.questDeck('open', d.name)}>{t('lblEdit')}</button>
                  <button aria-label={t('lblWebQuestDeckRename', d.name)} title={t('lblWebQuestDeckRename', d.name)} onClick={() => setRenaming({ deck: d.name, to: d.name })}>✎</button>
                  <button aria-label={t('lblWebQuestDeckDelete', d.name)} title={t('lblWebQuestDeckDelete', d.name)} onClick={() => setRemoving(d.name)}>✕</button>
                </span>
              )}
          </li>
        ))}
      </ul>
      <form class="quest-deck-new" onSubmit={e => { e.preventDefault(); if (wanted && !taken) create(); }}>
        <input class="quest-name" value={name} maxLength={LONGEST_NAME} autocomplete="off" placeholder={t('lblWebQuestDeckNewName')}
          aria-label={t('lblWebQuestDeckNewName')} onInput={e => setName(e.currentTarget.value)} />
        <button type="submit" disabled={!wanted || taken}>{t('lblWebQuestDeckNew')}</button>
        {taken && <span class="quest-deck-no">{t('lblWebQuestDeckTaken', wanted)}</span>}
      </form>
    </div>
  );
}

/** The new quest form. It offers desktop's main choices, and the rest take desktop's defaults. */
function NewQuest({ page, actions, error }: { page: Quests; actions: Actions; error: string | null }) {
  const [name, setName] = useState('');
  const [difficulty, setDifficulty] = useState(0);
  const [fantasy, setFantasy] = useState(false);
  const [commander, setCommander] = useState(false);
  const [world, setWorld] = useState(() => (page.worlds.some(w => w.name === MAIN_WORLD) ? MAIN_WORLD : ''));
  const [pool, setPool] = useState<'complete' | 'format' | 'precon'>('complete');
  const [format, setFormat] = useState(page.formats[0] ?? '');
  const [precon, setPrecon] = useState(page.precons[0] ?? '');
  const [duplicates, setDuplicates] = useState(false);
  // Dealing the starting cards takes a moment. Until the answer or an error comes back, a second click would start a second quest
  const [busy, setBusy] = useState(false);
  useEffect(() => setBusy(false), [error, page]);
  const worldCards = !!page.worlds.find(w => w.name === world)?.ownCards;
  const taken = page.saved.some(q => q.name.toLowerCase() === name.trim().toLowerCase());
  const ready = !!name.trim() && !taken && !busy && (worldCards || pool === 'complete' || (pool === 'format' ? !!format : !!precon));
  const start = () => {
    setBusy(true);
    actions.questNew({ name: name.trim(), difficulty, fantasy, commander, pool, format: pool === 'format' ? format : undefined,
      precon: pool === 'precon' ? precon : undefined, world: world || undefined, duplicates });
  };
  return (
    <form class="setup gauntlet-setup quest-setup" onSubmit={e => { e.preventDefault(); if (ready) start(); }}>
      <label class="gauntlet-field">
        <span>{t('lblWebQuestFieldName')}</span>
        <input class="quest-name" value={name} maxLength={LONGEST_NAME} autocomplete="off" onInput={e => setName(e.currentTarget.value)} />
      </label>
      {taken && <p class="limited-error">{t('lblQuestExists')}</p>}
      <div class="gauntlet-field">
        <span>{t('lblWebQuestDifficulty')}</span>
        <span class="count" role="group" aria-label={t('lblWebQuestDifficulty')}>
          {DIFFICULTIES.map((key, i) => <button type="button" key={key} aria-pressed={difficulty === i} onClick={() => setDifficulty(i)}>{t(key)}</button>)}
        </span>
      </div>
      <div class="gauntlet-field">
        <span>{t('lblWebQuestMode')}</span>
        <div class="quest-choice">
          <span class="count" role="group" aria-label={t('lblWebQuestMode')}>
            <button type="button" aria-pressed={!fantasy} onClick={() => setFantasy(false)}>{t('lblClassic')}</button>
            <button type="button" aria-pressed={fantasy} onClick={() => setFantasy(true)}>{t('lblFantasy')}</button>
          </span>
          <span class="muted">{t(fantasy ? 'lblWebQuestFantasyLine' : 'lblWebQuestClassicLine', startingLife(fantasy, commander))}</span>
        </div>
      </div>
      <div class="gauntlet-field">
        <span>{t('lblWebQuestRules')}</span>
        <span class="count" role="group" aria-label={t('lblWebQuestRules')}>
          <button type="button" aria-pressed={!commander} onClick={() => setCommander(false)}>{t('lblConstructed')}</button>
          <button type="button" aria-pressed={commander} onClick={() => setCommander(true)}>{t('lblCommander')}</button>
        </span>
      </div>
      <label class="gauntlet-field">
        <span>{t('lblWebQuestWorld')}</span>
        <select value={world} onChange={e => setWorld(e.currentTarget.value)}>
          {page.worlds.map(w => <option key={w.name} value={w.name}>{w.name}</option>)}
        </select>
      </label>
      <div class="gauntlet-field">
        <span>{t('lblWebQuestPool')}</span>
        {worldCards
          ? <span class="muted">{t('lblWebQuestWorldCards')}</span>
          : (
            <div class="quest-choice">
              <span class="count" role="group" aria-label={t('lblWebQuestPool')}>
                <button type="button" aria-pressed={pool === 'complete'} onClick={() => setPool('complete')}>{t('lblWebQuestPoolComplete')}</button>
                <button type="button" aria-pressed={pool === 'format'} onClick={() => setPool('format')}>{t('lblWebQuestPoolFormat')}</button>
                <button type="button" aria-pressed={pool === 'precon'} onClick={() => setPool('precon')}>{t('lblWebQuestPoolPrecon')}</button>
              </span>
              {pool === 'format' && (
                <select aria-label={t('lblWebQuestPoolFormat')} value={format} onChange={e => setFormat(e.currentTarget.value)}>
                  {page.formats.map(f => <option key={f} value={f}>{f}</option>)}
                </select>
              )}
              {pool === 'precon' && (
                <select aria-label={t('lblWebQuestPoolPrecon')} value={precon} onChange={e => setPrecon(e.currentTarget.value)}>
                  {page.precons.map(p => <option key={p} value={p}>{p}</option>)}
                </select>
              )}
              {pool === 'complete' && <span class="muted">{t('lblWebQuestPoolCompleteLine')}</span>}
            </div>
          )}
      </div>
      {!worldCards && pool !== 'precon' && (
        <label class="quest-check"><input type="checkbox" checked={duplicates} onChange={e => setDuplicates(e.currentTarget.checked)} />{t('lblWebQuestDuplicates')}</label>
      )}
      <div class="opp-foot">
        <button type="submit" class="primary" disabled={!ready}>{t(busy ? 'lblWebQuestStarting' : 'lblWebQuestStart')}</button>
      </div>
    </form>
  );
}
