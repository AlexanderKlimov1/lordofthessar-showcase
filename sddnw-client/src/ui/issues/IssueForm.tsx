import { useState } from 'react';

import { gameApi, GameApiError } from '../../api/client';
import type { Issue } from '../../api/types';
import { t, useT, type Key } from '../../i18n';
import { readAccount } from '../../state/session';
import { releaseNow } from '../../state/release';
import { hasEverything } from '../../state/access';
import { ActionError } from '../feedback/ActionError';
import { useModalEscape } from '../useModalEscape';

/** Приоритеты по убыванию — как `IssueService.PRIORITIES` на сервере. */
export const ISSUE_PRIORITIES = ['BLOCKER', 'HIGH', 'MEDIUM', 'LOW'];

/** Файлы задачи — как на сервере: до пяти, до 2 МБ каждый, только картинки и простой текст. */
export const MAX_FILES = 5;
export const MAX_FILE_BYTES = 2 * 1024 * 1024;
export const FILE_ACCEPT = 'image/png,image/jpeg,image/gif,image/webp,text/plain,.log,.txt,.json';

/** Выставляет ли смотрящий приоритет: администратор и ступени «всё, кроме админки» — как `IssueService.triages`. */
export const triagesIssues = (): boolean => readAccount()?.account.role === 'ADMIN' || hasEverything();

/** Файл строкой base64 («data:…;base64,…» — сервер принимает и так). */
export const readAsDataUrl = (file: Blob): Promise<string> =>
  new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result));
    reader.onerror = () => reject(reader.error);
    reader.readAsDataURL(file);
  });

/**
 * Новая задача или ошибка трекера `/issues` (25.10.2026, решение хозяина проекта): из игры (меню «Игра» — с партией,
 * ходом и версией) и со страницы трекера. Заголовок, описание, ожидаемый и фактический результат, файлы — с диска
 * или вставкой снимка экрана (Ctrl+V прямо в окне). Приоритет — только тем, кто разбирает задачи.
 */
export function IssueForm({ gameId, turn, onClose, onCreated, page = false }: {
  gameId?: string;
  turn?: number;
  onClose: () => void;
  onCreated?: (issue: Issue) => void;
  /** На странице трекера — без затемнения поверх игры. */
  page?: boolean;
}) {
  useT();
  const [kind, setKind] = useState<'BUG' | 'TASK'>('BUG');
  const [title, setTitle] = useState('');
  const [description, setDescription] = useState('');
  const [expected, setExpected] = useState('');
  const [actual, setActual] = useState('');
  const [priority, setPriority] = useState('');
  const [files, setFiles] = useState<File[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [created, setCreated] = useState<Issue | null>(null);
  useModalEscape(!page, onClose);

  const addFiles = (more: File[]) => {
    setError(null);
    const fitting = more.filter((file) => file.size <= MAX_FILE_BYTES);
    if (fitting.length < more.length) {
      setError(t('issues.file.tooLarge'));
    }
    if (files.length + fitting.length > MAX_FILES) {
      setError(t('issues.file.tooMany', { n: MAX_FILES }));
    }
    setFiles((current) => [...current, ...fitting].slice(0, MAX_FILES));
  };

  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (busy || !title.trim() || !description.trim()) {
      return;
    }
    setBusy(true);
    setError(null);
    try {
      let issue = await gameApi.createIssue({
        kind,
        title: title.trim(),
        description: description.trim(),
        expected: expected.trim() || undefined,
        actual: actual.trim() || undefined,
        priority: priority || undefined,
        gameId,
        turn,
        clientVersion: `${releaseNow() ?? '?'} (${__APP_VERSION__})`.slice(0, 64),
      });
      for (const file of files) {
        issue = await gameApi.attachIssueFile(issue.id, file.name || 'screenshot.png', await readAsDataUrl(file));
      }
      setCreated(issue);
      onCreated?.(issue);
    } catch (cause) {
      setError(cause instanceof GameApiError ? cause.message : t('issues.failed'));
    } finally {
      setBusy(false);
    }
  };

  const body = created ? (
    <>
      <p className="mb-3 text-ink">{t('issues.created', { n: created.id })}</p>
      <div className="flex justify-end gap-4">
        {page ? null : (
          <a className="link" href={`/issues/${created.id}`} target="_blank" rel="noreferrer">{t('issues.openTracker')}</a>
        )}
        <button type="button" className="link" onClick={onClose}>{t('common.ok')}</button>
      </div>
    </>
  ) : (
    <form
      className="space-y-2"
      onSubmit={submit}
      onPaste={(event) => {
        // Снимок экрана из буфера — самый частый файл ошибки: вставляется прямо в окно.
        const pasted = Array.from(event.clipboardData.files);
        if (pasted.length > 0) {
          event.preventDefault();
          addFiles(pasted);
        }
      }}
    >
      <div className="flex gap-4" role="radiogroup" aria-label={t('issues.kind')}>
        {(['BUG', 'TASK'] as const).map((one) => (
          <label key={one} className="flex items-center gap-1">
            <input type="radio" name="issue-kind" checked={kind === one} onChange={() => setKind(one)} />
            {t(`issues.kind.${one}` as Key)}
          </label>
        ))}
      </div>
      <label className="block">
        <span className="text-ink-dim">{t('issues.field.title')}</span>
        <input className="field w-full" maxLength={200} required value={title}
               onChange={(event) => setTitle(event.target.value)} />
      </label>
      <label className="block">
        <span className="text-ink-dim">{t('issues.field.description')}</span>
        <textarea className="field h-24 w-full" maxLength={20000} required value={description}
                  onChange={(event) => setDescription(event.target.value)} />
      </label>
      <label className="block">
        <span className="text-ink-dim">{t('issues.field.expected')}</span>
        <textarea className="field h-14 w-full" maxLength={10000} value={expected}
                  onChange={(event) => setExpected(event.target.value)} />
      </label>
      <label className="block">
        <span className="text-ink-dim">{t('issues.field.actual')}</span>
        <textarea className="field h-14 w-full" maxLength={10000} value={actual}
                  onChange={(event) => setActual(event.target.value)} />
      </label>
      {triagesIssues() ? (
        <label className="block">
          <span className="text-ink-dim">{t('issues.field.priority')}</span>{' '}
          <select className="field" value={priority} onChange={(event) => setPriority(event.target.value)}>
            <option value="">{t('issues.priority.none')}</option>
            {ISSUE_PRIORITIES.map((one) => (
              <option key={one} value={one}>{t(`issues.priority.${one}` as Key)}</option>
            ))}
          </select>
        </label>
      ) : null}
      <div>
        <span className="text-ink-dim">{t('issues.field.files')}</span>{' '}
        <label className="link cursor-pointer">
          {t('issues.file.add')}
          <input type="file" multiple className="hidden" accept={FILE_ACCEPT}
                 onChange={(event) => {
                   addFiles(Array.from(event.target.files ?? []));
                   event.target.value = '';
                 }} />
        </label>
        <span className="ml-2 text-13 text-ink-faint">{t('issues.file.hint', { n: MAX_FILES })}</span>
        {files.length > 0 ? (
          <ul className="mt-1 text-13">
            {files.map((file, index) => (
              <li key={`${file.name}-${index}`} className="flex gap-2">
                <span className="text-ink">{file.name || 'screenshot.png'}</span>
                <span className="text-ink-faint">{Math.ceil(file.size / 1024)} KB</span>
                <button type="button" className="link-quiet text-ink-dim"
                        onClick={() => setFiles((current) => current.filter((_, at) => at !== index))}>
                  ✕
                </button>
              </li>
            ))}
          </ul>
        ) : null}
      </div>
      {error ? <ActionError message={error} /> : null}
      <div className="flex justify-end gap-4 pt-1">
        <button type="button" className="link" onClick={onClose}>{t('common.cancel')}</button>
        <button type="submit" className="link text-accent disabled:opacity-40"
                disabled={busy || !title.trim() || !description.trim()}>
          {busy ? t('issues.sending') : t('issues.send')}
        </button>
      </div>
    </form>
  );

  if (page) {
    return <section className="panel w-full max-w-2xl"><div className="panel-title">{t('issues.new')}</div>{body}</section>;
  }
  return (
    <div className="fixed inset-0 z-[60] flex items-center justify-center overflow-y-auto bg-black/70 p-4" onClick={onClose}>
      <section className="panel my-auto w-full max-w-2xl text-14" onClick={(event) => event.stopPropagation()}>
        <div className="panel-title">{t('issues.new')}</div>
        {body}
      </section>
    </div>
  );
}
