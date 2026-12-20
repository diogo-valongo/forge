// The current quest's world and format: travelling to another world, and unlocking sets for a quest that plays in a format.
// The server runs desktop's logic (QuestUtil.travelTo, QuestUtilUnlockSets.doUnlock) and answers with the Quest page.

import { useEffect, useState } from 'preact/hooks';
import type { Actions } from '../actions';
import type { QuestStanding, QuestUnlocked, QuestWorldChoice } from '../protocol';
import { t } from '../text';

/** Picks another world and travels there. Desktop warns first when the challenges on offer would be lost, and so does this. */
export function Travel({ quest, worlds, actions }: { quest: QuestStanding; worlds: QuestWorldChoice[]; actions: Actions }) {
  // The choice belongs to the place it was made in: after a journey, or with another quest open, it starts over
  const here = `${quest.name}/${quest.world ?? ''}`;
  const [choice, setChoice] = useState({ at: here, to: '', asking: false });
  const { to, asking } = choice.at === here ? choice : { to: '', asking: false };
  const setTo = (world: string) => setChoice({ at: here, to: world, asking: false });
  const setAsking = (ask: boolean) => setChoice({ at: here, to, asking: ask });
  const others = worlds.filter(w => w.name !== quest.world);
  if (others.length === 0) return null;
  const picked = others.find(w => w.name === to);
  const go = () => { setAsking(false); actions.questTravel(to); };
  return (
    <div class="quest-decks quest-travel">
      <h4>{t('lblWebQuestTravelTitle')} <span class="muted">{t('lblWebQuestTravelAbout')}</span></h4>
      <div class="quest-deck-new">
        <span class="muted">{quest.world ? t('lblWebQuestTravelHere', quest.world) : t('lblWebQuestTravelNowhere')}</span>
        <span class="quest-travel-pick">
          {/* A new world brings other choices, and the list is made again with them */}
          <select key={here} aria-label={t('lblWebQuestTravelTo')} value={to} onChange={e => setTo(e.currentTarget.value)}>
            <option value="">{t('lblWebQuestTravelTo')}</option>
            {others.map(w => <option key={w.name} value={w.name}>{w.name}</option>)}
          </select>
          <button class="primary" disabled={!picked || asking} onClick={() => (quest.travelLoses ? setAsking(true) : go())}>{t('lblWebQuestTravelGo')}</button>
        </span>
      </div>
      {picked?.ownCards && <p class="muted">{t('lblWebQuestTravelOwnCards')}</p>}
      {asking && picked && (
        <div class="quest-ask" role="alert">
          <span>{t('lblWebQuestTravelLoses')}</span>
          <span class="quest-deck-acts">
            <button onClick={go}>{t('lblWebQuestTravelAnyway')}</button>
            <button class="primary" onClick={() => setAsking(false)}>{t('lblWebQuestTravelStay')}</button>
          </span>
        </div>
      )}
    </div>
  );
}

/** The sets the quest's wins let it add to its format. Each costs credits and comes with bonus cards. */
export function Unlocks({ quest, actions }: { quest: QuestStanding; actions: Actions }) {
  const unlocks = quest.unlocks;
  const [asking, setAsking] = useState<string | null>(null);
  useEffect(() => setAsking(null), [quest]);
  if (!unlocks) return null;
  const line = unlocks.tokens === 1 ? t('lblWebQuestUnlockTokens1')
    : unlocks.tokens > 1 ? t('lblWebQuestUnlockTokensN', unlocks.tokens)
      : unlocks.nextIn === 1 ? t('lblWebQuestUnlockNext1') : t('lblWebQuestUnlockNextN', unlocks.nextIn);
  return (
    <div class="quest-decks quest-unlocks">
      <h4>{t('lblWebQuestUnlockTitle')} <span class="muted">{t('lblWebQuestUnlockAbout')}</span></h4>
      <p class="muted">{unlocks.tokens > 0 && unlocks.offers.length === 0 ? t('lblWebQuestUnlockNone') : line}</p>
      <ul>
        {unlocks.offers.map(o => {
          const missing = o.price - quest.credits;
          return (
            <li key={o.code}>
              <span class="quest-deck-text">
                <b>{o.name}</b>
                <span class="fact">{o.code}</span>
                <span class="fact prize">{t('lblWebQuestUnlockPrice', o.price)}</span>
                {missing > 0 && <span class="quest-deck-no">{t('lblWebQuestShopTooDear', missing)}</span>}
              </span>
              <span class="quest-deck-acts">
                {asking === o.code
                  ? (
                    <>
                      <span class="muted">{t('lblWebQuestUnlockAsk', o.name, o.price)}</span>
                      <button class="primary" onClick={() => { setAsking(null); actions.questUnlock(o.code, o.price); }}>{t('lblWebQuestUnlockGo')}</button>
                      <button onClick={() => setAsking(null)}>{t('lblCancel')}</button>
                    </>
                  )
                  : <button class="primary" disabled={missing > 0} onClick={() => setAsking(o.code)}>{t('lblWebQuestUnlockGo')}</button>}
              </span>
            </li>
          );
        })}
      </ul>
    </div>
  );
}

/** The set that has just been unlocked and the bonus cards that came with it. It stays until it is closed or the page is read again. */
export function Unlocked({ unlocked }: { unlocked: QuestUnlocked }) {
  const [closed, setClosed] = useState(false);
  useEffect(() => setClosed(false), [unlocked]);
  if (closed) return null;
  return (
    <section class="quest-result won">
      <header>
        <h3>{t('lblWebQuestUnlockDone', unlocked.name)}</h3>
        <button onClick={() => setClosed(true)}>{t('lblOK')}</button>
      </header>
      <div class="quest-reward">
        <p>{unlocked.cards.length > 0 ? t('lblWebQuestUnlockBonus', unlocked.cards.length) : t('lblWebQuestUnlockNoBonus')}</p>
        {unlocked.cards.length > 0 && <p class="quest-reward-cards">{unlocked.cards.map((c, n) => <span key={n} class="fact">{c}</span>)}</p>}
      </div>
    </section>
  );
}
