import { locale, t, useT } from '../../i18n';

/**
 * Адрес политики конфиденциальности. Это отдельная страница (`public/privacy.html`), а не экран
 * игры: её читают ДО входа, по ссылке из письма или поиска, и открывать её должно без игры и
 * без пропуска. Язык страница берёт из адреса — тот же, на котором игрок читает экран.
 */
export function privacyUrl(): string {
  return `/privacy.html?lang=${locale()}`;
}

/**
 * Согласие с политикой конфиденциальности (policy.html, «Данные игроков») — одна галочка на обе
 * дороги к почте игрока: регистрацию и переход гостя в игрока. Без неё сервер запись не заведёт
 * (`auth.privacyRequired`), поэтому форма гасит кнопку заранее — ограничение вместо отказа.
 * Галочка не стоит сама: согласие, данное за игрока, согласием не считается.
 */
export function PrivacyConsent({ checked, onChange }: { checked: boolean; onChange: (value: boolean) => void }) {
  useT();
  return (
    <label className="mb-4 flex items-start gap-2 text-xs text-ink-soft">
      <input
        type="checkbox"
        className="mt-0.5"
        checked={checked}
        onChange={(event) => onChange(event.target.checked)}
      />
      <span>
        {t('auth.privacy.accept')}{' '}
        <a className="link" href={privacyUrl()} target="_blank" rel="noopener noreferrer">
          {t('auth.privacy.policy')}
        </a>
      </span>
    </label>
  );
}
