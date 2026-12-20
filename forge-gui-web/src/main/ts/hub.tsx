// The start page's hub (Forja-Mágica). Every way to play is one click away, grouped by who you play with, instead of a second chooser page.
// Kept in its own file so that syncing menu.tsx with upstream touches as little as possible.

import type { ComponentChildren } from 'preact';
import { KIND_ICONS, Kind, MODE_ICONS } from './menu';
import { changeUi } from './ui';
import type { Actions } from './actions';
import type { GameType } from './protocol';
import type { Model } from './model';
import { t } from './text';

// A crown over a deck for Commander decks
const COMMANDER_ICON = <><rect x="14" y="16" width="20" height="26" rx="3" /><path d="M15 11l3-5 6 4 6-4 3 5" /></>;

// A flag on a hill at the end of a winding path, for Quest mode
const QUEST_ICON = <><path d="M30 8v18" /><path d="M30 9l11 4-11 5" /><path d="M8 40c6-2 5-9 12-9s8 5 14 3 5-8 5-8" /></>;

// A branching path, for Rogue Commander
const ROGUE_ICON = <><circle cx="24" cy="40" r="3.5" /><circle cx="12" cy="24" r="3.5" /><circle cx="36" cy="24" r="3.5" /><circle cx="24" cy="8" r="3.5" /><path d="M22 37 14 27M26 37l8-10M14 21l8-10M34 21 26 11" /></>;

// A ringed planet, for Planar Conquest
const CONQUEST_ICON = <><circle cx="24" cy="24" r="10" /><path d="M8 30c-3 3 3 5 16 0s19-11 16-14" /></>;

// A puzzle piece, for Puzzle mode
const PUZZLE_ICON = <path d="M10 16h8a4 4 0 1 1 8 0h8v8a4 4 0 1 1 0 8v8H26a4 4 0 1 0-8 0h-8v-8a4 4 0 1 0 0-8z" />;

// Three fanned cards, for the account's collection (Forja-Mágica)
const COLLECTION_ICON = <><rect x="8" y="14" width="16" height="22" rx="2" transform="rotate(-12 16 25)" /><rect x="16" y="11" width="16" height="22" rx="2" /><rect x="24" y="14" width="16" height="22" rx="2" transform="rotate(12 32 25)" /></>;

// A tray with an arrow coming down into it, for importing a deck list
const IMPORT_ICON = <><path d="M24 8v20M16 20l8 8 8-8" /><path d="M10 30v8h28v-8" /></>;

export function Hub({ model, actions }: { model: Model; actions: Actions }) {
  const browse = (format: GameType) => {
    changeUi(u => { u.browse = { format }; });
    actions.browseFormat(format);
  };
  return (
    <div class="hub">
      <Group tone="ai" icon={MODE_ICONS.play} title={t('lblWebMenuVersusAi')} caption={t('lblWebHubAiCaption')}>
        <div class="hub-tiles">
          <Kind id="constructed" name={t('lblConstructed')} blurb={t('lblWebMenuConstructedBlurb')} onClick={() => actions.openLobby(false)} />
          <Kind id="draft" name={t('lblDraft')} blurb={t('lblWebMenuDraftBlurb')} onClick={() => actions.limitedOpen('BOOSTER_DRAFT', false)}
            resume={model.draftPools > 0 ? () => actions.limitedOpen('BOOSTER_DRAFT', true) : undefined} />
          <Kind id="sealed" name={t('lblSealed')} blurb={t('lblWebMenuSealedBlurb')} onClick={() => actions.limitedOpen('SEALED', false)}
            resume={model.sealedPools > 0 ? () => actions.limitedOpen('SEALED', true) : undefined} />
          <Kind id="gauntlet" name={t('lblGauntlet')} blurb={t('lblWebMenuGauntletBlurb')} onClick={() => actions.gauntletOpen(false)} />
          <Kind id="puzzle" icon={PUZZLE_ICON} name={t('lblWebPuzzleName')} blurb={t('lblWebMenuPuzzleBlurb')} onClick={() => actions.puzzleOpen()} />
          <Kind id="quest" icon={QUEST_ICON} name={t('lblWebQuestName')} blurb={t('lblWebMenuQuestBlurb')} onClick={() => actions.questOpen()} />
          <Kind id="conquest" icon={CONQUEST_ICON} name={t('lblPlanarConquest')} blurb={t('lblWebMenuConquestBlurb')} onClick={() => actions.conquestOpen()} />
          <Kind id="rogue" icon={ROGUE_ICON} name={t('lblRogueCommander')} blurb={t('lblWebMenuRogueBlurb')} onClick={() => actions.rogueOpen()} />
        </div>
      </Group>
      <div class="hub-side">
        <Group tone="friends" icon={MODE_ICONS.multiplayer} title={t('lblWebMenuWithFriends')} caption={t('lblWebMenuWithFriendsBlurb')}>
          <Row icon={KIND_ICONS.constructed} name={t('lblConstructed')} blurb={t('lblWebHubFriendsConstructed')} onClick={() => actions.openLobby(true)} />
          <Row icon={KIND_ICONS.draft} name={t('lblDraft')} blurb={t('lblWebHubFriendsDraft')} onClick={() => actions.openLimitedTable('BOOSTER_DRAFT')} />
          <Row icon={KIND_ICONS.sealed} name={t('lblSealed')} blurb={t('lblWebHubFriendsSealed')} onClick={() => actions.openLimitedTable('SEALED')} />
        </Group>
        <Group tone="decks" icon={MODE_ICONS.editor} title={t('lblWebMenuManageDecks')} caption={t('lblWebMenuDecksBlurb')}>
          <Row icon={KIND_ICONS.constructed} name={t('lblWebHubConstructedDecks')} blurb={t('lblWebHubConstructedDecksBlurb')} onClick={() => browse('Constructed')} />
          <Row icon={COMMANDER_ICON} name={t('lblWebHubCommanderDecks')} blurb={t('lblWebHubCommanderDecksBlurb')} onClick={() => browse('Commander')} />
          {model.account && <Row icon={COLLECTION_ICON} name={t('lblWebHubCollection')} blurb={t('lblWebHubCollectionBlurb')}
            onClick={() => changeUi(u => { u.collectionOpen = true; })} />}
          <Row icon={IMPORT_ICON} name={t('lblWebHubImportDeck')} blurb={t('lblWebHubImportDeckBlurb')} onClick={() => changeUi(u => { u.importer = { from: 'start' }; })} />
        </Group>
      </div>
    </div>
  );
}

/** A labelled box of one kind of play. Its tone colours its icon and edge, so the three boxes are told apart at a glance. */
function Group({ tone, icon, title, caption, children }: { tone: string; icon: ComponentChildren; title: string; caption: string; children: ComponentChildren }) {
  return (
    <section class={`hub-group ${tone}`} aria-label={title}>
      <header class="hub-group-head">
        <span class="hub-badge" aria-hidden="true"><svg viewBox="0 0 48 48">{icon}</svg></span>
        <span class="hub-group-text">
          <h3>{title}</h3>
          <span>{caption}</span>
        </span>
      </header>
      <div class="hub-group-body">{children}</div>
    </section>
  );
}

/** A compact button in a side box: an icon, a name, a short line and an arrow. */
function Row({ icon, name, blurb, onClick }: { icon: ComponentChildren; name: string; blurb?: string; onClick: () => void }) {
  return (
    <button class="hub-row" onClick={onClick}>
      <span class="hub-row-icon" aria-hidden="true"><svg viewBox="0 0 48 48">{icon}</svg></span>
      <span class="hub-row-text">
        <b>{name}</b>
        {blurb && <span>{blurb}</span>}
      </span>
      <svg class="hub-row-go" viewBox="0 0 24 24" aria-hidden="true"><path d="M9 6l6 6-6 6" /></svg>
    </button>
  );
}
