// The account's collection (Forja-Mágica): its cards, its unopened packs and the decks built from what it owns. Free decks, which can
// use any card, stay in the usual deck lists. Kept in its own file so that syncing with upstream touches as little as possible.

import { useEffect, useState } from 'preact/hooks';
import type { Actions } from '../actions';
import type { Model } from '../model';
import type { CollectionDeckRow } from '../protocol';
import { OptionsDialog } from '../options';
import { t } from '../text';

export function CollectionDialog({ model, actions, close }: { model: Model; actions: Actions; close: () => void }) {
  // Asked for each time the dialog opens, which includes coming back from the editor, so a deck's new size shows
  useEffect(() => actions.collectionOpen(), []);
  const c = model.collection;
  return (
    <OptionsDialog title={t('lblWebCollectionTitle')} kind="collection" close={close}>
      {!c ? <p class="hint">…</p> : (
        <>
          <section class="collection-summary">
            <b>{t('lblWebCollectionCards', c.cards, c.unique)}</b>
            <p class="hint">{t('lblWebCollectionHint')}</p>
          </section>
          <section>
            <h4>{t('lblWebCollectionPacks')}</h4>
            {c.packs.length === 0 ? <p class="hint">{t('lblWebCollectionNoPacks')}</p> : (
              <ul class="collection-packs">
                {c.packs.map(p => <li key={p.kind}><span>{p.name}</span><b>× {p.count}</b></li>)}
              </ul>
            )}
          </section>
          <section>
            <h4>{t('lblWebCollectionDecks')}</h4>
            {c.decks.length === 0 ? <p class="hint">{t('lblWebCollectionNoDecks')}</p> : (
              <ul class="collection-decks">
                {c.decks.map(d => <DeckRow key={d.name} deck={d} actions={actions} />)}
              </ul>
            )}
            <button class="primary" onClick={() => actions.collectionDeck('create')}>{t('lblWebCollectionNewDeckButton')}</button>
          </section>
        </>
      )}
    </OptionsDialog>
  );
}

/** A deck of the collection. Deleting asks a second press. */
function DeckRow({ deck, actions }: { deck: CollectionDeckRow; actions: Actions }) {
  const [deleting, setDeleting] = useState(false);
  return (
    <li class="collection-deck">
      <b>{deck.name}</b>
      <span class="hint">{t('lblWebCollectionDeckSize', deck.size)}</span>
      <span class="spacer" />
      <button onClick={() => actions.collectionDeck('open', deck.name)}>{t('lblWebCollectionEdit')}</button>
      {deleting
        ? <button class="danger" onClick={() => { setDeleting(false); actions.collectionDeck('delete', deck.name); }}>{t('lblWebCollectionDeleteSure')}</button>
        : <button onClick={() => setDeleting(true)}>{t('lblWebCollectionDelete')}</button>}
    </li>
  );
}
