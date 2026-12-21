// The accounts (Forja-Mágica): who this browser is logged in as, a change of its own password, and, for the server's own machine or an
// admin account, the friends' accounts. Kept in its own file so that syncing with upstream touches as little as possible.

import { useEffect, useState } from 'preact/hooks';
import type { Actions } from '../actions';
import type { Model } from '../model';
import type { AccountRow } from '../protocol';
import { OptionsDialog } from '../options';
import { ICONS, Icon } from '../icons';
import { changeUi } from '../ui';
import { t } from '../text';

/** The shortest password the server takes. Checked here too, so a short one is pointed out before it is sent. */
const MIN_PASSWORD = 6;
const MAX_NAME = 24;

/** The button that opens the accounts dialog. It names the account this browser is logged in to. */
export function AccountButton({ model }: { model: Model }) {
  if (!model.account && !model.manageAccounts) return null;
  const label = model.account ? t('lblWebAccountYou', model.account) : t('lblWebAccountsTitle');
  return (
    <button class="account-button" title={label} aria-label={label} onClick={() => changeUi(u => { u.accountsOpen = true; })}>
      <Icon d={model.manageAccounts ? ICONS.users : ICONS.user} />
      {model.account && <span>{model.account}</span>}
    </button>
  );
}

export function AccountsDialog({ model, actions, close }: { model: Model; actions: Actions; close: () => void }) {
  useEffect(() => { if (model.manageAccounts) actions.accountsList(); }, [model.manageAccounts]);
  return (
    <OptionsDialog title={t('lblWebAccountsTitle')} kind="accounts" close={close}>
      <Mine model={model} actions={actions} />
      {model.manageAccounts && <Friends model={model} actions={actions} />}
    </OptionsDialog>
  );
}

/** The account this browser is logged in to: a change of password and the way out. A browser with no login gets the way in. */
function Mine({ model, actions }: { model: Model; actions: Actions }) {
  const [current, setCurrent] = useState('');
  const [next, setNext] = useState('');
  const [again, setAgain] = useState('');
  const problem = next && next.length < MIN_PASSWORD ? t('lblWebAccountPasswordShort', MIN_PASSWORD)
    : again && again !== next ? t('lblWebAccountPasswordsDiffer') : '';
  if (!model.account) {
    return (
      <section class="account-mine">
        <h4>{t('lblWebAccountMine')}</h4>
        <p class="hint">{t('lblWebAccountNotLoggedInHint')}</p>
        <a class="button" href="/login">{t('lblWebLoginSubmit')}</a>
      </section>
    );
  }
  const change = (e: Event) => {
    e.preventDefault();
    if (problem || !current || !next) return;
    actions.accountPassword(current, next);
    setCurrent(''); setNext(''); setAgain('');
  };
  return (
    <section class="account-mine">
      <h4>{t('lblWebAccountMine')}</h4>
      <div class="account-who">
        <Icon d={ICONS.user} />
        <b>{model.account}</b>
        {/* A plain form, so the server can clear the login's cookie, which no script can read */}
        <form method="post" action="/logout"><button type="submit">{t('lblWebAccountLogOut')}</button></form>
      </div>
      <form class="account-form" onSubmit={change}>
        <b>{t('lblWebAccountChangePassword')}</b>
        <input type="password" autocomplete="current-password" placeholder={t('lblWebAccountCurrentPassword')} aria-label={t('lblWebAccountCurrentPassword')}
          value={current} onInput={e => setCurrent(e.currentTarget.value)} maxLength={128} />
        <input type="password" autocomplete="new-password" placeholder={t('lblWebAccountNewPassword')} aria-label={t('lblWebAccountNewPassword')}
          value={next} onInput={e => setNext(e.currentTarget.value)} maxLength={128} />
        <input type="password" autocomplete="new-password" placeholder={t('lblWebAccountRepeatPassword')} aria-label={t('lblWebAccountRepeatPassword')}
          value={again} onInput={e => setAgain(e.currentTarget.value)} maxLength={128} />
        {problem && <p class="hint bad">{problem}</p>}
        <button class="primary" type="submit" disabled={!!problem || !current || !next || again !== next}>{t('lblWebAccountSave')}</button>
      </form>
    </section>
  );
}

/** Every account, with a way to add one. The first account made is an admin, so it can manage the others from any machine. */
function Friends({ model, actions }: { model: Model; actions: Actions }) {
  const [name, setName] = useState('');
  const [password, setPassword] = useState('');
  const [admin, setAdmin] = useState(false);
  const rows = model.accountList?.accounts ?? [];
  const first = model.accountList !== null && rows.length === 0;
  const problem = password && password.length < MIN_PASSWORD ? t('lblWebAccountPasswordShort', MIN_PASSWORD) : '';
  const create = (e: Event) => {
    e.preventDefault();
    if (!name.trim() || problem || !password) return;
    actions.accountCreate(name.trim(), password, admin || first);
    setName(''); setPassword(''); setAdmin(false);
  };
  return (
    <section class="account-friends">
      <h4>{t('lblWebAccountFriends')}</h4>
      <p class="hint">{t(first ? 'lblWebAccountFirstHint' : 'lblWebAccountFriendsHint')}</p>
      {rows.length > 0 && (
        <ul class="account-list">
          {rows.map(row => <Row key={row.name} row={row} actions={actions} />)}
        </ul>
      )}
      <form class="account-form" onSubmit={create}>
        <b>{t('lblWebAccountNew')}</b>
        <input autocomplete="off" placeholder={t('lblWebLoginName')} aria-label={t('lblWebLoginName')} value={name}
          onInput={e => setName(e.currentTarget.value)} maxLength={MAX_NAME} />
        <input type="password" autocomplete="new-password" placeholder={t('lblWebLoginPassword')} aria-label={t('lblWebLoginPassword')}
          value={password} onInput={e => setPassword(e.currentTarget.value)} maxLength={128} />
        {!first && (
          <label class="account-check">
            <input type="checkbox" checked={admin} onChange={e => setAdmin(e.currentTarget.checked)} />
            {t('lblWebAccountAdminBox')}
          </label>
        )}
        {problem && <p class="hint bad">{problem}</p>}
        <button class="primary" type="submit" disabled={!name.trim() || !password || !!problem}>{t('lblWebAccountCreate')}</button>
      </form>
    </section>
  );
}

/** One account: its name, whether it is an admin, and its buttons. Removing asks a second press, because it logs the friend out. */
function Row({ row, actions }: { row: AccountRow; actions: Actions }) {
  const [resetting, setResetting] = useState(false);
  const [password, setPassword] = useState('');
  const [removing, setRemoving] = useState(false);
  const since = new Date(row.created).toLocaleDateString();
  return (
    <li class="account-row">
      <div class="account-line">
        <Icon d={row.admin ? ICONS.crown : ICONS.user} />
        <b>{row.name}</b>
        {row.you && <span class="tag">{t('lblWebAccountThisIsYou')}</span>}
        {row.admin && <span class="tag">{t('lblWebAccountAdmin')}</span>}
        <span class="since">{t('lblWebAccountSince', since)}</span>
      </div>
      <div class="account-buttons">
        <button onClick={() => setResetting(!resetting)} aria-expanded={resetting}>{t('lblWebAccountResetPassword')}</button>
        <button onClick={() => actions.accountAdmin(row.name, !row.admin)}>{t(row.admin ? 'lblWebAccountTakeAdmin' : 'lblWebAccountGiveAdmin')}</button>
        {!row.you && (removing
          ? <button class="danger" onClick={() => { setRemoving(false); actions.accountRemove(row.name); }}>{t('lblWebAccountRemoveSure')}</button>
          : <button onClick={() => setRemoving(true)}>{t('lblWebAccountRemove')}</button>)}
      </div>
      {resetting && (
        <form class="account-form inline" onSubmit={e => {
          e.preventDefault();
          if (password.length < MIN_PASSWORD) return;
          actions.accountReset(row.name, password);
          setPassword(''); setResetting(false);
        }}>
          <input type="password" autocomplete="new-password" placeholder={t('lblWebAccountNewPassword')} aria-label={t('lblWebAccountNewPassword')}
            value={password} onInput={e => setPassword(e.currentTarget.value)} maxLength={128} />
          <button class="primary" type="submit" disabled={password.length < MIN_PASSWORD}>{t('lblWebAccountSave')}</button>
        </form>
      )}
    </li>
  );
}
