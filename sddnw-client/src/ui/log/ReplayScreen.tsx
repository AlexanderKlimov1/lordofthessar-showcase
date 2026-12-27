import { useEffect, useState } from 'react';
import { gameApi } from '../../api/client';
import type { ReplayImport } from '../../api/types';
import { useGameStore } from '../../state/gameStore';
import { useModalEscape } from '../useModalEscape';
import { useWindowDrag } from '../useWindowDrag';
import { Figure } from '../Figure';
import { t, useT } from '../../i18n';
import { ActionError } from '../feedback/ActionError';

/**
 * Окно реплея партии — п. 10 (21.12.2026, требование хозяина проекта).
 *
 * <b>Скачать</b> — файл на ЛОКАЛЬНУЮ машину: ZIP со снапшоками всех ходов и журналом
 * («журнал — неотъемлемая часть реплея»). Скачивает участник партии; файл живёт на сервере,
 * пока жива партия, и ещё 3 дня после её конца.
 *
 * <b>Воспроизвести</b> — файл (свой или чужой, присланный) выбирается на локальной машине,
 * сервер разбирает его и показывает ходы со снапшоками: щелчок по ходу поднимает партию
 * С ЭТОГО ХОДА движком сохранений. Поднявший садится за свою империю, чья запись записана
 * в слепке, иначе за первого человека — как у файла сейва. Подъём — выход из текущей
 * партии в поднятую: окно закрывается, и машина состояний входит новой партией.
 */
export function ReplayScreen({
  onClose,
  onEnter,
}: {
  onClose: () => void;
  /** Выбран ход импортированного реплея — партия поднимается с него (п. 10). */
  onEnter: (replayId: string, turn: number) => void;
}) {
  const game = useGameStore((state) => state.game);
  const credentials = useGameStore((state) => state.credentials);
  const [turns, setTurns] = useState<number[]>([]);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [imported, setImported] = useState<ReplayImport | null>(null);
  const [earlier, setEarlier] = useState<ReplayImport[]>([]);
  const [error, setError] = useState<string | null>(null);
  useT();

  useModalEscape(true, onClose);
  // Окно тащится за заголовок (21.12.2026, просьба хозяина проекта).
  const drag = useWindowDrag();

  // Ходы со снапшоками — по ним видно, есть ли что скачивать (реплей растёт с ходами).
  useEffect(() => {
    if (!game || !credentials) {
      return;
    }
    let alive = true;
    gameApi.replayInfo(game.id, credentials.accessToken)
      .then((info) => alive && setTurns(info.turns))
      .catch((failure: Error) => alive && setError(failure.message));
    return () => {
      alive = false;
    };
  }, [game?.id, game?.turn, credentials]); // eslint-disable-line react-hooks/exhaustive-deps

  // Ранее импортированные файлы — вдруг игрок закрыл окно до выбора хода (п. 10).
  useEffect(() => {
    let alive = true;
    gameApi.replaysImported()
      .then((list) => alive && setEarlier(list))
      .catch(() => alive && setEarlier([]));
    return () => {
      alive = false;
    };
  }, []);

  /** Скачать — файл на локальную машину: имя даёт сервер в Content-Disposition. */
  const download = () => {
    if (!game || !credentials || turns.length === 0) {
      return;
    }
    setBusy(true);
    setError(null);
    gameApi
      .replayFile(game.id, credentials.accessToken)
      .then(async (blob) => {
        const link = document.createElement('a');
        link.href = URL.createObjectURL(blob);
        // Имя — как у слепка сейва (пункт 160): название партии без лишних знаков.
        link.download = `${(game.name ?? 'replay').replace(/[^\p{L}\p{N}]+/gu, '-')}-replay.zip`;
        link.click();
        URL.revokeObjectURL(link.href);
        setNotice(t('replay.saved'));
      })
      .catch((failure: Error) => setError(failure.message))
      .finally(() => setBusy(false));
  };

  /** Файл с локальной машины — на разбор серверу: ответ назовёт ходы со снапшоками. */
  const pick = (file: File) => {
    setBusy(true);
    setError(null);
    file
      .arrayBuffer()
      .then((buffer) => gameApi.replayImport(buffer))
      .then((meta) => setImported(meta))
      .catch((failure: Error) => setError(failure.message))
      .finally(() => setBusy(false));
  };

  return (
    <div className="absolute inset-0 z-40 flex items-center justify-center bg-space-950/90 p-6">
      <div
        className="panel flex w-full max-w-xl flex-col"
        style={{ transform: `translate(${drag.offset.x}px, ${drag.offset.y}px)` }}
      >
        <h2
          className={`border-b border-space-700 pb-2 text-sm uppercase tracking-[0.3em] text-ink-bright touch-none select-none ${drag.dragging ? 'cursor-grabbing' : 'cursor-grab'}`}
          onPointerDown={drag.onHeaderPointerDown}
        >
          {t('replay.title')}
        </h2>

        {game && credentials ? (
          <div className="mt-3">
            {turns.length > 0 ? (
              <>
                <p className="text-11 text-ink-soft">{t('replay.about', { n: turns[turns.length - 1] })}</p>
                <button
                  type="button"
                  className="link mt-2 disabled:cursor-not-allowed disabled:text-ink-off"
                  disabled={busy}
                  onClick={download}
                >
                  {t('replay.download')}
                </button>
                <p className="mt-1 text-11 text-ink-dim">{t('replay.hint')}</p>
              </>
            ) : (
              <p className="text-11 text-ink-dim">{t('replay.none')}</p>
            )}
          </div>
        ) : null}

        <div className="mt-3 border-t border-space-700 pt-2">
          <p className="text-11 text-ink-soft">{t('replay.import.about')}</p>
          <label className="mt-2 inline-block cursor-pointer border border-space-600 bg-space-900 px-3 py-1 text-12 hover:border-accent hover:text-accent">
            {t('replay.import.pick')}
            <input
              type="file"
              accept=".zip,application/zip"
              className="hidden"
              disabled={busy}
              onChange={(event) => {
                const file = event.target.files?.[0];
                if (file) {
                  pick(file);
                }
                event.target.value = '';
              }}
            />
          </label>
        </div>

        {imported ? (
          <div className="mt-3 border-t border-space-700 pt-2">
            <p className="text-12 text-ink-bright">
              {t('replay.import.turns', { name: imported.name, n: imported.turns.length })}
            </p>
            <p className="mt-1 text-11 text-ink-dim">{t('replay.import.pickTurn')}</p>
            <div className="mt-2 flex max-h-40 flex-wrap gap-1.5 overflow-y-auto">
              {imported.turns.map((turn) => (
                <button
                  key={turn}
                  type="button"
                  className="rounded border border-space-700 bg-space-950 px-2 py-0.5 text-11 hover:border-accent hover:text-accent"
                  disabled={busy}
                  onClick={() => onEnter(imported.id, turn)}
                >
                  {t('replay.turn', { n: turn })}
                </button>
              ))}
            </div>
          </div>
        ) : null}

        {earlier.length > 0 ? (
          <div className="mt-3 border-t border-space-700 pt-2">
            <p className="text-11 text-ink-dim">{t('replay.earlier')}</p>
            <ul className="mt-1 max-h-32 overflow-y-auto text-11">
              {earlier.map((file) => (
                <li key={file.id} className="flex items-baseline justify-between gap-2 py-0.5">
                  <span className="truncate text-ink-soft">
                    {file.name} · <Figure accent="note">{file.turns.length}</Figure>
                  </span>
                  <button type="button" className="link" onClick={() => setImported(file)}>
                    {t('replay.open')}
                  </button>
                </li>
              ))}
            </ul>
          </div>
        ) : null}

        {notice ? <p className="mt-2 text-11 text-accent">{notice}</p> : null}
        {error ? <ActionError className="mt-2 text-11" message={error} /> : null}

        <div className="mt-4 flex items-center justify-between border-t border-space-700 pt-2 text-xs">
          <button type="button" className="link-quiet" onClick={onClose}>
            {t('common.closeEsc')}
          </button>
        </div>
      </div>
    </div>
  );
}
