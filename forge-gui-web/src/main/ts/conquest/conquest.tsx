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
import type { ConquestCard, ConquestChoices, ConquestCommanderRow, ConquestStanding, Conquests } from '../protocol';
import { t } from '../text';

const LONGEST_NAME = 40;

export function ConquestPage({ model, actions }: { model: Model; actions: Actions }) {
  const [creating, setCreating] = useState(false);
  const [renaming, setRenaming] = useState<{ name: string; to: string } | null>(null);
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
              {page.current && <Commanders commanders={page.commanders} actions={actions} />}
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
      <p class="quest-soon">{t('lblWebConquestSoon')}</p>
    </section>
  );
}

/** The conquest's commanders. Each has a deck of its own, and the battles use the commander in use. */
function Commanders({ commanders, actions }: { commanders: ConquestCommanderRow[]; actions: Actions }) {
  return (
    <section class="quest-decks conquest-commanders">
      <h3 class="kicker">{t('lblWebConquestCommanders', commanders.length)}</h3>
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
