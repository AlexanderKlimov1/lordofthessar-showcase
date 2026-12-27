import { useEffect, useMemo, useState } from 'react';

import { gameApi, GameApiError } from '../../api/client';
import type { Issue, IssueFile } from '../../api/types';
import { locale, t, useT, type Key } from '../../i18n';
import { readAccount } from '../../state/session';
import { ActionError } from '../feedback/ActionError';
import { TierMark } from '../TierMark';
import { FILE_ACCEPT, ISSUE_PRIORITIES, IssueForm, MAX_FILE_BYTES, MAX_FILES, readAsDataUrl } from './IssueForm';

/** Статусы — как `IssueService.STATUSES` на сервере. */
const STATUSES = ['OPEN', 'IN_PROGRESS', 'DONE', 'REJECTED'];

/** Номер задачи из адреса `/issues/42`; пусто — список. */
const numberFromPath = (): number | null => {
  const found = /^\/issues\/(\d+)/.exec(window.location.pathname);
  return found ? Number(found[1]) : null;
};

const PRIORITY_CLASS: Record<string, string> = {
  BLOCKER: 'text-danger',
  HIGH: 'text-warn',
  MEDIUM: 'text-ink',
  LOW: 'text-ink-dim',
};

/**
 * Трекер задач и ошибок — страница `/issues` (25.10.2026, решение хозяина проекта: «упрощённая Jira»). Список с
 * отбором по статусу и виду, карточка задачи по щелчку (её номер — в адресе, ссылкой можно поделиться), новая задача
 * — той же формой, что и из игры. Приоритет и статус меняют те, кто разбирает задачи; файлы прикладывает автор и они
 * же; удаляет задачу только администратор.
 */
export function IssuesPage() {
  useT();
  const [issues, setIssues] = useState<Issue[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [opened, setOpened] = useState<number | null>(numberFromPath());
  const [creating, setCreating] = useState(false);
  const [status, setStatus] = useState<string>('ACTIVE');
  const [kind, setKind] = useState<string>('ALL');
  const [mine, setMine] = useState(false);
  const me = readAccount()?.account;

  const reload = () => {
    gameApi.issues().then(setIssues).catch((cause: unknown) => {
      setIssues([]);
      setError(cause instanceof GameApiError ? cause.message : t('issues.listFailed'));
    });
  };
  useEffect(reload, []);
  useEffect(() => {
    const back = () => setOpened(numberFromPath());
    window.addEventListener('popstate', back);
    return () => window.removeEventListener('popstate', back);
  }, []);

  const open = (id: number | null) => {
    window.history.pushState(null, '', id === null ? '/issues' : `/issues/${id}`);
    setOpened(id);
  };

  const shown = useMemo(() => (issues ?? []).filter((issue) =>
    (status === 'ALL' || (status === 'ACTIVE' ? issue.status === 'OPEN' || issue.status === 'IN_PROGRESS' : issue.status === status))
    && (kind === 'ALL' || issue.kind === kind)
    && (!mine || issue.authorId === me?.id)), [issues, status, kind, mine, me?.id]);

  return (
    <div className="fixed inset-0 overflow-y-auto bg-space-950 px-4 py-4 text-14 text-ink">
      <div className="mx-auto max-w-6xl">
        <header className="mb-4 flex flex-wrap items-baseline gap-x-6 gap-y-2">
          <h1 className="text-22 uppercase tracking-[0.25em] text-ink-bright">{t('issues.title')}</h1>
          <a className="link" href="/">{t('issues.toGame')}</a>
          <span className="ml-auto text-ink-dim">{me?.name}<TierMark tier={me?.role === 'ADMIN' ? 'FOUNDER' : me?.tier} /></span>
          {opened === null && !creating ? (
            <button type="button" className="rounded border border-space-600 bg-space-900 px-3 py-1 hover:border-accent hover:text-accent"
                    onClick={() => setCreating(true)}>
              {t('issues.new')}
            </button>
          ) : null}
        </header>

        {creating ? (
          <div className="mb-6 flex justify-center">
            <IssueForm page onClose={() => setCreating(false)} onCreated={(issue) => {
              reload();
              setCreating(false);
              open(issue.id);
            }} />
          </div>
        ) : null}

        {opened !== null ? (
          <IssueCard id={opened} onBack={() => open(null)} onChanged={reload} />
        ) : (
          <>
            <div className="mb-3 flex flex-wrap items-center gap-x-4 gap-y-2">
              <select className="field" value={status} aria-label={t('issues.col.status')}
                      onChange={(event) => setStatus(event.target.value)}>
                <option value="ACTIVE">{t('issues.filter.active')}</option>
                <option value="ALL">{t('issues.filter.all')}</option>
                {STATUSES.map((one) => <option key={one} value={one}>{t(`issues.status.${one}` as Key)}</option>)}
              </select>
              <select className="field" value={kind} aria-label={t('issues.kind')}
                      onChange={(event) => setKind(event.target.value)}>
                <option value="ALL">{t('issues.filter.allKinds')}</option>
                <option value="BUG">{t('issues.kind.BUG')}</option>
                <option value="TASK">{t('issues.kind.TASK')}</option>
              </select>
              <label className="flex items-center gap-1">
                <input type="checkbox" checked={mine} onChange={(event) => setMine(event.target.checked)} />
                {t('issues.filter.mine')}
              </label>
              <span className="text-ink-faint">{t('issues.count', { n: shown.length })}</span>
            </div>
            {error ? <ActionError className="mb-2" message={error} /> : null}
            {issues === null ? <p className="text-ink-dim">{t('requests.loading')}</p> : null}
            {issues !== null && shown.length === 0 ? <p className="text-ink-faint">{t('issues.none')}</p> : null}
            {shown.length > 0 ? (
              <table className="w-full">
                <thead>
                  <tr className="text-left text-ink-faint">
                    <th className="pb-2 pr-3 font-normal">№</th>
                    <th className="pb-2 pr-3 font-normal">{t('issues.kind')}</th>
                    <th className="pb-2 pr-3 font-normal">{t('issues.field.title')}</th>
                    <th className="pb-2 pr-3 font-normal">{t('issues.field.priority')}</th>
                    <th className="pb-2 pr-3 font-normal">{t('issues.col.status')}</th>
                    <th className="pb-2 pr-3 font-normal">{t('issues.col.author')}</th>
                    <th className="pb-2 pr-3 font-normal">{t('issues.col.created')}</th>
                    <th className="pb-2 font-normal" />
                  </tr>
                </thead>
                <tbody>
                  {shown.map((issue) => (
                    <tr key={issue.id} className="cursor-pointer border-t border-space-700 hover:bg-space-800"
                        onClick={() => open(issue.id)}>
                      <td className="py-1 pr-3 text-ink-dim">{issue.id}</td>
                      <td className="py-1 pr-3">{issue.kind === 'BUG' ? '🐞 ' : '◆ '}{t(`issues.kind.${issue.kind}` as Key)}</td>
                      <td className="py-1 pr-3">
                        <a className="link" href={`/issues/${issue.id}`} onClick={(event) => {
                          event.preventDefault();
                          open(issue.id);
                        }}>{issue.title}</a>
                      </td>
                      <td className={'py-1 pr-3 ' + (PRIORITY_CLASS[issue.priority ?? ''] ?? 'text-ink-faint')}>
                        {issue.priority ? t(`issues.priority.${issue.priority}` as Key) : '—'}
                      </td>
                      <td className="py-1 pr-3">{t(`issues.status.${issue.status}` as Key)}</td>
                      <td className="py-1 pr-3">{issue.authorName ?? '—'}<TierMark tier={issue.authorTier} /></td>
                      <td className="py-1 pr-3 text-ink-dim">{when(issue.createdAt)}</td>
                      <td className="py-1 text-ink-dim">{issue.fileCount > 0 ? `📎${issue.fileCount}` : ''}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            ) : null}
          </>
        )}
      </div>
    </div>
  );
}

/** Карточка задачи: всё о ней, файлы и — у кого есть право — разбор. */
function IssueCard({ id, onBack, onChanged }: { id: number; onBack: () => void; onChanged: () => void }) {
  useT();
  const [issue, setIssue] = useState<Issue | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const admin = readAccount()?.account.role === 'ADMIN';

  useEffect(() => {
    setIssue(null);
    setError(null);
    gameApi.issue(id).then(setIssue).catch((cause: unknown) =>
      setError(cause instanceof GameApiError ? cause.message : t('issues.loadFailed')));
  }, [id]);

  const change = (patch: { priority?: string; status?: string }) => {
    setBusy(true);
    setError(null);
    gameApi.updateIssue(id, patch).then((updated) => {
      setIssue(updated);
      onChanged();
    }).catch((cause: unknown) => setError(cause instanceof GameApiError ? cause.message : t('issues.failed')))
      .finally(() => setBusy(false));
  };

  const attach = async (picked: File[]) => {
    setError(null);
    // Те же пределы, что на сервере, — до отправки: 2 МБ и пять файлов на задачу.
    const files = picked.filter((file) => file.size <= MAX_FILE_BYTES)
      .slice(0, Math.max(0, MAX_FILES - (issue?.files.length ?? 0)));
    if (files.length < picked.length) {
      setError(picked.some((file) => file.size > MAX_FILE_BYTES)
        ? t('issues.file.tooLarge') : t('issues.file.tooMany', { n: MAX_FILES }));
    }
    if (files.length === 0) {
      return;
    }
    setBusy(true);
    try {
      for (const file of files) {
        setIssue(await gameApi.attachIssueFile(id, file.name || 'screenshot.png', await readAsDataUrl(file)));
      }
      onChanged();
    } catch (cause) {
      setError(cause instanceof GameApiError ? cause.message : t('issues.failed'));
    } finally {
      setBusy(false);
    }
  };

  const remove = () => {
    if (!confirmDelete) {
      setConfirmDelete(true);
      return;
    }
    gameApi.deleteIssue(id).then(() => {
      onChanged();
      onBack();
    }).catch((cause: unknown) => setError(cause instanceof GameApiError ? cause.message : t('issues.failed')));
  };

  return (
    <section className="panel" onPaste={(event) => {
      const pasted = Array.from(event.clipboardData.files);
      if (pasted.length > 0 && issue?.canAttach) {
        event.preventDefault();
        void attach(pasted);
      }
    }}>
      <button type="button" className="link mb-3" onClick={onBack}>{t('issues.back')}</button>
      {error ? <ActionError className="mb-2" message={error} /> : null}
      {issue === null && !error ? <p className="text-ink-dim">{t('requests.loading')}</p> : null}
      {issue ? (
        <>
          <h2 className="mb-1 text-20 text-ink-bright">
            <span className="text-ink-dim">#{issue.id}</span> {issue.title}
          </h2>
          <p className="mb-3 text-13 text-ink-dim">
            {t(`issues.kind.${issue.kind}` as Key)} · {issue.authorName ?? '—'}<TierMark tier={issue.authorTier} />
            {' · '}{when(issue.createdAt)}
            {issue.gameId ? ` · ${t('issues.fromGame', { turn: issue.turn ?? '?' })}` : ''}
            {issue.clientVersion ? ` · ${issue.clientVersion}` : ''}
          </p>

          <div className="mb-4 flex flex-wrap items-center gap-x-6 gap-y-2">
            <label className="flex items-center gap-2">
              <span className="text-ink-dim">{t('issues.field.priority')}</span>
              {issue.canTriage ? (
                <select className="field" disabled={busy} value={issue.priority ?? ''}
                        onChange={(event) => change({ priority: event.target.value })}>
                  <option value="">{t('issues.priority.none')}</option>
                  {ISSUE_PRIORITIES.map((one) => <option key={one} value={one}>{t(`issues.priority.${one}` as Key)}</option>)}
                </select>
              ) : (
                <span className={PRIORITY_CLASS[issue.priority ?? ''] ?? 'text-ink-faint'}>
                  {issue.priority ? t(`issues.priority.${issue.priority}` as Key) : t('issues.priority.none')}
                </span>
              )}
            </label>
            <label className="flex items-center gap-2">
              <span className="text-ink-dim">{t('issues.col.status')}</span>
              {issue.canTriage ? (
                <select className="field" disabled={busy} value={issue.status}
                        onChange={(event) => change({ status: event.target.value })}>
                  {STATUSES.map((one) => <option key={one} value={one}>{t(`issues.status.${one}` as Key)}</option>)}
                </select>
              ) : (
                <span>{t(`issues.status.${issue.status}` as Key)}</span>
              )}
            </label>
            {admin ? (
              <button type="button" className={'link ml-auto ' + (confirmDelete ? 'text-danger' : 'text-ink-dim')}
                      onClick={remove} onBlur={() => setConfirmDelete(false)}>
                {confirmDelete ? t('load.delete.confirm') : t('load.delete')}
              </button>
            ) : null}
          </div>

          <Block title={t('issues.field.description')} text={issue.description} />
          <Block title={t('issues.field.expected')} text={issue.expected} />
          <Block title={t('issues.field.actual')} text={issue.actual} />

          <div className="mt-4">
            <div className="mb-1 text-ink-dim">
              {t('issues.field.files')}
              {issue.canAttach ? (
                <label className="link ml-3 cursor-pointer">
                  {t('issues.file.add')}
                  <input type="file" multiple className="hidden" disabled={busy}
                         accept={FILE_ACCEPT}
                         onChange={(event) => {
                           void attach(Array.from(event.target.files ?? []));
                           event.target.value = '';
                         }} />
                </label>
              ) : null}
            </div>
            {issue.files.length === 0 ? <p className="text-ink-faint">{t('issues.file.none')}</p> : null}
            <div className="flex flex-wrap gap-3">
              {issue.files.map((file) => <Attachment key={file.id} issueId={issue.id} file={file} />)}
            </div>
          </div>
        </>
      ) : null}
    </section>
  );
}

function Block({ title, text }: { title: string; text?: string }) {
  return (
    <div className="mb-3">
      <div className="text-ink-dim">{title}</div>
      <p className="whitespace-pre-wrap break-words">{text?.trim() ? text : '—'}</p>
    </div>
  );
}

/** Файл задачи: картинка — миниатюрой (щелчок открывает её целиком), прочее — ссылкой на скачивание. */
function Attachment({ issueId, file }: { issueId: number; file: IssueFile }) {
  const [url, setUrl] = useState<string | null>(null);
  useEffect(() => {
    let made: string | null = null;
    gameApi.issueFile(issueId, file.id).then((blob) => {
      made = URL.createObjectURL(blob);
      setUrl(made);
    }).catch(() => setUrl(null));
    return () => {
      if (made) {
        URL.revokeObjectURL(made);
      }
    };
  }, [issueId, file.id]);
  const image = file.contentType.startsWith('image/');
  return (
    <a href={url ?? undefined} target="_blank" rel="noreferrer" download={image ? undefined : file.fileName}
       className="block w-40 border border-space-700 p-1 hover:border-accent" title={file.fileName}>
      {image && url ? <img src={url} alt={file.fileName} className="h-28 w-full object-contain" /> : (
        <span className="flex h-28 items-center justify-center text-ink-dim">📄</span>
      )}
      <span className="block truncate text-12 text-ink-dim">{file.fileName} · {Math.ceil(file.size / 1024)} KB</span>
    </a>
  );
}

/** Дата и время по местным часам. */
function when(moment: string): string {
  const date = new Date(moment);
  return Number.isNaN(date.getTime()) ? '—' : date.toLocaleString(locale() === 'ru' ? 'ru-RU' : 'en-GB');
}
