// Trades between two accounts (Forja-Mágica): the open offers on the collection page, and the page that writes a new one. An offer
// gives cards and whole collection decks for cards of the other account, which accepts or refuses it later.

import { useMemo, useState } from 'preact/hooks';
import type { Actions } from '../actions';
import type { Model } from '../model';
import type { CollectionPage, OwnedCard, TradeDraft, TradeLineView, TradeRow } from '../protocol';
import { OptionsDialog } from '../options';
import { t } from '../text';

const lineText = (l: TradeLineView) => `${l.count}× ${l.name} (${l.set})`;

/** The collection page's trades: offers received, offers made, and a way to start one. */
export function TradeList({ page, actions, start }: { page: CollectionPage; actions: Actions; start: (friend: string) => void }) {
  const [friend, setFriend] = useState(page.friends[0] ?? '');
  return (
    <section class="collection-trades">
      <h4>{t('lblWebTradeTitle')}</h4>
      {page.trades.length === 0 ? <p class="hint">{t('lblWebTradeNone')}</p> : (
        <ul>{page.trades.map(tr => <Offer key={tr.id} trade={tr} actions={actions} />)}</ul>
      )}
      {page.friends.length === 0 ? <p class="hint">{t('lblWebTradeNoFriends')}</p> : (
        <div class="trade-start">
          <select value={friend} onChange={e => setFriend((e.target as HTMLSelectElement).value)} aria-label={t('lblWebTradeWith')}>
            {page.friends.map(f => <option key={f} value={f}>{f}</option>)}
          </select>
          <button class="primary" disabled={!friend} onClick={() => start(friend)}>{t('lblWebTradeNew')}</button>
        </div>
      )}
    </section>
  );
}

function Offer({ trade, actions }: { trade: TradeRow; actions: Actions }) {
  const gives = [...trade.give.map(lineText), ...trade.decks.map(d => t('lblWebTradeDeck', d))];
  const wants = trade.want.map(lineText);
  return (
    <li class={trade.incoming ? 'trade incoming' : 'trade'}>
      <p><b>{trade.incoming ? t('lblWebTradeFrom', trade.other) : t('lblWebTradeTo', trade.other)}</b></p>
      <p class="trade-side"><span>{trade.incoming ? t('lblWebTradeYouGet') : t('lblWebTradeYouGive')}</span> {gives.join(', ') || '—'}</p>
      <p class="trade-side"><span>{trade.incoming ? t('lblWebTradeYouGive') : t('lblWebTradeYouGet')}</span> {wants.join(', ') || '—'}</p>
      <div class="trade-buttons">
        {trade.incoming && <button class="primary" onClick={() => actions.tradeAnswer(trade.id, 'accept')}>{t('lblWebTradeAccept')}</button>}
        <button onClick={() => actions.tradeAnswer(trade.id, 'drop')}>{t(trade.incoming ? 'lblWebTradeRefuse' : 'lblWebTradeCancel')}</button>
      </div>
    </li>
  );
}

const key = (c: { name: string; set: string }) => `${c.name}|${c.set}`;

/** The page that writes an offer to another account. Nothing is sent until the offer is. */
export function TradeEditor({ model, actions, to, back, close }: { model: Model; actions: Actions; to: string; back: () => void; close: () => void }) {
  const draft = model.tradeDraft?.to === to ? model.tradeDraft : null;
  const [give, setGive] = useState<Record<string, number>>({});
  const [want, setWant] = useState<Record<string, number>>({});
  const [decks, setDecks] = useState<string[]>([]);
  const send = () => {
    const lines = (picked: Record<string, number>) => Object.entries(picked).filter(([, n]) => n > 0).map(([k, count]) => {
      const at = k.lastIndexOf('|');
      return { name: k.slice(0, at), set: k.slice(at + 1), count };
    });
    actions.tradeOffer(to, lines(give), lines(want), decks);
    back();
  };
  const total = Object.values(give).reduce((a, b) => a + b, 0) + Object.values(want).reduce((a, b) => a + b, 0) + decks.length;
  return (
    <OptionsDialog title={t('lblWebTradeWithName', to)} kind="collection trade-editor" close={close}>
      {!draft ? <p class="hint">…</p> : (
        <>
          <div class="trade-columns">
            <Picker title={t('lblWebTradeYouGive')} cards={draft.mine} picked={give} set={setGive} />
            <Picker title={t('lblWebTradeYouAsk', to)} cards={draft.theirs} picked={want} set={setWant} />
          </div>
          {draft.decks.length > 0 && <DeckPicks draft={draft} decks={decks} set={setDecks} />}
          <div class="reveal-actions">
            <button onClick={back}>{t('lblWebCollectionBack')}</button>
            <button class="primary" disabled={total === 0} onClick={send}>{t('lblWebTradeSend')}</button>
          </div>
        </>
      )}
    </OptionsDialog>
  );
}

function DeckPicks({ draft, decks, set }: { draft: TradeDraft; decks: string[]; set: (d: string[]) => void }) {
  return (
    <section class="trade-decks">
      <h4>{t('lblWebTradeDecks')}</h4>
      <p class="hint">{t('lblWebTradeDecksHint')}</p>
      {draft.decks.map(d => (
        <label key={d}>
          <input type="checkbox" checked={decks.includes(d)} onChange={() => set(decks.includes(d) ? decks.filter(x => x !== d) : [...decks, d])} />
          {d}
        </label>
      ))}
    </section>
  );
}

const SHOWN = 60;

/** One side of a trade: a search over a collection, with a count to trade for each printing. */
function Picker({ title, cards, picked, set }: { title: string; cards: OwnedCard[]; picked: Record<string, number>; set: (p: Record<string, number>) => void }) {
  const [query, setQuery] = useState('');
  const found = useMemo(() => {
    const q = query.trim().toLowerCase();
    return cards.filter(c => !q || c.name.toLowerCase().includes(q)).slice(0, SHOWN);
  }, [cards, query]);
  const chosen = cards.filter(c => (picked[key(c)] ?? 0) > 0);
  const change = (c: OwnedCard, by: number) => {
    const n = Math.max(0, Math.min(c.count, (picked[key(c)] ?? 0) + by));
    set({ ...picked, [key(c)]: n });
  };
  const row = (c: OwnedCard) => (
    <li key={key(c)} class={`rarity-${c.rarity.toLowerCase()}`}>
      <span class="trade-name">{c.name} <small>{c.set}</small></span>
      <span class="hint">{t('lblWebTradeOwned', c.count)}</span>
      <button aria-label="−" disabled={!picked[key(c)]} onClick={() => change(c, -1)}>−</button>
      <b>{picked[key(c)] ?? 0}</b>
      <button aria-label="+" disabled={(picked[key(c)] ?? 0) >= c.count} onClick={() => change(c, 1)}>+</button>
    </li>
  );
  return (
    <section class="trade-picker">
      <h4>{title}</h4>
      {chosen.length > 0 && <ul class="trade-chosen">{chosen.map(row)}</ul>}
      <input type="search" placeholder={t('lblWebTradeSearch')} value={query} onInput={e => setQuery((e.target as HTMLInputElement).value)} />
      {cards.length === 0 ? <p class="hint">{t('lblWebTradeNoCards')}</p> : <ul class="trade-cards">{found.map(row)}</ul>}
    </section>
  );
}
