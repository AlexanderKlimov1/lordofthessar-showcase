import { useState } from 'react';
import type { Colony, ColonyProject, Planet } from '../../api/types';
import { useModalEscape } from '../useModalEscape';
import { t, tf, useT, type Key } from '../../i18n';
import { Figure } from '../Figure';
import { figureLabelClass } from '../accent';
import { ActionError } from '../feedback/ActionError';
import { QUEUE_LIMIT } from '../system/buildLimits';
import { isSpace, Panel, ProjectList } from '../system/ColonyBuildScreen';
import { buyState } from './BuyCoin';

/** Почему колония снята с пометки: ключ словаря строки под её названием. */
export type GroupBuildFlag = 'groupBuild.already' | 'groupBuild.cannot' | 'groupBuild.queueFull';

/**
 * Стройка набору колоний — п. 10 (20.10.2026, решение хозяина проекта): окно стройки тех же узоров, что у одной
 * колонии (`ColonyBuildScreen`: список строимого на планете и улетающего, описание, очередь), только очередь
 * здесь — ПЛАН ДЛЯ ВСЕХ отмеченных: заложенный, он встаёт в конец очереди каждой (`POST …/colonies/queue`
 * списком проектов, всё или ничего).
 * <p>
 * Чего у набора нет, того окно не показывает: срок постройки и окупаемость у каждой колонии свои, и одно число на
 * всех было бы неправдой. Выкуп текущей стройки — есть, но только когда казны хватает на ВСЕ отмеченные колонии
 * сразу (`POST …/colonies/buy`): половина купленного набора — не то, о чём просили.
 * <p>
 * Список строимого — объединение списков колоний набора. Проект, поставленный в план, сверяется с каждой колонией:
 * у которой здание уже есть (построено, строится или ждёт в очереди), та подсвечивается красной рамкой со словами
 * «уже имеет выбранные здания» и снимается с пометки сама — так же и колония, которой проект не по силам или у
 * которой не хватит места в очереди. Решает об этом родитель (`onFlag`): пометки живут в списке колоний.
 */
export function ColoniesBuildScreen({
  planets,
  flagged,
  credits,
  busy,
  error,
  onFlag,
  onToggle,
  onSubmit,
  onBuyAll,
  onClose,
}: {
  /** Отмеченные колонии: им и уйдёт план. */
  planets: Planet[];
  /** Снятые проверкой — показываются в колонке колоний красной рамкой с причиной. */
  flagged: { planet: Planet; flag: GroupBuildFlag }[];
  credits: number;
  busy: boolean;
  error: string | null;
  onFlag: (planetId: string, flag: GroupBuildFlag) => void;
  onToggle: (planetId: string) => void;
  onSubmit: (codes: string[]) => void;
  onBuyAll: (planets: Planet[]) => void;
  onClose: () => void;
}) {
  useT();
  const [draft, setDraft] = useState<string[]>([]);
  const [selectedCode, setSelectedCode] = useState<string | null>(null);
  const [hovered, setHovered] = useState<ColonyProject | null>(null);
  const [confirmBuy, setConfirmBuy] = useState(false);
  useModalEscape(true, onClose);

  const projects = unionOf([...planets, ...flagged.map((one) => one.planet)]);
  const byCode = new Map(projects.map((project) => [project.code, project]));
  const shown = hovered ?? (selectedCode ? byCode.get(selectedCode) ?? null : null);

  // Сверка набора с планом: кого снять и почему.
  const check = (codes: string[]) => {
    for (const planet of planets) {
      const colony = planet.colony;
      if (!colony) {
        continue;
      }
      const missing = codes.find((code) => !colony.available.some((one) => one.code === code));
      if (missing !== undefined) {
        onFlag(planet.id, hasAlready(colony, missing) ? 'groupBuild.already' : 'groupBuild.cannot');
      } else if (colony.projectCost !== undefined && colony.queue.length + codes.length > QUEUE_LIMIT) {
        onFlag(planet.id, 'groupBuild.queueFull');
      }
    }
  };

  const pick = (project: ColonyProject) => {
    setSelectedCode(project.code);
    if (draft.length >= QUEUE_LIMIT) {
      return;
    }
    const next = [...draft, project.code];
    setDraft(next);
    check(next);
  };

  const move = (index: number, by: number) => {
    const to = index + by;
    if (to < 0 || to >= draft.length) {
      return;
    }
    const next = [...draft];
    const [moved] = next.splice(index, 1);
    next.splice(to, 0, moved);
    setDraft(next);
  };

  // Выкуп — у тех отмеченных, чью стройку есть что докупать; доступен, только если казны хватает на всех.
  const buyable = planets.filter((planet) => planet.colony
    && buyState(planet.colony, Number.MAX_SAFE_INTEGER) === 'ready');
  const buyTotal = buyable.reduce((sum, planet) => sum + (planet.colony?.buyCost ?? 0), 0);
  const buyRefusal = buyable.length === 0
    ? t('groupBuild.buy.none')
    : buyTotal > credits
      ? t('groupBuild.buy.short', { cost: buyTotal, credits })
      : null;

  return (
    <div className="absolute inset-0 z-50 flex flex-col gap-2 bg-space-950 p-3">
      <h2 className="mx-auto w-[52%] border border-space-600 bg-space-800 py-1 text-center text-20 uppercase tracking-[0.3em] text-ink-bright">
        {t('groupBuild.title')}
      </h2>

      <div className="grid min-h-0 flex-1 grid-cols-[16rem_minmax(0,1fr)_17rem] gap-2">
        <div className="grid min-h-0 grid-rows-[minmax(0,1.6fr)_minmax(0,1fr)] gap-2">
          <Panel title={t('buildScreen.planetside')}>
            <ProjectList projects={projects.filter((one) => !isSpace(one.code))}
                         selectedCode={selectedCode} onPick={pick} onHover={setHovered} />
          </Panel>
          <Panel title={t('buildScreen.ships')}>
            <ProjectList projects={projects.filter((one) => isSpace(one.code))}
                         selectedCode={selectedCode} onPick={pick} onHover={setHovered} />
          </Panel>
        </div>

        <div className="grid min-h-0 grid-rows-[auto_minmax(0,1fr)_minmax(0,1fr)] gap-2">
          {/* Числа выбранного — только общие для набора: цена и содержание, без срока и окупаемости. */}
          <Panel title={shown?.name ?? t('buildScreen.nothingSelected')}>
            {shown ? (
              <dl className={'grid grid-cols-[11rem_minmax(0,1fr)] items-baseline gap-x-3 gap-y-0.5 '
                + figureLabelClass('value')}>
                <dt>{t('buildScreen.cost')}</dt>
                <dd>
                  {shown.cost === undefined ? t('build.endless')
                    : tf('buildScreen.units', { n: <Figure accent="value">{shown.cost}</Figure> })}
                </dd>
                <dt>{t('buildScreen.upkeep')}</dt>
                <dd>
                  {shown.upkeep > 0
                    ? tf('buildScreen.upkeep.value', { n: <Figure accent="value">{shown.upkeep}</Figure> })
                    : t('common.none')}
                </dd>
              </dl>
            ) : (
              <p className="text-17 text-ink-faint">{t('groupBuild.pickHint')}</p>
            )}
          </Panel>
          <Panel title={t('buildScreen.description')}>
            <p className="text-19 leading-relaxed text-ink-soft">
              {shown?.description ?? t('groupBuild.descriptionEmpty')}
            </p>
          </Panel>
          <Panel title={t('groupBuild.queue', { n: draft.length, of: QUEUE_LIMIT })}>
            {draft.length === 0 ? (
              <p className="text-17 text-ink-faint">{t('groupBuild.queueEmpty')}</p>
            ) : (
              <ol className="flex flex-col">
                {draft.map((code, index) => (
                  <li key={`${code}-${index}`} className="flex items-center gap-2 text-19">
                    <span className="w-6 text-right text-ink-dim">{index + 1}.</span>
                    <button type="button" className="link-quiet min-w-0 flex-1 truncate text-left"
                            onClick={() => setSelectedCode(code)}>
                      {byCode.get(code)?.name ?? code}
                    </button>
                    <button type="button" className="link-quiet hit-24 px-1" aria-label={t('groupBuild.up')}
                            title={t('groupBuild.up')} disabled={index === 0} onClick={() => move(index, -1)}>▲</button>
                    <button type="button" className="link-quiet hit-24 px-1" aria-label={t('groupBuild.down')}
                            title={t('groupBuild.down')} disabled={index === draft.length - 1}
                            onClick={() => move(index, 1)}>▼</button>
                    <button type="button" className="link-quiet hit-24 px-1 text-danger" aria-label={t('groupBuild.remove')}
                            title={t('groupBuild.remove')}
                            onClick={() => setDraft(draft.filter((_, at) => at !== index))}>✕</button>
                  </li>
                ))}
              </ol>
            )}
          </Panel>
        </div>

        {/* Колонии набора: отмеченные и снятые проверкой — красной рамкой с причиной. */}
        <Panel title={t('groupBuild.colonies', { n: planets.length })}>
          <ul className="flex flex-col gap-1">
            {planets.map((planet) => (
              <li key={planet.id} className="flex items-center gap-2 px-1 text-18">
                <input type="checkbox" checked onChange={() => onToggle(planet.id)} />
                <span className="truncate text-ink">{planet.name}</span>
              </li>
            ))}
            {flagged.map(({ planet, flag }) => (
              <li key={planet.id} className="border border-danger px-1 py-0.5 text-18">
                <label className="flex cursor-pointer items-center gap-2">
                  <input type="checkbox" checked={false} onChange={() => onToggle(planet.id)} />
                  <span className="truncate text-ink-soft">{planet.name}</span>
                </label>
                <p className="text-15 text-danger">{t(flag as Key)}</p>
              </li>
            ))}
          </ul>
        </Panel>
      </div>

      <p className="text-16 text-ink-faint">{t('groupBuild.note')}</p>
      {error ? <ActionError className="text-17" message={error} /> : null}

      <div className="flex flex-none flex-wrap items-center justify-end gap-x-5 gap-y-2 border-t border-space-700 pt-2 text-19">
        <button type="button" className="link mr-auto" onClick={onClose}>
          {t('common.cancelEsc')}
        </button>
        <button
          type="button"
          className={'rounded border px-3 py-1 disabled:cursor-not-allowed disabled:border-space-700 disabled:text-ink-off '
            + (confirmBuy ? 'border-warn text-warn' : 'border-space-600 bg-space-900 hover:border-accent hover:text-accent')}
          disabled={busy || buyRefusal !== null}
          title={buyRefusal ?? undefined}
          onClick={() => {
            if (!confirmBuy) {
              setConfirmBuy(true);
              return;
            }
            setConfirmBuy(false);
            onBuyAll(buyable);
          }}
        >
          {confirmBuy
            ? t('groupBuild.buy.confirm', { cost: buyTotal })
            : t('groupBuild.buy', { cost: buyTotal, n: buyable.length })}
        </button>
        <button
          type="button"
          className="rounded border border-space-600 bg-space-900 px-3 py-1 hover:border-accent hover:text-accent disabled:cursor-not-allowed disabled:border-space-700 disabled:text-ink-off"
          disabled={busy || draft.length === 0 || planets.length === 0}
          title={planets.length === 0 ? t('groupBuild.noColonies') : undefined}
          onClick={() => onSubmit(draft)}
        >
          {t('groupBuild.submit', { n: planets.length })}
        </button>
      </div>
    </div>
  );
}

/**
 * Что набор может строить: объединение списков колоний по коду, в порядке первой встречи. Числа, которые у каждой
 * колонии свои (окупаемость, назначение по её выработке), снимаются — на весь набор они были бы неправдой.
 */
const unionOf = (planets: Planet[]): ColonyProject[] => {
  const seen = new Map<string, ColonyProject>();
  for (const planet of planets) {
    for (const project of planet.colony?.available ?? []) {
      if (!seen.has(project.code)) {
        seen.set(project.code, { ...project, paybackTurns: undefined, purpose: undefined });
      }
    }
  }
  return [...seen.values()];
};

/** Здание у колонии уже есть: построено, строится или ждёт в очереди. */
const hasAlready = (colony: Colony, code: string): boolean =>
  colony.buildings.some((one) => one.code === code)
  || colony.projectCode === code
  || colony.queue.some((one) => one.code === code);
