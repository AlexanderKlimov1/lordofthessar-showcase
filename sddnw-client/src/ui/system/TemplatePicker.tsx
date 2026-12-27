import { useEffect, useState } from 'react';
import { gameApi, GameApiError } from '../../api/client';
import type { BuildTemplate, Planet } from '../../api/types';
import { useGameStore } from '../../state/gameStore';
import { useModalEscape } from '../useModalEscape';
import { t, useT } from '../../i18n';
import { ActionError } from '../feedback/ActionError';
import { switchLoss } from './colonyRules';
import { SwitchWarning } from './SwitchWarning';

/**
 * Заложить колонии сохранённый порядок стройки — п. 10, миграция 079 (21.10.2026, баг хозяина
 * проекта: шаблоны заводились в личном кабинете, а применить их к колонии было негде — вход из окна
 * стройки потерялся).
 *
 * Окошко той же оправы, что и прочие: плашка названия, список шаблонов по стадии, «Ок» внизу.
 * Закладывает сервер (`ColonyService.enqueueTemplate`): берётся то, что колонии по силам сейчас, в
 * записанном порядке; пропущенное называется здесь же с причиной (пункт 97) — молча пропущенное
 * читается как поломка шаблона. Порядок встаёт ВПЕРЕДИ (21.10.2026): первая сбыточная строка —
 * на стапель, прежняя стройка и очередь сдвигаются вниз и не теряются.
 */
export function TemplatePicker({ planet, onClose }: { planet: Planet; onClose: () => void }) {
  useT();
  useModalEscape(true, onClose, true);
  const game = useGameStore((state) => state.game);
  const credentials = useGameStore((state) => state.credentials);
  const updatePlanet = useGameStore((state) => state.updatePlanet);
  const [templates, setTemplates] = useState<BuildTemplate[] | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [laid, setLaid] = useState<{ name: string; skipped: { name: string; reason: string }[] } | null>(null);

  useEffect(() => {
    gameApi.listBuildTemplates()
      .then(setTemplates)
      .catch((cause: unknown) => {
        setTemplates([]);
        setError(cause instanceof GameApiError ? cause.message : t('template.loadFailed'));
      });
  }, []);

  /*
    Порядок встаёт впереди и сменит текущую стройку первой своей сбыточной строкой (21.10.2026), а
    смена стройки стоит запаса (22.10.2026) — о потере предупреждаем до закладки. Первая сбыточная —
    та, что есть в списке доступного; совпадёт с нынешней — смены нет.
  */
  const [switching, setSwitching] = useState<{ template: BuildTemplate; to: string; toName: string } | null>(null);
  const colony = planet.colony;
  const request = (template: BuildTemplate) => {
    if (!colony) {
      apply(template);
      return;
    }
    const first = template.projects
      .map((code) => colony.available.find((one) => one.code === code)
        ?? (code === colony.projectCode ? { code, name: colony.projectName ?? code } : undefined))
      .find((one) => one !== undefined);
    if (first && switchLoss(colony, first.code) > 0) {
      setSwitching({ template, to: first.code, toName: first.name });
    } else {
      apply(template);
    }
  };

  const apply = (template: BuildTemplate) => {
    if (!game || !credentials || busy) {
      return;
    }
    setBusy(true);
    setError(null);
    gameApi.enqueueTemplate(game.id, planet.id, credentials.accessToken, template.id)
      .then((result) => {
        updatePlanet(result.planet);
        setLaid({ name: template.name, skipped: result.skipped });
      })
      .catch((cause: unknown) => setError(cause instanceof GameApiError ? cause.message : String(cause)))
      .finally(() => setBusy(false));
  };

  return (
    <div className="fixed inset-0 z-[60] flex items-center justify-center bg-space-950/70" data-keeps-enter>
      <div className="panel flex max-h-[80vh] w-[32rem] flex-col gap-2">
        <div className="panel-title text-center text-20">{t('build.template.title', { name: planet.name })}</div>
        {templates === null ? <p className="text-19 text-ink-dim">{t('load.loading')}</p> : null}
        {templates !== null && templates.length === 0 ? (
          <p className="text-19 text-ink-faint">{t('build.template.none')}</p>
        ) : null}
        <ul className="flex min-h-0 flex-col gap-1 overflow-y-auto">
          {(templates ?? []).map((template) => (
            <li key={template.id}>
              <button
                type="button"
                className="link-quiet block w-full truncate px-1 py-0.5 text-left text-20"
                disabled={busy}
                title={t('build.template.apply', { n: template.projects.length })}
                onClick={() => request(template)}
              >
                {t('template.tier.short', { n: template.tier })} {template.name}
                <span className="text-ink-faint"> · {template.projects.length}</span>
              </button>
            </li>
          ))}
        </ul>
        {laid ? (
          <div className="border-t border-space-700 pt-1 text-17">
            <p className="text-good">{t('build.template.laid', { name: laid.name })}</p>
            {laid.skipped.map((skip, index) => (
              <p key={index} className="text-warn">{t('build.template.skipped', { name: skip.name, reason: skip.reason })}</p>
            ))}
          </div>
        ) : null}
        {error ? <ActionError className="text-19" message={error} /> : null}
        <div className="flex justify-center border-t border-space-700 pt-2">
          <button type="button" className="link text-20" onClick={onClose}>{t('common.ok')}</button>
        </div>
      </div>
      {switching && colony ? (
        <SwitchWarning
          from={colony.projectName ?? ''}
          to={switching.toName}
          stored={colony.storedPoints}
          loss={switchLoss(colony, switching.to)}
          onCancel={() => setSwitching(null)}
          onConfirm={() => {
            const template = switching.template;
            setSwitching(null);
            apply(template);
          }}
        />
      ) : null}
    </div>
  );
}
