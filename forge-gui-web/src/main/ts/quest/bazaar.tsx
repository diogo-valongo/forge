// A Fantasy quest's bazaar: stalls that sell pets, extra life and items for the quest's credits.
// The server runs desktop's purchase (QuestUtil.buyQuestItem) and answers every purchase with the whole bazaar.

import { useEffect, useState } from 'preact/hooks';
import type { Actions } from '../actions';
import type { QuestBazaar } from '../protocol';
import { SymbolText } from '../symbols';
import { t } from '../text';

export function Bazaar({ bazaar, actions, error }: { bazaar: QuestBazaar; actions: Actions; error: string | null }) {
  // Until the answer comes, the prices the page shows may be out of date, so the buttons wait
  const [busy, setBusy] = useState(false);
  useEffect(() => setBusy(false), [bazaar, error]);
  return (
    <div class="setup quest-body quest-shop quest-bazaar">
      <div class="quest-shop-top">
        <span class="fact">{t('lblWebQuestBazaarLife', bazaar.life)}</span>
        <b class="quest-shop-credits">{t('lblWebQuestShopCredits', bazaar.credits)}</b>
      </div>
      {bazaar.bought && <section class="quest-result won quest-shop-found"><h3>{t('lblWebQuestShopBought', bazaar.bought)}</h3></section>}
      <div class="quest-stalls">
        {bazaar.stalls.map(stall => (
          <section class="quest-stall" key={stall.name}>
            <header>
              <h3>{stall.title}</h3>
              <p class="muted">{stall.about}</p>
            </header>
            {stall.items.length === 0
              ? <p class="muted quest-stall-none">{t('lblWebQuestBazaarEmpty')}</p>
              : (
                <ul>
                  {stall.items.map(item => {
                    const short = item.price - bazaar.credits;
                    return (
                      <li key={item.name}>
                        <span class="quest-stall-item">
                          <b>{item.name}</b>
                          <span class="muted"><SymbolText text={item.description} /></span>
                        </span>
                        <button class="primary" disabled={busy || short > 0} title={short > 0 ? t('lblWebQuestShopTooDear', short) : undefined}
                          onClick={() => { setBusy(true); actions.questBazaarBuy(stall.name, item.name); }}>
                          {item.price === 0 && item.gain > 0 ? t('lblWebQuestBazaarGain', item.gain) : t('lblWebQuestShopBuy', item.price)}
                        </button>
                      </li>
                    );
                  })}
                </ul>
              )}
          </section>
        ))}
      </div>
    </div>
  );
}
