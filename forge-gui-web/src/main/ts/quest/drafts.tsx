// The current quest's draft tournaments: the ones on offer, the drafted deck, the bracket and the prizes.
// The server runs desktop's logic (QuestEventDraft) and answers every step with the whole state. The draft itself is picked on the draft screen.

import { useEffect, useState } from 'preact/hooks';
import { avatarUrl } from '../avatarsleeves';
import type { Actions } from '../actions';
import type { QuestBracketSlot, QuestDraftPrizes, QuestDrafts, QuestTournament } from '../protocol';
import { t } from '../text';
import type { TextKey } from '../text.gen';

const PLACES: TextKey[] = ['lblWebQuestDraftPlace1', 'lblWebQuestDraftPlace2', 'lblWebQuestDraftPlace3', 'lblWebQuestDraftPlace4'];
const placeName = (place: number) => (PLACES[place - 1] ? t(PLACES[place - 1]) : String(place));

export function Drafts({ drafts, actions, error }: { drafts: QuestDrafts; actions: Actions; error: string | null }) {
  // Until the answer comes, what the page shows may be out of date, so the buttons wait
  const [busy, setBusy] = useState(false);
  useEffect(() => setBusy(false), [drafts, error]);
  const act = (go: () => void) => { setBusy(true); go(); };
  return (
    <div class="setup quest-body quest-shop quest-drafts">
      <div class="quest-shop-top">
        <span class="quest-draft-finishes">
          {drafts.finishes.map((n, i) => <span class="fact" key={i}>{t('lblWebQuestDraftFinishes', placeName(i + 1), n)}</span>)}
        </span>
        <b class="quest-shop-credits">{t('lblWebQuestShopCredits', drafts.credits)}</b>
      </div>
      {drafts.prizes && <Prizes prizes={drafts.prizes} />}
      {drafts.mode === 'none' && <p class="muted">{t('lblWebQuestDraftNone')}</p>}
      {drafts.mode === 'select' && <Offers drafts={drafts} busy={busy} act={act} actions={actions} />}
      {(drafts.mode === 'select' || drafts.mode === 'none') && <Token drafts={drafts} busy={busy} act={act} actions={actions} />}
      {drafts.current && <Tournament now={drafts.current} busy={busy} act={act} actions={actions} />}
    </div>
  );
}

type Act = (go: () => void) => void;

/** The tournaments the quest can enter now. */
function Offers({ drafts, busy, act, actions }: { drafts: QuestDrafts; busy: boolean; act: Act; actions: Actions }) {
  const [asking, setAsking] = useState<number | null>(null);
  useEffect(() => setAsking(null), [drafts]);
  return (
    <>
      <p class="muted quest-draft-about">{t('lblWebQuestDraftAbout')}</p>
      <div class="quest-decks">
        <h4>{t('lblWebQuestDraftOffers')}</h4>
        <ul>
          {drafts.events.map((e, i) => {
            const short = e.fee - drafts.credits;
            return (
              <li key={`${i}-${e.title}`}>
                <span class="quest-deck-text">
                  <b>{e.title}</b>
                  <span class="quest-challenge-facts">
                    {e.boosters.map((b, n) => <span class="fact" key={n}>{t('lblWebQuestDraftPack', n + 1, b)}</span>)}
                    <span class="fact prize">{t('lblWebQuestDraftFee', e.fee)}</span>
                    <span class="fact">{e.wins === 1 ? t('lblWebQuestDraftStays1') : t('lblWebQuestDraftStaysN', e.wins)}</span>
                  </span>
                  {short > 0 && <span class="quest-deck-no quest-duel-about">{t('lblWebQuestShopTooDear', short)}</span>}
                </span>
                <span class="quest-deck-acts">
                  {asking === i
                    ? (
                      <>
                        <span class="muted">{t('lblWebQuestDraftEnterAsk', e.fee)}</span>
                        <button class="primary" disabled={busy} onClick={() => act(() => actions.questDraftEnter(i, e.fee))}>{t('lblWebQuestDraftEnter')}</button>
                        <button onClick={() => setAsking(null)}>{t('lblCancel')}</button>
                      </>
                    )
                    : <button class="primary" disabled={busy || short > 0} onClick={() => setAsking(i)}>{t('lblWebQuestDraftEnter')}</button>}
                </span>
              </li>
            );
          })}
        </ul>
      </div>
    </>
  );
}

/** The draft tokens, each of which makes a tournament of a format the player chooses, also when no tournament is on offer. */
function Token({ drafts, busy, act, actions }: { drafts: QuestDrafts; busy: boolean; act: Act; actions: Actions }) {
  const [format, setFormat] = useState('');
  return (
    <div class="quest-decks quest-draft-token">
      <h4>{t('lblWebQuestDraftTokens', drafts.tokens)}</h4>
      <div class="quest-deck-new">
        <span class="muted">{t('lblWebQuestDraftTokenLine')}</span>
        {drafts.tokens > 0 && drafts.formats.length > 0 && (
          <span class="quest-travel-pick">
            <select aria-label={t('lblWebQuestDraftTokenFormat')} value={format} onChange={e => setFormat(e.currentTarget.value)}>
              <option value="">{t('lblWebQuestDraftTokenFormat')}</option>
              {drafts.formats.map(f => <option key={f} value={f}>{f}</option>)}
            </select>
            <button disabled={busy || !format} onClick={() => act(() => actions.questDraftToken(format))}>{t('lblWebQuestDraftTokenSpend')}</button>
          </span>
        )}
      </div>
    </div>
  );
}

/** The tournament the quest is in: its deck before it starts, then its bracket and the next match. */
function Tournament({ now, busy, act, actions }: { now: QuestTournament; busy: boolean; act: Act; actions: Actions }) {
  const [leaving, setLeaving] = useState(false);
  const [keep, setKeep] = useState(false);
  useEffect(() => setLeaving(false), [now]);
  const over = now.started && !now.matchesLeft;
  const line = !now.started ? t('lblWebQuestDraftDeckLine')
    : over ? t('lblWebQuestDraftOverLine', placeName(now.place))
      : now.opponent ? t('lblWebQuestDraftNextLine', now.opponent) : t('lblWebQuestDraftWaitLine');
  const warning = !now.started ? t('lblWebQuestDraftLeaveEarly') : over ? null : t('lblWebQuestDraftLeaveMid', placeName(now.place));
  return (
    <section class="quest-standing quest-tournament">
      <header>
        <span class="quest-kicker">{t(over ? 'lblWebQuestDraftFinished' : now.started ? 'lblWebQuestDraftPlaying' : 'lblWebQuestDraftPreparing')}</span>
        <h3>{now.title}</h3>
      </header>
      <p class="quest-draft-line">{line}</p>
      <div class="quest-deck-new">
        <span class="fact">{t('lblWebQuestDraftDeckCards', now.deckCards)}</span>
        {now.deckProblem && <span class="quest-deck-no">{t('lblWebSessionYourDeck', now.deckProblem)}</span>}
        <span class="quest-draft-acts">
          {!over && <button disabled={busy} onClick={() => actions.questDraftDeck()}>{t('lblWebQuestDraftEditDeck')}</button>}
          {!now.started && <button class="primary" disabled={busy || !!now.deckProblem} onClick={() => act(() => actions.questDraftBegin())}>{t('lblWebQuestDraftBegin')}</button>}
          {now.started && !over && <button class="primary" disabled={busy || !!now.deckProblem || !now.opponent} onClick={() => act(() => actions.questDraftNext())}>{t('lblWebQuestDraftNext')}</button>}
          <button class={over ? 'primary' : undefined} disabled={busy || leaving} onClick={() => setLeaving(true)}>{t(over ? 'lblWebQuestDraftCollect' : 'lblWebQuestDraftLeave')}</button>
        </span>
      </div>
      {leaving && (
        <div class={warning ? 'quest-ask' : 'quest-ask calm'} role="alert">
          <span class="quest-draft-ask-text">
            <span>{warning ?? t('lblWebQuestDraftCollectLine')}</span>
            <label class="quest-prep-check"><input type="checkbox" checked={keep} onChange={e => setKeep(e.currentTarget.checked)} />{t('lblWebQuestDraftKeep')}</label>
          </span>
          <span class="quest-deck-acts">
            <button class={warning ? undefined : 'primary'} disabled={busy} onClick={() => act(() => actions.questDraftLeave(keep))}>{t(over ? 'lblWebQuestDraftCollect' : 'lblWebQuestDraftLeave')}</button>
            <button class={warning ? 'primary' : undefined} onClick={() => setLeaving(false)}>{t(warning ? 'lblWebQuestDraftStay' : 'lblCancel')}</button>
          </span>
        </div>
      )}
      <Bracket slots={now.bracket} />
    </section>
  );
}

const ROUNDS: [TextKey, number, number][] = [['lblWebQuestDraftRound1', 0, 8], ['lblWebQuestDraftRound2', 8, 12], ['lblWebQuestDraftRound3', 12, 14]];

/** The bracket as desktop keeps it: fifteen places, where the winner of places 2n and 2n+1 moves to place 8+n. */
function Bracket({ slots }: { slots: QuestBracketSlot[] }) {
  const seat = (i: number) => {
    const s = slots[i];
    const next = slots[8 + Math.floor(i / 2)];
    // A match is decided once the place it feeds has a player
    const state = !s?.name || !next?.name ? '' : next.name === s.name && next.you === s.you ? ' won' : ' lost';
    return (
      <span class={`quest-bracket-seat${s?.you ? ' you' : ''}${state}`} key={i}>
        {s?.name ? <img src={avatarUrl(s.avatar)} alt="" /> : <span class="quest-bracket-blank" />}
        <span class="quest-bracket-name">{s?.name ?? t('lblWebQuestDraftUndecided')}</span>
      </span>
    );
  };
  const champion = slots[14];
  return (
    <div class="quest-bracket">
      {ROUNDS.map(([title, from, to]) => (
        <div class="quest-bracket-round" key={title}>
          <h4>{t(title)}</h4>
          {Array.from({ length: (to - from) / 2 }, (_, m) => <div class="quest-bracket-match" key={m}>{seat(from + m * 2)}{seat(from + m * 2 + 1)}</div>)}
        </div>
      ))}
      <div class="quest-bracket-round">
        <h4>{t('lblWebQuestDraftChampion')}</h4>
        <div class="quest-bracket-match champion">
          <span class={`quest-bracket-seat${champion?.you ? ' you' : ''}${champion?.name ? ' won' : ''}`}>
            {champion?.name ? <img src={avatarUrl(champion.avatar)} alt="" /> : <span class="quest-bracket-blank" />}
            <span class="quest-bracket-name">{champion?.name ?? t('lblWebQuestDraftUndecided')}</span>
          </span>
        </div>
      </div>
    </div>
  );
}

/** What the tournament that was just left paid. It stays until it is closed or the tournaments are read again. */
function Prizes({ prizes }: { prizes: QuestDraftPrizes }) {
  const [closed, setClosed] = useState(false);
  useEffect(() => setClosed(false), [prizes]);
  if (closed) return null;
  return (
    <section class={`quest-result ${prizes.place === 1 ? 'won' : ''}`}>
      <header>
        <h3>{prizes.place > 0 ? t('lblWebQuestDraftEnded', prizes.title, placeName(prizes.place)) : t('lblWebQuestDraftEndedEarly', prizes.title)}</h3>
        <button onClick={() => setClosed(true)}>{t('lblOK')}</button>
      </header>
      {prizes.rewards.map((r, i) => (
        <div class="quest-reward" key={i}>
          {r.title && <b>{r.title}</b>}
          {r.cards.length > 0 && <p class="quest-reward-cards">{r.cards.map((c, n) => <span key={n} class="fact">{c}</span>)}</p>}
        </div>
      ))}
      <div class="quest-reward"><p>{t('lblWebQuestDraftEndedCards')}</p></div>
    </section>
  );
}
