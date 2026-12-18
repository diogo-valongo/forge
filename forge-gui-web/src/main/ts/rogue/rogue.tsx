// The Rogue Commander page (Forja-Mágica): the player's progress, the run in progress, the commanders a new run can start with, and
// the past runs. What the mode asks the player is drawn in the page's place. It is drawn in the Limited page's place, like the
// Quest page, and shares that page's styles. The server side is forge.web.rogue.

import { useEffect, useState } from 'preact/hooks';
import { BackButton, backStep, HeadControls, PageHeader, PhoneHead, SetupHead } from '../header';
import { isPortrait } from '../form';
import { changeUi } from '../ui';
import { useTwoPress } from '../hooks';
import { hideBroken, imageUrl } from '../images';
import type { Actions } from '../actions';
import type { Model } from '../model';
import type { RogueAetherView, RogueCommanderRow, RogueHistoryRow, RogueMapView, RogueNode, RogueQuestion, RogueRunRow, RogueStanding, Rogues } from '../protocol';
import type { TextKey } from '../text';
import { t } from '../text';

export function RoguePage({ model, actions }: { model: Model; actions: Actions }) {
  const page = model.rogue;
  const leave = () => { changeUi(u => { u.menuChoice = null; }); actions.rogueLeave(); };
  const [tab, setTab] = useState<'run' | 'aether' | 'history'>('run');
  const trail = [{ label: t('lblStart'), go: leave }, { label: t('lblRogueCommander') }];
  return (
    <div class="limited-page quest-page rogue-page">
      {isPortrait()
        ? <PhoneHead back={backStep(trail)} title={t('lblRogueCommander')} />
        : (
          <PageHeader class="limited-head">
            <div class="head-right">
              <HeadControls />
              <BackButton trail={trail} />
            </div>
          </PageHeader>
        )}
      <SetupHead trail={trail} title={t('lblRogueCommander')} sub={t('lblWebRogueIntro')} />
      {model.error && <p class="limited-error">{model.error}</p>}
      {!page
        ? <p class="muted pools-wait">{t('lblWebRogueReading')}</p>
        : page.question
          ? <div class="setup quest-body"><Question key={page.question.id} question={page.question} actions={actions} /></div>
          : (
            <div class="setup quest-body">
              <Standing standing={page.standing} />
              <div class="conquest-tabs" role="tablist">
                <button role="tab" aria-selected={tab === 'run'} onClick={() => setTab('run')}>{t('lblWebRogueTabRun')}</button>
                <button role="tab" aria-selected={tab === 'aether'} onClick={() => setTab('aether')}>{t('lblRogueAether')}</button>
                <button role="tab" aria-selected={tab === 'history'} onClick={() => setTab('history')}>{t('lblWebRogueTabHistory')}</button>
              </div>
              {page.busy && <p class="muted pools-wait">{t('lblWebRogueWorking')}</p>}
              {tab === 'run' && <>
                {page.run && <Run run={page.run} map={page.map ?? null} busy={page.busy} actions={actions} />}
                {page.run && page.map && <PathMap map={page.map} busy={page.busy} actions={actions} />}
                <NewRun page={page} actions={actions} />
              </>}
              {tab === 'aether' && <Aether aether={page.aether} busy={page.busy} actions={actions} />}
              {tab === 'history' && (page.history.length > 0 ? <History rows={page.history} /> : <p class="muted">{t('lblWebRogueNoHistory')}</p>)}
            </div>
          )}
    </div>
  );
}

function Standing({ standing }: { standing: RogueStanding }) {
  const stats: [string, string | number][] = [
    [t('lblWebRogueStatStarted'), standing.started], [t('lblWebRogueStatCompleted'), standing.completed], [t('lblWebRogueStatWon'), standing.won],
    [t('lblWebRogueStatMatches'), `${standing.matchesWon}/${standing.matchesWon + standing.matchesLost}`],
    [t('lblWebRogueStatEchoes'), standing.echoes], [t('lblWebRogueStatSparks'), standing.sparks], [t('lblWebRogueStatTime'), standing.playtime],
    [t('lblRogueDescension'), standing.descension ? t('lblWebRogueOpen') : t('lblWebRogueClosed')],
  ];
  return (
    <section class="quest-standing">
      <header><span class="quest-kicker">{t('lblWebRogueProgress')}</span></header>
      <dl class="quest-stats">
        {stats.map(([name, value]) => <div key={name}><dt>{name}</dt><dd>{value}</dd></div>)}
      </dl>
    </section>
  );
}

/** The run in progress as a row of figures, with the button that abandons it. */
function Run({ run, map, busy, actions }: { run: RogueRunRow; map: RogueMapView | null; busy: boolean; actions: Actions }) {
  // Counted in the path's stages, as the map under it is
  const here = map?.nodes.find(n => n.here);
  const [armed, press] = useTwoPress();
  return (
    <section class="quest-standing rogue-run">
      {run.image && <img class="rogue-face" alt="" src={imageUrl(run.image)} data-image={run.image} onError={hideBroken} />}
      <div class="rogue-run-text">
        <header>
          <span class="quest-kicker">{t('lblWebRogueRunNow')}</span>
          <h3>{run.commander}</h3>
        </header>
        <div class="facts">
          <span class="fact">{t('lblRogueLifeTotal', run.life, run.maxLife)}</span>
          <span class="fact">{t('lblRogueGoldTotal', run.gold)}</span>
          <span class="fact">{t('lblWebRogueDeckCards', run.cards)}</span>
          <span class="fact">{here && map ? t('lblWebRogueNodes', here.row + 1, map.rows) : t('lblWebRogueNodes', run.node, run.nodes)}</span>
          {run.descension > 0 && <span class="fact">{t('lblRogueDescensionLevel', run.descension)}</span>}
          <span class="fact">{run.time}</span>
        </div>
        <span class="quest-deck-acts">
          <button class={armed ? 'danger' : ''} disabled={busy} onClick={press(() => actions.rogueAbandon())}>
            {armed ? t('lblWebRogueAbandonSure') : t('lblRogueAbandonRun')}
          </button>
        </span>
      </div>
    </section>
  );
}

/**
 * The run's path, from the next stages at the top to the ones behind. The run's own stage is open: its node is entered from
 * here, and where the path forks another node of the stage can be picked first.
 */
function PathMap({ map, busy, actions }: { map: RogueMapView; busy: boolean; actions: Actions }) {
  const here = map.nodes.find(n => n.here);
  const rows: RogueNode[][] = [];
  for (const node of map.nodes) (rows[node.row] ??= []).push(node);
  const from = here ? here.row : 0;
  // The stage the run is on comes first, then what lies ahead; the stages behind are folded into one line
  const ahead = rows.map((nodes, row) => ({ nodes, row })).filter(r => r.nodes && r.row >= from);
  return (
    <section class="rogue-map">
      <h3 class="kicker">{t('lblWebRogueMap')}</h3>
      <div class="rogue-map-acts">
        <button class="primary" disabled={busy || !here} onClick={() => actions.rogueEnter()}>{map.enter}</button>
        {map.rerolls > 0 && (
          <button disabled={busy || !map.canReroll} title={map.rerollText ?? undefined} onClick={() => actions.rogueReroll()}>
            {t('lblWebRogueRerollPlane', map.rerolls)}
          </button>
        )}
      </div>
      <ol class="rogue-rows">
        {ahead.map(({ nodes, row }) => (
          <li key={row} class={row === from ? 'now' : ''}>
            <span class="rogue-row-name">{t('lblWebRogueStage', row + 1)}</span>
            <div class="rogue-row-nodes">
              {nodes.sort((a, b) => a.col - b.col).map(n => <Node key={n.index} node={n} busy={busy} actions={actions} />)}
            </div>
          </li>
        ))}
      </ol>
    </section>
  );
}

/**
 * The Aether: Echoes build Aetherworks and raise their rank, and Aether Energy limits how many are switched on. What is built
 * here counts for every run started afterwards.
 */
function Aether({ aether, busy, actions }: { aether: RogueAetherView; busy: boolean; actions: Actions }) {
  const [armed, press] = useTwoPress();
  const built = aether.works.some(w => w.rank > 0);
  const next = aether.upgrade;
  return (
    <section class="rogue-aether">
      <p class="muted">{t('lblWebRogueAetherIntro')}</p>
      <div class="facts">
        <span class="fact">{t('lblWebRogueAetherEchoes', aether.echoes)}</span>
        <span class="fact">{t('lblWebRogueAetherSparks', aether.sparks)}</span>
        <span class="fact">{t('lblRogueAetherEnergyLabel')}: {aether.energy}/{aether.slots}</span>
        <span class="fact">{t('lblWebRogueAetherLevel', aether.level, aether.levels)}</span>
      </div>
      <ul class="rogue-works">
        {aether.works.map(w => (
          <li key={w.id} class={w.locked ? 'locked' : w.active ? 'on' : ''}>
            <header>
              <b>{w.name}</b>
              {w.active && <span class="quest-is-current">{t('lblRogueActiveAetherwork')}</span>}
            </header>
            <span class="muted">{w.locked ? t('lblWebRogueAetherNeedsUpgrade') : t('lblRogueRank', w.rank, w.maxRank)}</span>
            <p>{w.text}</p>
            {!w.locked && (
              <span class="quest-deck-acts">
                <button class="primary" disabled={busy || w.cost == null || !w.affordable} onClick={() => actions.rogueAether('build', w.id)}>
                  {w.cost == null ? t('lblRogueMaxRank') : w.rank === 0 ? t('lblRogueBuildCost', w.cost) : t('lblRogueUpgradeCost', w.cost)}
                </button>
                {w.rank > 0 && (
                  <button disabled={busy || !w.canToggle} onClick={() => actions.rogueAether('toggle', w.id)}>
                    {w.active ? t('lblRogueSwitchOff') : t('lblRogueSwitchOn')}
                  </button>
                )}
              </span>
            )}
          </li>
        ))}
      </ul>
      {next
        ? (
          <div class="rogue-upgrade">
            <div>
              <b>{next.name}</b>
              <p class="muted">{next.text}</p>
            </div>
            <button class="primary" disabled={busy || !next.affordable} onClick={() => actions.rogueAether('upgrade')}>
              {t('lblWebRogueAetherUpgradeCost', next.sparks, next.echoes)}
            </button>
          </div>
        )
        : !aether.upgrades && <p class="muted">{t('lblWebRogueAetherUpgradesClosed')}</p>}
      {built && (
        <span class="quest-deck-acts">
          <button class={armed ? 'danger' : ''} disabled={busy} title={t('lblWebRogueAetherResetHint')} onClick={press(() => actions.rogueAether('reset'))}>
            {armed ? t('lblWebRogueAetherResetSure') : t('lblRogueResetAether')}
          </button>
        </span>
      )}
    </section>
  );
}

/** Named one by one: only the texts a source file names are sent to the browser. */
const KINDS: Record<string, TextKey> = {
  NORMAL: 'lblWebRogueKindNORMAL', ELITE: 'lblWebRogueKindELITE', BOSS: 'lblWebRogueKindBOSS', SANCTUM: 'lblWebRogueKindSANCTUM',
  BAZAAR: 'lblWebRogueKindBAZAAR', EVENT: 'lblWebRogueKindEVENT', CHEST: 'lblWebRogueKindCHEST',
};

function Node({ node, busy, actions }: { node: RogueNode; busy: boolean; actions: Actions }) {
  const plane = node.kind === 'NORMAL' || node.kind === 'ELITE' || node.kind === 'BOSS';
  const kind = t(KINDS[node.kind] ?? 'lblWebRogueKindNORMAL');
  const name = !plane ? kind : node.hidden ? t('lblWebRogueUnknown') : node.name ?? node.foe ?? kind;
  return (
    <div class={`rogue-node kind-${node.kind}${node.here ? ' here' : ''}${node.done ? ' done' : ''}${node.hidden ? ' hidden' : ''}`} data-image={node.image ?? undefined}>
      <span class="quest-kicker">{plane && node.kind !== 'NORMAL' ? kind : plane ? t('lblWebRogueKindNORMAL') : ' '}</span>
      <b>{name}</b>
      {plane && !node.hidden && node.foe && <span class="muted">{node.foe}</span>}
      {plane && !node.hidden && (
        <span class="muted">
          {[t('lblWebRogueNodeLife', node.life), node.gold > 0 ? t('lblWebRogueNodeGold', node.gold) : null,
            node.wrathful + node.cursed > 0 ? t('lblWebRogueMarks', node.wrathful, node.cursed) : null].filter(Boolean).join(' · ')}
        </span>
      )}
      {node.here && <span class="quest-is-current">{t('lblWebRogueHere')}</span>}
      {node.open && <button disabled={busy} onClick={() => actions.rogueSelect(node.index)}>{t('lblWebRogueGoHere')}</button>}
    </div>
  );
}

/** The commanders a run can start with. One is picked from the grid and started from the panel beside it. */
function NewRun({ page, actions }: { page: Rogues; actions: Actions }) {
  const open = page.roster.filter(c => c.unlocked);
  const [name, setName] = useState(open[0]?.name ?? '');
  const [level, setLevel] = useState(0);
  const chosen = page.roster.find(c => c.name === name && c.unlocked) ?? open[0];
  useEffect(() => setLevel(0), [name]);
  const levels = chosen && page.standing.descension ? Math.min(chosen.descension, page.standing.levels) : 0;
  return (
    <section class="rogue-new">
      <h3 class="kicker">{t('lblRogueNewRun')}</h3>
      <div class="rogue-new-body">
        <ul class="rogue-roster">
          {page.roster.map(c => (
            <li key={c.name}>
              <button type="button" class={`rogue-commander${c.name === chosen?.name ? ' on' : ''}${c.unlocked ? '' : ' locked'}`} disabled={!c.unlocked}
                aria-pressed={c.name === chosen?.name} title={c.unlocked ? c.commander : c.unlock ?? t('lblRogueLocked')} onClick={() => setName(c.name)}>
                {c.image && <img alt="" loading="lazy" src={imageUrl(c.image)} onError={hideBroken} />}
                <b>{c.unlocked ? c.name : t('lblRogueLockedCommander')}</b>
                <span class="muted">{c.unlocked ? (c.wins > 0 ? t('lblWebRogueWins', c.wins) : c.theme ?? '') : c.unlock ?? ''}</span>
              </button>
            </li>
          ))}
        </ul>
        {chosen && <Chosen commander={chosen} levels={levels} level={level} setLevel={setLevel} page={page} actions={actions} />}
      </div>
    </section>
  );
}

function Chosen({ commander, levels, level, setLevel, page, actions }: {
  commander: RogueCommanderRow; levels: number; level: number; setLevel: (level: number) => void; page: Rogues; actions: Actions;
}) {
  return (
    <aside class="rogue-chosen">
      {commander.image && <img class="conquest-card" alt={commander.commander} src={imageUrl(commander.image)} data-image={commander.image} onError={hideBroken} />}
      <div class="rogue-chosen-text">
        <h3>{commander.name}</h3>
        <span class="muted">{commander.commander}</span>
        {commander.theme && <p class="rogue-theme">{commander.theme}</p>}
        {commander.description && <p class="muted rogue-about">{commander.description}</p>}
        <div class="facts">
          <span class="fact">{t('lblWebRogueDeckCards', commander.cards)}</span>
          {commander.wins > 0 && <span class="fact">{t('lblWebRogueWins', commander.wins)}</span>}
        </div>
        {levels > 0 && (
          <label class="rogue-level">
            <span>{t('lblRogueDescension')}</span>
            <select value={String(level)} onChange={e => setLevel(Number(e.currentTarget.value))}>
              {Array.from({ length: levels + 1 }, (_, i) => <option key={i} value={String(i)}>{i === 0 ? t('lblWebRogueNoDescension') : t('lblWebRogueLevel', i)}</option>)}
            </select>
          </label>
        )}
        {page.run && <span class="muted rogue-note">{t('lblWebRogueReplaces')}</span>}
        <button class="primary rogue-begin" disabled={page.busy} onClick={() => actions.rogueBegin(commander.name, level)}>{t('lblRogueStartNewRun')}</button>
      </div>
    </aside>
  );
}

function History({ rows }: { rows: RogueHistoryRow[] }) {
  return (
    <section class="rogue-history">
      <h3 class="kicker">{t('lblRogueHistory')}</h3>
      <ul class="quest-shop-list">
        {rows.map((r, i) => (
          <li key={i}>
            <span class="quest-shop-what">
              <b>{r.commander}</b>
              <span class="muted">{[r.outcome, r.detail, r.descension > 0 ? t('lblRogueDescensionLevel', r.descension) : null].filter(Boolean).join(' · ')}</span>
            </span>
            <span class="muted rogue-when">{[r.when, r.time].filter(Boolean).join(' · ')}</span>
          </li>
        ))}
      </ul>
    </section>
  );
}

/** What the mode asks: a text, sometimes said by someone, with choices to pick from, cards to pick among, and buttons. */
function Question({ question, actions }: { question: RogueQuestion; actions: Actions }) {
  const [picks, setPicks] = useState<number[]>([]);
  const [sent, setSent] = useState(false);
  const picking = question.max > 0;
  // A shop: the cards picked are paid for with the run's gold
  const gold = question.gold ?? null;
  const total = picks.reduce((sum, i) => sum + (question.cards[i]?.price ?? 0), 0);
  const enough = !picking || (picks.length >= question.min && picks.length <= question.max && (gold === null || total <= gold));
  const answer = (button: number) => { setSent(true); actions.rogueAnswer(question.id, button, picks); };
  const affords = (i: number) => gold === null || total + (question.cards[i]?.price ?? 0) <= gold;
  const toggle = (i: number) => setPicks(picks.includes(i) ? picks.filter(p => p !== i) : picks.length < question.max && affords(i) ? [...picks, i] : picks);
  return (
    <section class="rogue-question" role="dialog" aria-label={question.title}>
      <header>
        {question.speaker && question.speaker !== question.title && <span class="quest-kicker">{question.speaker}</span>}
        <h3>{question.title}</h3>
      </header>
      {question.text && <p class="rogue-says">{question.text}</p>}
      {question.cards.length > 0 && (
        <ul class={gold === null ? 'conquest-prize-cards rogue-cards' : 'conquest-prize-cards rogue-cards rogue-shop'}>
          {question.cards.map((c, i) => (
            <li key={i} class={picks.includes(i) ? 'on' : picking && !affords(i) ? 'dear' : ''} data-image={c.image} title={c.text ?? undefined}
              onClick={picking ? () => toggle(i) : undefined}>
              <img alt="" loading="lazy" src={imageUrl(c.image)} onError={hideBroken} />
              {c.tag && <span class="quest-kicker">{c.tag}</span>}
              <span>{c.name}</span>
              {c.text && <span class="muted rogue-card-text">{c.text}</span>}
              {c.price != null && (
                <span class="rogue-price">
                  {c.was != null && <s>{c.was}</s>}{t('lblRogueBazaarCost', c.price)}
                </span>
              )}
            </li>
          ))}
        </ul>
      )}
      {question.choices.length > 0 && (
        <ul class="rogue-choices">
          {question.choices.map((c, i) => (
            <li key={i}>
              <button type="button" disabled={sent || !c.enabled} onClick={() => answer(i)}>
                <b>{c.label}</b>
                {c.text && <span class="muted">{c.text}</span>}
              </button>
            </li>
          ))}
        </ul>
      )}
      {gold !== null && <p class={total > gold ? 'rogue-total over' : 'rogue-total'}>{t('lblWebRogueBazaarTotal', total, gold)}</p>}
      <footer class="quest-deck-acts">
        {question.buttons.map((label, i) => (
          <button key={i} type="button" class={i === 0 ? 'primary' : ''} disabled={sent || (i === 0 && !enough)}
            onClick={() => answer(question.choices.length + i)}>{label}</button>
        ))}
      </footer>
    </section>
  );
}
