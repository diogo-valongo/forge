// The Planar Conquest page (Forja-Mágica): the current conquest's standing, the saved conquests, and the form that starts a new one.
// It is drawn in the Limited page's place, like the Quest page, and shares that page's styles. The server side is forge.web.conquest.

import { useEffect, useState } from 'preact/hooks';
import { Shelf } from '../shelf';
import { BackButton, backStep, HeadControls, PageHeader, PhoneHead, SetupHead } from '../header';
import { isPortrait } from '../form';
import { changeUi } from '../ui';
import { hideBroken, imageUrl } from '../images';
import type { Actions } from '../actions';
import type { Model } from '../model';
import { artUrl } from '../images';
import { SymbolText } from '../symbols';
import type {
  ConquestAether, ConquestCard, ConquestCell, ConquestCollectionPage, ConquestChoices, ConquestCommanderRow, ConquestMap, ConquestResult, ConquestStanding, ConquestTravel, Conquests,
} from '../protocol';
import { t } from '../text';

const LONGEST_NAME = 40;

export function ConquestPage({ model, actions }: { model: Model; actions: Actions }) {
  const [creating, setCreating] = useState(false);
  const [renaming, setRenaming] = useState<{ name: string; to: string } | null>(null);
  const [tab, setTab] = useState<'map' | 'commanders' | 'aether' | 'collection' | 'planes'>('map');
  const page = model.conquests;
  // The answer to a new conquest says it was made, and the form closes
  useEffect(() => { if (page?.made) setCreating(false); }, [page]);
  useEffect(() => setRenaming(null), [page]);
  const leave = () => { changeUi(u => { u.menuChoice = null; }); actions.conquestLeave(); };
  const trail = [
    { label: t('lblStart'), go: leave },
    { label: t('lblPlanarConquest'), go: creating ? () => setCreating(false) : undefined },
    ...(creating ? [{ label: t('lblWebConquestNew') }] : []),
  ];
  const title = creating ? t('lblWebConquestNew') : t('lblPlanarConquest');
  const nameTaken = (wanted: string, own: string) => !!page?.saved.some(c => c.name !== own && c.name.toLowerCase() === wanted.trim().toLowerCase());
  return (
    <div class="limited-page quest-page conquest-page">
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
      <SetupHead trail={trail} title={title} sub={creating ? t('lblWebConquestNewIntro') : t('lblWebConquestIntro')} />
      {model.error && <p class="limited-error">{model.error}</p>}
      {!page
        ? <p class="muted pools-wait">{t('lblWebConquestReading')}</p>
        : creating
          ? <NewConquest page={page} choices={model.conquestChoices} actions={actions} error={model.error} />
          : (
            <div class="setup quest-body">
              <Standing conquest={page.current} />
              {page.result && <Result result={page.result} actions={actions} />}
              {page.current && page.map && (
                <div class="conquest-tabs" role="tablist">
                  <button role="tab" aria-selected={tab === 'map' || !!page.result?.chaos} onClick={() => setTab('map')}>{t('lblWebConquestTabMap')}</button>
                  <button role="tab" aria-selected={tab === 'commanders' && !page.result?.chaos} disabled={!!page.result?.chaos}
                    onClick={() => setTab('commanders')}>{t('lblWebConquestCommanders', page.commanders.length)}</button>
                  <button role="tab" aria-selected={tab === 'aether' && !page.result?.chaos} disabled={!!page.result?.chaos}
                    onClick={() => setTab('aether')}>{t('lblWebConquestTabAether')}</button>
                  <button role="tab" aria-selected={tab === 'collection' && !page.result?.chaos} disabled={!!page.result?.chaos}
                    onClick={() => setTab('collection')}>{t('lblCollection')}</button>
                  <button role="tab" aria-selected={tab === 'planes' && !page.result?.chaos} disabled={!!page.result?.chaos}
                    onClick={() => setTab('planes')}>{t('lblWebConquestTabPlanes')}</button>
                </div>
              )}
              {page.map && (tab === 'map' || page.result?.chaos) && <PlaneMap map={page.map} page={page} actions={actions} error={model.error} />}
              {page.current && tab === 'commanders' && !page.result?.chaos && <Commanders commanders={page.commanders} actions={actions} />}
              {page.current && tab === 'aether' && !page.result?.chaos
                && <Aether key={page.current.name} aether={model.conquestAether} actions={actions} error={model.error} />}
              {page.current && page.travel && tab === 'planes' && !page.result?.chaos
                && <Planes travel={page.travel} walker={page.current.planeswalker.name} actions={actions} toMap={() => setTab('map')} />}
              {page.current && tab === 'collection' && !page.result?.chaos
                && <Collection key={page.current.name} held={model.conquestCollection} actions={actions} />}
              <h3 class="kicker">{t('lblWebConquestSaved')}</h3>
              <Shelf rows={page.saved} cls={c => (c.name === page.current?.name ? 'ev quest-current' : 'ev')}
                create={{ title: t('lblWebConquestNew'), line: t('lblWebConquestNewLine'), go: () => setCreating(true) }}
                sub={c => <span class="sub">{c.plane.replace(/_/g, ' ')}</span>}
                mid={c => (
                  <>
                    <span class="ev-line dim">{t('lblWebConquestProgress', c.progress)}</span>
                    <span class="ev-line dim">{t('lblWebConquestShardsLine', c.shards)}</span>
                    <span class="ev-line dim">{t('lblWebConquestCardsLine', c.cards)}</span>
                  </>
                )}
                foot={c => (renaming?.name === c.name
                  ? (
                    <form class="conquest-rename" onSubmit={e => {
                      e.preventDefault();
                      if (renaming.to.trim() && !nameTaken(renaming.to, c.name)) actions.conquestRename(c.name, renaming.to.trim());
                    }}>
                      <input class="quest-name" value={renaming.to} maxLength={LONGEST_NAME} autocomplete="off" aria-label={t('lblWebConquestRename')}
                        autoFocus onInput={e => setRenaming({ name: c.name, to: e.currentTarget.value })} />
                      {nameTaken(renaming.to, c.name) && <span class="quest-deck-no">{t('lblConquestNameExistsPleasePickAnotherName')}</span>}
                      <span class="quest-deck-acts">
                        <button type="submit" class="primary" disabled={!renaming.to.trim() || nameTaken(renaming.to, c.name)}>{t('lblSave')}</button>
                        <button type="button" onClick={() => setRenaming(null)}>{t('lblCancel')}</button>
                      </span>
                    </form>
                  )
                  : (
                    <span class="quest-deck-acts">
                      <button onClick={() => setRenaming({ name: c.name, to: c.name })}>{t('lblWebConquestRename')}</button>
                      {c.name === page.current?.name
                        ? <span class="quest-is-current">✓ {t('lblWebConquestIsCurrent')}</span>
                        : <button class="primary" onClick={() => actions.conquestLoad(c.name)}>{t('lblWebConquestOpen')}</button>}
                    </span>
                  ))}
                remove={{ item: t('lblWebConquestDelete'), ask: () => t('lblWebConquestDeleteAsk'), keep: t('lblKeep'), go: c => actions.conquestDelete(c.name) }} />
            </div>
          )}
    </div>
  );
}

/** The current conquest as a row of figures. With no conquest open, it says how to open one. */
function Standing({ conquest }: { conquest?: ConquestStanding | null }) {
  if (!conquest) {
    return <section class="quest-standing none"><b>{t('lblWebConquestNone')}</b><span class="muted">{t('lblWebConquestNoneLine')}</span></section>;
  }
  const stats: [string, string | number][] = [
    [t('lblWebConquestStatProgress'), conquest.progress], [t('lblWebConquestStatEvents'), `${conquest.conquered}/${conquest.events}`],
    [t('lblWins'), conquest.wins], [t('lblLosses'), conquest.losses], [t('lblWebConquestStatShards'), conquest.shards],
    [t('lblWebConquestStatEmblems'), conquest.emblems], [t('lblWebConquestStatCards'), conquest.cards],
    [t('lblWebConquestStatPlanes'), `${conquest.planes}/${conquest.planesTotal}`],
  ];
  return (
    <section class="quest-standing">
      <header>
        <span class="quest-kicker">{t('lblWebConquestCurrent')}</span>
        <h3>{conquest.name}</h3>
        <div class="facts">
          <span class="fact">{conquest.plane} · {conquest.region}</span>
          <span class="fact" data-image={conquest.commander.image}>{t('lblWebConquestCommanderIs', conquest.commander.name)}</span>
          <span class="fact" data-image={conquest.planeswalker.image}>{t('lblWebConquestPlaneswalkerIs', conquest.planeswalker.name)}</span>
        </div>
      </header>
      <dl class="quest-stats">
        {stats.map(([name, value]) => <div key={name}><dt>{name}</dt><dd>{value}</dd></div>)}
      </dl>
    </section>
  );
}

/** How the last battle ended and what it gave. It stays until it is closed or another battle starts. A chaos battle the wheel called for is fought from here. */
function Result({ result, actions }: { result: ConquestResult; actions: Actions }) {
  const [closed, setClosed] = useState(false);
  const [busy, setBusy] = useState(false);
  if (closed && !result.chaos) return null;
  const title = result.left ? t('lblWebConquestResultLeft', result.event) : t(result.won ? 'lblWebConquestResultWon' : 'lblWebConquestResultLost', result.event);
  return (
    <section class={`quest-result conquest-result ${result.won ? 'won' : 'lost'}`}>
      <header>
        <h3>{title}</h3>
        {result.chaos
          ? <button class="primary" disabled={busy} onClick={() => { setBusy(true); actions.conquestChaos(); }}>{t(busy ? 'lblStartingBattle' : 'lblWebConquestChaosFight')}</button>
          : <button onClick={() => { setClosed(true); actions.conquestResultSeen(); }}>{t('lblOK')}</button>}
      </header>
      {result.prizes.map((p, i) => (
        <div class="quest-reward" key={i}>
          <b>{p.title}</b>
          {p.text && <p>{p.text}</p>}
          {p.cards.length > 0 && (
            <ul class="conquest-prize-cards">
              {p.cards.map((c, n) => (
                <li key={n} class={`rarity-${c.rarity}${c.shards ? ' dup' : ''}`} data-image={c.image}>
                  <img alt="" loading="lazy" src={imageUrl(c.image)} onError={hideBroken} />
                  <span class="name">{c.name}</span>
                  {c.shards > 0 && <span class="muted">{t('lblWebConquestShardsInstead', c.shards)}</span>}
                </li>
              ))}
            </ul>
          )}
        </div>
      ))}
      {result.chaos && <p class="muted conquest-start-line">{t('lblWebConquestChaosLine')}</p>}
    </section>
  );
}

const TIERS = ['common', 'uncommon', 'rare', 'mythic'];

/**
 * The current plane as the mobile app's grid: its regions from the last down to the first, each a block of events. A click on an
 * event that is conquered or beside a conquered one moves the planeswalker there, and the panel beside the map starts the battle
 * against the event the planeswalker stands on.
 */
function PlaneMap({ map, page, actions, error }: { map: ConquestMap; page: Conquests; actions: Actions; error: string | null }) {
  const [busy, setBusy] = useState(false);
  useEffect(() => setBusy(false), [error, page]);
  const here = map.here;
  const commander = page.commanders.find(c => c.selected);
  const chaos = !!page.result?.chaos;
  const at = (c: ConquestCell) => c.region === here.region && c.row === here.row && c.col === here.col;
  const rows = [...Array(map.rows).keys()].reverse();
  return (
    <section class="conquest-map">
      <div class="conquest-map-head">
        <h3 class="kicker">{t('lblWebConquestMap', map.plane)}</h3>
        <p class="muted conquest-start-line">{t('lblWebConquestMapLine')}</p>
        {map.notice && <p class="muted conquest-start-line">{map.notice}</p>}
      </div>
      <div class="conquest-map-body">
        <div class="conquest-regions">
          {map.regions.map((region, index) => ({ region, index })).reverse().map(({ region, index }) => (
            <div class={`conquest-region${map.cells.some(c => c.region === index && c.open) ? '' : ' fogged'}`} key={region.name}>
              <header><b>{region.name}</b><span class="pips"><SymbolText text={region.colors} /></span></header>
              <div class="conquest-grid" style={{ gridTemplateColumns: `repeat(${map.cols}, 1fr)`, backgroundImage: region.art ? `url("${artUrl(region.art)}")` : undefined }}>
                {rows.map(row => map.cells.filter(c => c.region === index && c.row === row).sort((a, b) => a.col - b.col).map(c => (
                  <button key={`${c.row}-${c.col}`} type="button" disabled={!c.open || chaos || at(c)}
                    class={`conquest-cell${at(c) ? ' here' : ''}${c.tier >= 0 ? ` won tier-${TIERS[Math.min(c.tier, 3)]}` : c.open ? ' open' : ' fog'}`}
                    title={at(c) ? t('lblWebConquestHere') : c.open ? t('lblWebConquestCellMove', c.event ?? '') : t('lblWebConquestCellFog')}
                    aria-label={at(c) ? `${c.event ?? ''} · ${t('lblWebConquestHere')}` : c.open ? t('lblWebConquestCellMove', c.event ?? '') : t('lblWebConquestCellFog')}
                    onClick={() => actions.conquestMove(c.region, c.row, c.col)}>
                    {c.tier >= 0 && <span class="badge" aria-hidden="true">★</span>}
                    {at(c) && <span class="walker">{t('lblWebConquestHere')}</span>}
                    {c.open && <span class="event">{c.event}</span>}
                    {c.open && c.wins + c.losses > 0 && <span class="record">{c.wins}–{c.losses}</span>}
                  </button>
                )))}
              </div>
            </div>
          ))}
        </div>
        <aside class="conquest-spot">
          <span class="quest-kicker">{here.regionName}</span>
          <h4>{here.event}</h4>
          {here.opponent && <img class="conquest-card" alt={here.opponent.name} src={imageUrl(here.opponent.image)} data-image={here.opponent.image} onError={hideBroken} />}
          <div class="facts">
            <span class="fact">{t('lblWebConquestOpponentIs', here.opponentName)}</span>
            {here.variants.map(v => <span class="fact" key={v}>{t('lblWebConquestVariant', v)}</span>)}
            <span class="fact">{t(here.conquered ? 'lblWebConquestEventConquered' : 'lblWebConquestEventNotConquered')}</span>
            <span class="fact">{t('lblWebConquestEventRecord', here.wins, here.losses)}</span>
          </div>
          {here.description && <p class="muted conquest-start-line">{here.description}</p>}
          {commander && <span class="muted conquest-start-line" data-image={commander.image}>{t('lblWebConquestCommanderIs', commander.name)}</span>}
          {commander?.problem && <span class="quest-deck-no">{commander.problem}</span>}
          <button class="primary conquest-fight" disabled={busy || chaos || !!commander?.problem}
            onClick={() => { setBusy(true); actions.conquestBattle(); }}>{t(busy ? 'lblStartingBattle' : 'lblWebConquestFight')}</button>
        </aside>
      </div>
    </section>
  );
}

/**
 * The planes the conquest can reach. An unlocked plane is travelled to, and keeps the place the planeswalker left it at. A locked
 * plane is unlocked with planeswalk emblems, and each plane costs more than the one before. The planeswalker card is chosen here too.
 */
function Planes({ travel, walker, actions, toMap }: { travel: ConquestTravel; walker: string; actions: Actions; toMap: () => void }) {
  const poor = travel.emblems < travel.cost;
  return (
    <section class="conquest-planes">
      <p class="muted conquest-start-line">{t('lblWebConquestPlanesLine', travel.cost, travel.emblems)}</p>
      <label class="gauntlet-field conquest-walker">
        <span>{t('lblPlaneswalker')}</span>
        <select value={walker} onChange={e => actions.conquestPlaneswalker(e.currentTarget.value)}>
          {travel.planeswalkers.map(c => <option key={c.name} value={c.name}>{c.name}</option>)}
        </select>
      </label>
      <ul class="quest-shop-list conquest-worlds">
        {travel.worlds.map(w => (
          <li key={w.name} class={w.current ? 'used' : undefined}>
            <span class="quest-shop-what" data-image={w.image ?? undefined}>
              <b>{w.title}</b>
              <span class="fact">{t('lblWebConquestWorldEvents', w.events)}</span>
              <span class="muted conquest-world-about" title={w.description}>{w.description}</span>
            </span>
            {w.current
              ? <span class="quest-is-current">✓ {t('lblWebConquestHere')}</span>
              : w.unlocked
                ? <button class="primary" onClick={() => { actions.conquestPlaneswalk(w.name); toMap(); }}>{t('lblWebConquestTravel')}</button>
                : <button disabled={poor} title={poor ? t('lblWebConquestNoEmblems', travel.cost, travel.emblems) : undefined}
                  onClick={() => actions.conquestPlaneswalk(w.name)}>{t('lblWebConquestUnlock', travel.cost)}</button>}
          </li>
        ))}
      </ul>
    </section>
  );
}

const RARITY_NAMES: Record<string, 'lblCommon' | 'lblUncommon' | 'lblRare' | 'lblMythic'> = {
  Common: 'lblCommon', Uncommon: 'lblUncommon', Rare: 'lblRare', MythicRare: 'lblMythic',
};
const SEARCH_WAIT_MS = 300;
const COLLECTION_PAGE = 60;

/**
 * The conquest's cards and its exile. A card the conquest does not need is exiled for shards, and an exiled card is taken back
 * for more shards than it gave. The server asks before each trade and says why a card cannot be exiled.
 */
function Collection({ held, actions }: { held: ConquestCollectionPage | null; actions: Actions }) {
  const [exiled, setExiled] = useState(false);
  const [query, setQuery] = useState('');
  const words = query.trim().toLowerCase();
  useEffect(() => {
    const timer = setTimeout(() => actions.conquestCollection(exiled, words, 0), held ? SEARCH_WAIT_MS : 0);
    return () => clearTimeout(timer);
  }, [words, exiled]);
  // An answer to an earlier search or to the other list is not shown under this one
  const page = held && held.query === words && held.exiled === exiled ? held : null;
  return (
    <section class="conquest-collection">
      {held && <p class="muted conquest-start-line">{t('lblWebConquestCollectionLine', held.exilePercent, held.retrievePercent)}</p>}
      <div class="quest-shop-tools">
        <div class="conquest-tabs small" role="tablist">
          <button role="tab" aria-selected={!exiled} onClick={() => setExiled(false)}>{t('lblCollection')}{held ? ` (${held.collection})` : ''}</button>
          <button role="tab" aria-selected={exiled} onClick={() => setExiled(true)}>{t('lblExile')}{held ? ` (${held.exile})` : ''}</button>
        </div>
        <input class="quest-name" type="search" value={query} placeholder={t('lblWebQuestShopSearch')} aria-label={t('lblWebQuestShopSearch')}
          onInput={e => setQuery(e.currentTarget.value)} />
        {held && <span class="fact">{t('lblWebConquestAetherShards', held.shards)}</span>}
      </div>
      {!page
        ? <p class="muted quest-shop-none">{t('lblWebConquestReadingChoices')}</p>
        : page.rows.length === 0
          ? <p class="muted quest-shop-none">{t(exiled && !words ? 'lblWebConquestExileEmpty' : 'lblWebQuestShopCatalogNone')}</p>
          : (
            <ul class="quest-shop-list quest-shop-catalog">
              {page.rows.map(c => (
                <li key={c.index}>
                  <span class="quest-shop-what" data-image={c.image}>
                    <b>{c.name}</b>
                    {RARITY_NAMES[c.rarity] && <span class={`quest-rarity ${c.rarity.toLowerCase()}`}>{t(RARITY_NAMES[c.rarity])}</span>}
                    <span class="muted">{c.edition}</span>
                  </span>
                  <button class={exiled ? 'primary' : undefined} disabled={exiled && page.shards < c.shards}
                    onClick={() => actions.conquestExile(exiled, c.index, c.name, words)}>
                    {t(exiled ? 'lblWebConquestRetrieveFor' : 'lblWebConquestExileFor', c.shards)}</button>
                </li>
              ))}
            </ul>
          )}
      {page && page.total > page.rows.length && (
        <button class="quest-shop-more" onClick={() => actions.conquestCollection(exiled, words, page.rows.length)}>
          {t('lblWebQuestShopShowMore', Math.min(COLLECTION_PAGE, page.total - page.rows.length))}</button>
      )}
    </section>
  );
}

const AETHER_TYPES: [string, 'lblWebConquestAetherCreature' | 'lblWebConquestAetherPermanent' | 'lblWebConquestAetherSpell'][] = [
  ['CREATURE', 'lblWebConquestAetherCreature'], ['NONCREATURE_PERMANENT', 'lblWebConquestAetherPermanent'], ['INSTANT_SORCERY', 'lblWebConquestAetherSpell'],
];
const AETHER_RARITIES = ['COMMON', 'UNCOMMON', 'RARE', 'MYTHIC'];
const AETHER_CMCS: [string, string][] = [['CMC_LOW', '0–3'], ['CMC_LOW_MID', '2–5'], ['CMC_MID_HIGH', '4–7'], ['CMC_HIGH', '6+']];

/**
 * The Aether: shards buy a random card of the plane that the conquest has not unlocked, among those the four filters let through.
 * The server answers every change of filter with the cost and the number of cards left.
 */
function Aether({ aether, actions, error }: { aether: ConquestAether | null; actions: Actions; error: string | null }) {
  const [busy, setBusy] = useState(false);
  useEffect(() => { actions.conquestAether(null, false); }, []);
  useEffect(() => setBusy(false), [aether, error]);
  if (!aether) return <p class="muted pools-wait">{t('lblWebConquestReadingChoices')}</p>;
  const now = { colors: aether.colors, type: aether.type, rarity: aether.rarity, cmc: aether.cmc };
  const ask = (change: Partial<typeof now>) => actions.conquestAether({ ...now, ...change }, false);
  const toggle = (letter: string) => ask({ colors: now.colors.includes(letter) ? now.colors.replace(letter, '') : now.colors + letter });
  const poor = aether.cost > 0 && aether.shards < aether.cost;
  const pulled = aether.pulled;
  return (
    <section class="conquest-aether">
      <p class="muted conquest-start-line">{t('lblWebConquestAetherLine')}</p>
      <div class="conquest-aether-body">
        <div class="conquest-aether-filters">
          <div class="gauntlet-field">
            <span>{t('lblWebConquestAetherColors')}</span>
            <span class="conquest-colors">
              {[...'WUBRG'].map(c => (
                <button key={c} type="button" aria-pressed={now.colors.includes(c)} aria-label={c} onClick={() => toggle(c)}><SymbolText text={`{${c}}`} /></button>
              ))}
            </span>
          </div>
          <label class="gauntlet-field">
            <span>{t('lblType')}</span>
            <select value={now.type} onChange={e => ask({ type: e.currentTarget.value })}>
              {AETHER_TYPES.map(([value, label]) => <option key={value} value={value}>{t(label)}</option>)}
            </select>
          </label>
          <label class="gauntlet-field">
            <span>{t('lblRarity')}</span>
            <select value={now.rarity} onChange={e => ask({ rarity: e.currentTarget.value })}>
              {AETHER_RARITIES.map((value, i) => <option key={value} value={value}>{aether.odds[i] ?? value}</option>)}
            </select>
          </label>
          <label class="gauntlet-field">
            <span>{t('lblCMC')}</span>
            <select value={now.cmc} onChange={e => ask({ cmc: e.currentTarget.value })}>
              {AETHER_CMCS.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
            </select>
          </label>
        </div>
        <div class="conquest-aether-pull">
          <div class="facts">
            <span class="fact">{t('lblWebConquestAetherShards', aether.shards)}</span>
            {aether.cost > 0 && <span class="fact">{t('lblWebConquestAetherCost', aether.cost)}</span>}
          </div>
          <span class="muted conquest-start-line">{t('lblWebConquestAetherCounts', aether.exact, aether.matching, aether.pool)}</span>
          {aether.matching === 0 || aether.exact === 0
            ? <span class="quest-deck-no">{t('lblWebConquestAetherNone')}</span>
            : poor && <span class="quest-deck-no">{t('lblWebConquestAetherPoor')}</span>}
          <button class="primary conquest-fight" disabled={busy || poor || aether.exact === 0 || aether.matching === 0}
            onClick={() => { setBusy(true); actions.conquestAether(now, true); }}>{t('lblWebConquestAetherPull')}</button>
          {pulled && (
            <div class={`conquest-pulled rarity-${pulled.rarity}`} data-image={pulled.image}>
              <img class="conquest-card" alt="" src={imageUrl(pulled.image)} onError={hideBroken} />
              <b>{t('lblWebConquestAetherGot', pulled.name)}</b>
            </div>
          )}
        </div>
      </div>
    </section>
  );
}

/** The conquest's commanders. Each has a deck of its own, and the battles use the commander in use. */
function Commanders({ commanders, actions }: { commanders: ConquestCommanderRow[]; actions: Actions }) {
  return (
    <section class="quest-decks conquest-commanders">
      <p class="muted conquest-start-line">{t('lblWebConquestCommandersLine')}</p>
      <ul>
        {commanders.map(c => (
          <li key={c.name} class={c.selected ? 'used' : undefined}>
            <span class="quest-deck-text" data-image={c.image}>
              <b>{c.name}</b>
              {c.origin && <span class="muted">{c.origin}</span>}
              <span class="muted">{t('lblWebConquestCommanderRecord', c.cards, c.wins, c.losses)}</span>
              {c.problem && <span class="quest-deck-no">{c.problem}</span>}
            </span>
            <span class="quest-deck-acts">
              {c.selected
                ? <span class="quest-is-current">✓ {t('lblWebConquestCommanderInUse')}</span>
                : <button disabled={!!c.problem} title={c.problem ?? undefined} onClick={() => actions.conquestCommander('select', c.name)}>{t('lblWebConquestCommanderUse')}</button>}
              <button class="primary" onClick={() => actions.conquestCommander('edit', c.name)}>{t('lblWebConquestCommanderEdit')}</button>
            </span>
          </li>
        ))}
      </ul>
    </section>
  );
}

/** One of the cards a conquest starts with, picked from a list, with its picture beside the list. */
function CardChoice({ label, cards, value, change, waiting }: {
  label: string; cards: ConquestCard[]; value: string; change: (name: string) => void; waiting: string;
}) {
  const chosen = cards.find(c => c.name === value);
  return (
    <div class="gauntlet-field">
      <span>{label}</span>
      {cards.length === 0
        ? <span class="muted">{waiting}</span>
        : (
          <div class="conquest-card-choice">
            <select aria-label={label} value={value} onChange={e => change(e.currentTarget.value)}>
              {cards.map(c => <option key={c.name} value={c.name}>{c.name}</option>)}
            </select>
            {chosen && <img class="conquest-card" alt={chosen.name} src={imageUrl(chosen.image)} data-image={chosen.image} onError={hideBroken} />}
          </div>
        )}
    </div>
  );
}

/** The new conquest form: the mobile app's three steps (plane, commander, planeswalker) and the name, on one page. */
function NewConquest({ page, choices, actions, error }: { page: Conquests; choices: ConquestChoices | null; actions: Actions; error: string | null }) {
  const [name, setName] = useState('');
  const [plane, setPlane] = useState(page.planes[0]?.name ?? '');
  const [commander, setCommander] = useState('');
  const [planeswalker, setPlaneswalker] = useState('');
  // Building the starting deck takes a moment. Until the answer or an error comes back, a second click would start a second conquest
  const [busy, setBusy] = useState(false);
  useEffect(() => setBusy(false), [error, page]);
  // The server's lists follow the plane and then the commander. An answer for an earlier choice is not shown
  const forPlane = choices && choices.plane === plane ? choices : null;
  const commanders = forPlane?.commanders ?? [];
  const planeswalkers = forPlane && forPlane.commander === commander ? forPlane.planeswalkers : [];
  useEffect(() => { if (plane) actions.conquestChoices(plane, null); }, [plane]);
  useEffect(() => {
    if (commanders.length && !commanders.some(c => c.name === commander)) setCommander(commanders[0].name);
  }, [forPlane]);
  useEffect(() => { if (plane && commander && commanders.some(c => c.name === commander)) actions.conquestChoices(plane, commander); }, [commander]);
  useEffect(() => {
    if (planeswalkers.length && !planeswalkers.some(c => c.name === planeswalker)) setPlaneswalker(planeswalkers[0].name);
  }, [forPlane]);
  const about = page.planes.find(p => p.name === plane);
  const taken = page.saved.some(c => c.name.toLowerCase() === name.trim().toLowerCase());
  const ready = !!name.trim() && !taken && !busy && commanders.some(c => c.name === commander) && planeswalkers.some(c => c.name === planeswalker);
  const start = () => { setBusy(true); actions.conquestNew({ name: name.trim(), plane, commander, planeswalker }); };
  return (
    <form class="setup gauntlet-setup quest-setup conquest-setup" onSubmit={e => { e.preventDefault(); if (ready) start(); }}>
      <label class="gauntlet-field">
        <span>{t('lblConquestName')}</span>
        <input class="quest-name" value={name} maxLength={LONGEST_NAME} autocomplete="off" onInput={e => setName(e.currentTarget.value)} />
      </label>
      {taken && <p class="limited-error">{t('lblConquestNameExistsPleasePickAnotherName')}</p>}
      <div class="gauntlet-field">
        <span>{t('lblWebConquestPlane')}</span>
        <div class="quest-choice">
          <select aria-label={t('lblWebConquestPlane')} value={plane} onChange={e => setPlane(e.currentTarget.value)}>
            {page.planes.map(p => <option key={p.name} value={p.name}>{p.title}</option>)}
          </select>
          {about && <span class="muted conquest-plane-about">{about.description}</span>}
        </div>
      </div>
      <CardChoice label={t('lblWebConquestCommander')} cards={commanders} value={commander} change={setCommander} waiting={t('lblWebConquestReadingChoices')} />
      <CardChoice label={t('lblWebConquestPlaneswalker')} cards={planeswalkers} value={planeswalker} change={setPlaneswalker}
        waiting={t('lblWebConquestReadingChoices')} />
      <p class="muted conquest-start-line">{t('lblWebConquestStartLine')}</p>
      <div class="opp-foot">
        <button type="submit" class="primary" disabled={!ready}>{t(busy ? 'lblWebConquestStarting' : 'lblWebConquestStart')}</button>
      </div>
    </form>
  );
}
