// The account's collection (Forja-Mágica): its cards, its unopened packs and the decks built from what it owns. Free decks, which can
// use any card, stay in the usual deck lists. Kept in its own file so that syncing with upstream touches as little as possible.

import { useEffect, useState } from 'preact/hooks';
import type { Actions } from '../actions';
import type { Model } from '../model';
import type { CollectionDeckRow, OpenedCard, PackOpened } from '../protocol';
import { OptionsDialog } from '../options';
import { hideBroken, imageUrl } from '../images';
import { t } from '../text';
import { Pips } from '../symbols';
import { TradeEditor, TradeList } from './trade';

export function CollectionDialog({ model, actions, close }: { model: Model; actions: Actions; close: () => void }) {
  // Asked for each time the dialog opens, which includes coming back from the editor, so a deck's new size shows
  useEffect(() => actions.collectionOpen(), []);
  // A pack opened before this dialog opened, or one the player has gone back from, is not shown again
  const [dismissed, setDismissed] = useState<PackOpened | null>(model.packOpened);
  const [kind, setKind] = useState('');
  const c = model.collection;
  const opened = model.packOpened && model.packOpened !== dismissed ? model.packOpened : null;
  const open = (k: string) => { setKind(k); actions.collectionOpenPack(k); };
  const [trading, setTrading] = useState<string | null>(null);
  if (trading) {
    return <TradeEditor model={model} actions={actions} to={trading} back={() => setTrading(null)} close={close} />;
  }
  if (opened) {
    const left = c?.packs.find(p => p.kind === kind)?.count ?? 0;
    return (
      <OptionsDialog title={t('lblWebCollectionOpenedTitle', opened.name)} kind="collection pack-reveal" close={close}>
        <Reveal key={opened.cards.map(x => x.name).join('|') + left} cards={opened.cards} />
        <div class="reveal-actions">
          <button onClick={() => setDismissed(opened)}>{t('lblWebCollectionBack')}</button>
          {left > 0 && <button class="primary" onClick={() => open(kind)}>{t('lblWebCollectionOpenAnother', left)}</button>}
        </div>
      </OptionsDialog>
    );
  }
  return (
    <OptionsDialog title={t('lblWebCollectionTitle')} kind="collection" close={close}>
      {!c ? <p class="hint">…</p> : (
        <>
          {c.starters.length > 0 && (
            <section class="collection-starters">
              <h4>{t('lblWebCollectionStarterTitle')}</h4>
              <p class="hint">{t('lblWebCollectionStarterHint')}</p>
              <ul>
                {c.starters.map(s => (
                  <li key={s.color}>
                    <button class={`starter starter-${s.color}`} onClick={() => actions.collectionStarter(s.color)}>
                      <Pips colors={s.color} /><span>{s.name}</span>
                    </button>
                  </li>
                ))}
              </ul>
            </section>
          )}
          <section class="collection-summary">
            <b>{t('lblWebCollectionCards', c.cards, c.unique)}</b>
            <p class="hint">{t('lblWebCollectionHint')}</p>
          </section>
          <section>
            <h4>{t('lblWebCollectionPacks')}</h4>
            {c.packs.length === 0 ? <p class="hint">{t('lblWebCollectionNoPacks')}</p> : (
              <ul class="collection-packs">
                {c.packs.map(p => (
                  <li key={p.kind}>
                    <span>{p.name}</span><b>× {p.count}</b>
                    <button class="primary" onClick={() => open(p.kind)}>{t('lblWebCollectionOpenPack')}</button>
                  </li>
                ))}
              </ul>
            )}
          </section>
          <section>
            <h4>{t('lblWebCollectionDecks')}</h4>
            {c.decks.length === 0 ? <p class="hint">{t('lblWebCollectionNoDecks')}</p> : (
              <ul class="collection-decks">
                {c.decks.map(d => <DeckRow key={d.name} deck={d} actions={actions} editable={c.editable} />)}
              </ul>
            )}
            {c.editable
              ? <button class="primary" onClick={() => actions.collectionDeck('create')}>{t('lblWebCollectionNewDeckButton')}</button>
              : <p class="hint">{t('lblWebCollectionDecksHostOnly')}</p>}
          </section>
          <TradeList page={c} actions={actions} start={friend => { setTrading(friend); actions.tradeDraft(friend); }} />
        </>
      )}
    </OptionsDialog>
  );
}

/** A deck of the collection. Deleting asks a second press. */
function DeckRow({ deck, actions, editable }: { deck: CollectionDeckRow; actions: Actions; editable: boolean }) {
  const [deleting, setDeleting] = useState(false);
  return (
    <li class="collection-deck">
      <b>{deck.name}</b>
      <span class="hint">{t('lblWebCollectionDeckSize', deck.size)}</span>
      <span class="spacer" />
      {editable && <button onClick={() => actions.collectionDeck('open', deck.name)}>{t('lblWebCollectionEdit')}</button>}
      {deleting
        ? <button class="danger" onClick={() => { setDeleting(false); actions.collectionDeck('delete', deck.name); }}>{t('lblWebCollectionDeleteSure')}</button>
        : <button onClick={() => setDeleting(true)}>{t('lblWebCollectionDelete')}</button>}
    </li>
  );
}

/** The cards of a pack, turned face up one after another. Rarer cards are framed in their rarity's colour, and a card the account did not have yet is marked new. */
function Reveal({ cards }: { cards: OpenedCard[] }) {
  return (
    <ul class="pack-cards">
      {cards.map((card, i) => (
        <li key={i} class={`pack-card rarity-${card.rarity.toLowerCase()}${card.foil ? ' foil' : ''}`} style={{ animationDelay: `${i * 90}ms` }}
          title={`${card.name} (${card.edition})`}>
          <span class="pack-card-name">{card.name}</span>
          <img alt="" loading="lazy" src={imageUrl(card.image)} data-image={card.image} onError={hideBroken} />
          {card.fresh && <b class="pack-card-new">{t('lblWebCollectionNewCard')}</b>}
          {card.foil && <b class="pack-card-foil">{t('lblWebCollectionFoil')}</b>}
        </li>
      ))}
    </ul>
  );
}
