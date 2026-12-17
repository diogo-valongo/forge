// The current quest's card shop: what it sells, and what it pays for the quest's own cards.
// The server runs desktop's shop logic (QuestCardShop.java). A row is named by its place in the list the server last sent.

import { useEffect, useMemo, useState } from 'preact/hooks';
import type { Actions } from '../actions';
import type { QuestCatalogPage, QuestShop, QuestShopItem } from '../protocol';
import { t } from '../text';
import type { TextKey } from '../text.gen';

const KINDS: Record<string, TextKey> = {
  booster: 'lblWebQuestShopKindBooster', tournament: 'lblWebQuestShopKindTournament', bundle: 'lblWebQuestShopKindBundle',
  box: 'lblWebQuestShopKindBox', deck: 'lblWebQuestShopKindDeck', other: 'lblWebQuestShopKindOther',
};
const RARITIES: Record<string, TextKey> = { Common: 'lblCommon', Uncommon: 'lblUncommon', Rare: 'lblRare', MythicRare: 'lblMythic' };
type Group = 'all' | 'card' | 'pack' | 'deck';
type Order = 'name' | 'dear' | 'cheap';
const GROUPS: [Group, TextKey][] = [['all', 'lblWebQuestShopAll'], ['card', 'lblWebQuestShopCards'], ['pack', 'lblWebQuestShopPacks'], ['deck', 'lblWebQuestShopDecks']];
const ORDERS: [Order, TextKey][] = [['name', 'lblWebQuestShopSortName'], ['dear', 'lblWebQuestShopSortDear'], ['cheap', 'lblWebQuestShopSortCheap']];
const groupOf = (item: QuestShopItem): Group => (item.kind === 'card' ? 'card' : item.kind === 'deck' ? 'deck' : 'pack');
/** A quest can own a few thousand cards. The list grows by this many rows at a time. */
const PAGE = 60;

export function Shop({ shop, catalog, actions, error }: { shop: QuestShop; catalog: QuestCatalogPage | null; actions: Actions; error: string | null }) {
  const [selling, setSelling] = useState(false);
  // The full catalog is a third view beside buying and selling, for reading only
  const [browsing, setBrowsing] = useState(false);
  const [query, setQuery] = useState('');
  const [group, setGroup] = useState<Group>('all');
  const [order, setOrder] = useState<Order>('name');
  const [shown, setShown] = useState(PAGE);
  const [asking, setAsking] = useState(false);
  // Each trade is answered with the whole shop. Until then the rows the page shows may be out of date, so they wait
  const [busy, setBusy] = useState(false);
  useEffect(() => setBusy(false), [shop, error]);
  useEffect(() => setShown(PAGE), [selling, query, group, order]);
  const list = selling ? shop.mine : shop.stock;
  const rows = useMemo(() => {
    const words = query.trim().toLowerCase();
    const found = list.map((item, index) => ({ item, index }))
      .filter(r => (selling || group === 'all' || groupOf(r.item) === group)
        && (!words || r.item.name.toLowerCase().includes(words) || (r.item.edition ?? '').toLowerCase() === words));
    // The server sends each list by name, so only the price orders sort here
    if (order !== 'name') found.sort((a, b) => (order === 'dear' ? b.item.price - a.item.price : a.item.price - b.item.price));
    return found;
  }, [list, selling, query, group, order]);
  const trade = (index: number, item: QuestShopItem, count: number) => { setBusy(true); actions.questTrade(selling, index, item.name, count); };
  const copies = (items: QuestShopItem[]) => items.reduce((sum, i) => sum + i.count, 0);
  return (
    <div class="setup quest-body quest-shop">
      <div class="quest-shop-top">
        <span class="count" role="group" aria-label={t('lblWebQuestShop')}>
          <button type="button" aria-pressed={!selling && !browsing} onClick={() => { setSelling(false); setBrowsing(false); }}>{t('lblWebQuestShopBuyTab', copies(shop.stock))}</button>
          <button type="button" aria-pressed={selling && !browsing} onClick={() => { setSelling(true); setBrowsing(false); }}>{t('lblWebQuestShopSellTab', copies(shop.mine))}</button>
          <button type="button" aria-pressed={browsing} onClick={() => setBrowsing(true)}>{t('lblWebQuestShopCatalogTab')}</button>
        </span>
        <b class="quest-shop-credits">{t('lblWebQuestShopCredits', shop.credits)}</b>
      </div>
      {shop.bought && (
        <section class="quest-result won quest-shop-found">
          <h3>{shop.found ? t('lblWebQuestShopFound', shop.bought, shop.found.length) : t('lblWebQuestShopBought', shop.bought)}</h3>
          {shop.found && <p class="quest-reward-cards">{shop.found.map((c, n) => <span key={n} class="fact">{c}</span>)}</p>}
        </section>
      )}
      {shop.sold != null && (
        <section class="quest-result quest-shop-found">
          <h3>{shop.sold > 0 ? t('lblWebQuestShopSold', shop.sold, shop.earned) : t('lblWebQuestShopNoExtras')}</h3>
        </section>
      )}
      {browsing ? <FullCatalog catalog={catalog} actions={actions} /> : <>
      <div class="quest-shop-tools">
        <input class="quest-name" type="search" value={query} placeholder={t('lblWebQuestShopSearch')} aria-label={t('lblWebQuestShopSearch')}
          onInput={e => setQuery(e.currentTarget.value)} />
        {!selling && (
          <span class="count" role="group" aria-label={t('lblWebQuestShop')}>
            {GROUPS.map(([id, key]) => <button type="button" key={id} aria-pressed={group === id} onClick={() => setGroup(id)}>{t(key)}</button>)}
          </span>
        )}
        <select aria-label={t('lblWebQuestShopSort')} value={order} onChange={e => setOrder(e.currentTarget.value as Order)}>
          {ORDERS.map(([id, key]) => <option key={id} value={id}>{t(key)}</option>)}
        </select>
      </div>
      {selling && (
        <div class="quest-shop-sellinfo">
          <span class="muted">
            {t('lblWebQuestShopSellInfo', shop.sellPercent)} {shop.sellLimit > 0 && t('lblWebQuestShopSellLimit', shop.sellLimit)} {t('lblWebQuestShopSellDecks')}
          </span>
          {asking
            ? (
              <span class="quest-deck-acts">
                <span class="muted">{t('lblWebQuestShopSellExtrasAsk')}</span>
                <button class="danger" disabled={busy} onClick={() => { setAsking(false); setBusy(true); actions.questShopSellExtras(); }}>{t('lblWebQuestShopSellExtrasGo')}</button>
                <button onClick={() => setAsking(false)}>{t('lblKeep')}</button>
              </span>
            )
            : <button disabled={busy || shop.mine.length === 0} onClick={() => setAsking(true)}>{t('lblWebQuestShopSellExtras')}</button>}
        </div>
      )}
      {rows.length === 0
        ? <p class="muted quest-shop-none">{t(selling ? 'lblWebQuestShopNoCards' : 'lblWebQuestShopEmpty')}</p>
        : (
          <ul class="quest-shop-list">
            {rows.slice(0, shown).map(r => (
              <Row key={`${selling}-${r.index}-${r.item.name}-${r.item.count}`} item={r.item} selling={selling} credits={shop.credits} busy={busy}
                trade={count => trade(r.index, r.item, count)} />
            ))}
          </ul>
        )}
      {rows.length > shown && (
        <button class="quest-shop-more" onClick={() => setShown(shown + PAGE)}>{t('lblWebQuestShopShowMore', Math.min(PAGE, rows.length - shown))}</button>
      )}
      </>}
    </div>
  );
}

/** How long the search waits after the last key before it asks the server. */
const SEARCH_WAIT_MS = 300;

/** Every card the quest may hold, as desktop's "See full catalog" lists them. The server searches and sends a page at a time. */
function FullCatalog({ catalog, actions }: { catalog: QuestCatalogPage | null; actions: Actions }) {
  const [query, setQuery] = useState('');
  const words = query.trim().toLowerCase();
  useEffect(() => {
    const timer = setTimeout(() => actions.questCatalog(words, 0), catalog ? SEARCH_WAIT_MS : 0);
    return () => clearTimeout(timer);
  }, [words]);
  // An answer to an earlier search is not shown under the words typed since
  const page = catalog && catalog.query === words ? catalog : null;
  return (
    <>
      <div class="quest-shop-tools">
        <input class="quest-name" type="search" value={query} placeholder={t('lblWebQuestShopSearch')} aria-label={t('lblWebQuestShopSearch')}
          onInput={e => setQuery(e.currentTarget.value)} />
        {page && <span class="muted">{t('lblWebQuestShopCatalogCount', page.total)}</span>}
      </div>
      <p class="muted quest-shop-catalog-line">{t('lblWebQuestShopCatalogLine')}</p>
      {!page
        ? <p class="muted quest-shop-none">{t('lblWebQuestShopCatalogReading')}</p>
        : page.rows.length === 0
          ? <p class="muted quest-shop-none">{t('lblWebQuestShopCatalogNone')}</p>
          : (
            <ul class="quest-shop-list quest-shop-catalog">
              {page.rows.map(c => (
                <li key={c.image}>
                  <span class="quest-shop-what" data-image={c.image}>
                    <b>{c.name}</b>
                    {RARITIES[c.rarity] && <span class={`quest-rarity ${c.rarity.toLowerCase()}`}>{t(RARITIES[c.rarity])}</span>}
                    <span class="muted">{c.edition}</span>
                    {c.stock > 0 && <span class="fact">{t('lblWebQuestShopCatalogOnSale')}</span>}
                  </span>
                  <span class={c.owned > 0 ? 'quest-shop-have' : 'quest-shop-have muted'}>{t('lblWebQuestShopOwned', c.owned)}</span>
                  <span class="quest-shop-have muted">{t('lblWebQuestShopCatalogValue', c.value)}</span>
                </li>
              ))}
            </ul>
          )}
      {page && page.total > page.rows.length && (
        <button class="quest-shop-more" onClick={() => actions.questCatalog(words, page.rows.length)}>
          {t('lblWebQuestShopShowMore', Math.min(PAGE, page.total - page.rows.length))}</button>
      )}
    </>
  );
}

/** One item with how many to trade. Its picture opens when the name is hovered or pressed for long, like every card line. */
function Row({ item, selling, credits, busy, trade }: {
  item: QuestShopItem; selling: boolean; credits: number; busy: boolean; trade: (count: number) => void;
}) {
  const [wanted, setWanted] = useState(1);
  const count = Math.min(wanted, item.count);
  const total = count * item.price;
  const short = selling ? 0 : total - credits;
  return (
    <li class={item.kind === 'card' ? undefined : 'product'}>
      <span class="quest-shop-what" data-image={item.image}>
        <b>{item.name}</b>
        {item.kind === 'card'
          ? (
            <>
              {item.rarity && RARITIES[item.rarity] && <span class={`quest-rarity ${item.rarity.toLowerCase()}`}>{t(RARITIES[item.rarity])}</span>}
              {item.edition && <span class="muted">{item.edition}</span>}
              {item.foil && <span class="fact">{t('lblFoil')}</span>}
            </>
          )
          : <span class="fact">{t(KINDS[item.kind] ?? 'lblWebQuestShopKindOther')}</span>}
        {selling && item.decks > 0 && <span class="quest-deck-no">{t('lblWebQuestShopInDecks', item.decks)}</span>}
        {item.note && <span class="quest-deck-no quest-duel-about">{item.note}</span>}
      </span>
      <span class="quest-shop-have muted">
        {t(selling ? 'lblWebQuestShopOwned' : 'lblWebQuestShopInStock', item.count)}
        {count > 1 && <> · {t('lblWebQuestShopEach', item.price)}</>}
      </span>
      <span class="quest-deck-acts">
        {item.count > 1 && (
          <span class="quest-shop-count" role="group" aria-label={t('lblWebQuestShopCount')}>
            <button type="button" aria-label={t('lblWebQuestShopFewer')} disabled={count <= 1} onClick={() => setWanted(count - 1)}>−</button>
            <output>{count}</output>
            <button type="button" aria-label={t('lblWebQuestShopMore')} disabled={count >= item.count} onClick={() => setWanted(count + 1)}>+</button>
          </span>
        )}
        <button class={selling ? undefined : 'primary'} disabled={busy || short > 0} title={short > 0 ? t('lblWebQuestShopTooDear', short) : undefined}
          onClick={() => trade(count)}>
          {t(selling ? 'lblWebQuestShopSell' : 'lblWebQuestShopBuy', total)}
        </button>
      </span>
    </li>
  );
}
