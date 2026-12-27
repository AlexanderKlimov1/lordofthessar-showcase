import { recordFault } from './faults';
import { assign, fromCallback, fromPromise, setup } from 'xstate';
import { bumpSignals } from './signals';
import { takeChosenRaceTemplate } from './chosenRaceTemplate';
import { takeChosenMod } from './chosenMod';
import { gameApi, GameApiError } from '../api/client';
import type { GameDetails } from '../api/types';
import { noticeYourTurn } from '../ui/turnNotice';
import { useGameStore } from './gameStore';
import { readRevealGalaxy } from './settings';
import { t } from '../i18n';
import {
  clearAccount,
  clearActiveSession,
  clearTutorial,
  clearView,
  readAccount,
  readActiveSession,
  readMenuScreen,
  restoreAccount,
  writeActiveSession,
  writeTutorial,
  type StoredSession,
} from './session';
import { setTurnPhase } from './turnPhase';
import { pendingInvite } from './invite';

/**
 * Поток экранов клиента.
 *
 * XState отвечает за переходы между экранами и вызовы сервера, Zustand —
 * за сами данные. Такое разделение позволяет добавлять экраны (бой, колонизация,
 * производство) как новые состояния, не трогая хранилище.
 *
 *   connecting → menu → lobby → loadingMap → inGame
 *
 * Партия, в которой игрок уже находится, запоминается в браузере, поэтому после
 * перезагрузки страницы клиент возвращается в неё через состояние restoring, а не
 * начинает с главного меню:
 *
 *   connecting → restoring → loadingMap → inGame
 */

export interface AppContext {
  /**
   * Партия заведена обучением — п. 3.
   *
   * Обучающая партия отличается от обычной тремя вещами: она не спрашивает игрока ни о
   * чём (галактика, раса и соперник назначены), она стартует сама, минуя лобби, и в ней
   * показываются подсказки. Первые две живут здесь, третья — в `ui/tutorial`.
   */
  tutorial: boolean;
  /**
   * Партию заводит гость — backlog-promo, пункт 1. Она, как и обучение, лобби проскакивает:
   * гость пришёл играть одним нажатием, а ждать в пустом лобби ему некого — в чужие партии
   * гостей не пускают, и соперники у него только ИИ.
   */
  guest: boolean;
  /**
   * Тестовая партия администратора (25.10.2026): заводится своей ручкой и, как обучение, проскакивает лобби —
   * соперников у неё нет, ждать некого.
   */
  test: boolean;
  /** Имя игрока-человека, сохраняется между экранами. */
  playerName: string;
  /** Название родной звезды, выбранное игроком на входе в партию; пусто — имя от генератора. */
  homeStarName: string;
  /** Выбранный размер галактики; пусто — ещё не выбран, окно возьмёт умолчание сервера. */
  galaxySize: string;
  gameName: string;
  /** Идут ли в новой партии случайные галактические события — п. 11.1. */
  galacticEvents: boolean;
  /**
   * Сколько всего империй в партии, считая свою, — п. 3: в MOO II число соперников
   * выбирают в окне новой игры.
   */
  totalPlayers: number;
  /**
   * Пути к победе — п. 3, backlog-promo, пункт 2: совет, удержание Wardenhold и итог по
   * могуществу. Окно новой игры включает их по умолчанию; покорение действует всегда и
   * настройкой не является.
   */
  council: boolean;
  wardenholdVictory: boolean;
  mightVictory: boolean;
  /** Срок хода в секундах — backlog-promo, пункт 11; пусто — без срока. */
  turnSeconds?: number;
  /** Разрешить зрителей — field-backlog, пункт 59; по умолчанию нельзя. */
  spectators: boolean;
  /** Закрытая партия — пункт 67: только по приглашению; по умолчанию открытая. */
  inviteOnly: boolean;
  /** Ход итога по могуществу — пункт 24 («партия под вечер» — сотый). */
  mightTurn: number;
  /** Тихая галактика — пункт 186. */
  peacefulAi: boolean;
  /** Особенность галактики — пункт 94: RANDOM (умолчание окна), NONE или код. */
  galaxyFeature: string;
  /** Уровень сложности — пункт 9: умолчание окна — обычный. */
  aiSkill: string;
  /** Галактика недели — пункт 146: условия назначает сервер. */
  weekly: boolean;
  /** Раса, собранная игроком в конструкторе — п. 7: держится между экранами. */
  raceName: string;
  raceTraits: string[];
  /** Код выбранной готовой расы — п. 5; пусто — раса достанется по разнарядке. */
  raceCode: string;
  /** Знамя — цвет империи, п. 3.2; пусто — знамя расы. */
  banner: string;
  error: string | null;
  /** Партия, в которую нужно вернуться: из хранилища браузера или из сохранения. */
  session: StoredSession | null;
}

export type AppEvent =
  | { type: 'RETRY' }
  | { type: 'REFRESH_GAMES' }
  | {
      type: 'CREATE_GAME';
      /** Партия заводится обучением: стартует сама и идёт с подсказками. */
      tutorial?: boolean;
      /** Партию заводит гость: стартует сама, минуя лобби. */
      guest?: boolean;
      /** Тестовая партия администратора: своя ручка, стартует сама. */
      test?: boolean;
      playerName: string;
      homeStarName: string;
      raceName: string;
      raceTraits: string[];
      raceCode?: string;
      banner?: string;
      galaxySize: string;
      gameName: string;
      galacticEvents: boolean;
      totalPlayers: number;
      council?: boolean;
      wardenholdVictory?: boolean;
      mightVictory?: boolean;
      turnSeconds?: number;
      spectators?: boolean;
      inviteOnly?: boolean;
      mightTurn?: number;
      peacefulAi?: boolean;
      galaxyFeature?: string;
      aiSkill?: string;
      weekly?: boolean;
    }
  | {
      type: 'JOIN_GAME';
      gameId: string;
      /** Вход в лобби — СРАЗУ, до выбора расы (20.12.2026): поля выбора пусты, их доиграют в лобби. */
      playerName?: string;
      homeStarName?: string;
      raceName?: string;
      raceTraits?: string[];
      raceCode?: string;
      banner?: string;
    }
  | { type: 'START_GAME' }
  /** «Сыграть с людьми» — field-backlog, пункт 65: стол подбора вместо выбора партии. */
  | { type: 'QUICK_MATCH'; playerName: string }
  /** «Тем же составом» — пункт 149: новая партия по оконченной или вход в заведённую. */
  | { type: 'REMATCH'; gameId: string }
  | { type: 'END_TURN' }
  /** Ход посчитан — пришло подпиской: считал его тот, кто закончил последним. */
  | { type: 'TURN_ADVANCED' }
  /** Состав партии изменился: кто-то вошёл, стартовал или закончил ход. */
  | { type: 'PLAYERS_CHANGED' }
  /*
    Подъём партии (п. 10): из сохранения (saveId), из файла сейва (file) или из
    импортированного реплея с выбранного хода (replay) — вход один: сервер отвечает
    состоянием партии и пропуском игрока.
  */
  | { type: 'LOAD_SAVE'; saveId?: string; file?: string; replay?: { replayId: string; turn: number } }
  | { type: 'REJOIN_GAME'; gameId: string }
  /** Игрок вошёл в игру — п. 3.1: экран входа отдал пропуск учётной записи. */
  | { type: 'AUTHORIZED' }
  /** Выход из учётной записи: пропуск гасится, игрок возвращается к форме входа. */
  | { type: 'SIGN_OUT' }
  | { type: 'LEAVE' };

/** Партия идёт: после восстановления клиенту нужна карта, а не экран лобби. */
const isStarted = (details: GameDetails): boolean => details.game.status === 'IN_PROGRESS';

const sessionOf = (details: GameDetails, credentials: StoredSession['credentials']): StoredSession => ({
  gameId: details.game.id,
  gameName: details.game.name,
  credentials,
  savedAt: new Date().toISOString(),
});

/**
 * Сообщение об ошибке для игрока — вместе с подробностями сервера.
 *
 * Сервер к «Запрос не прошёл валидацию» прикладывает список полей, из-за которых запрос
 * отклонён, — без него игрок видит только возврат на прошлый экран и не понимает, что
 * исправить. Так и вышло с длинным названием партии: игра не создавалась, а причина
 * оставалась в `details`, которые клиент выбрасывал.
 */
const message = (error: unknown): string => {
  if (!(error instanceof GameApiError)) {
    return t('error.unknown');
  }
  return error.details.length > 0
    ? `${error.message}: ${error.details.join('; ')}`
    : error.message;
};

/**
 * Перечитывает всё, что меняет ход — п. 11.1.
 *
 * Ход трогает всю галактику: колонии выросли, стройки продвинулись, очки исследований
 * начислены, шпионы отработали. Поэтому за ходом сразу идут карта, исследования и
 * состояние империи — иначе соседний экран остался бы с прошлым ходом.
 *
 * Вызывается и после своего конца хода, и по событию от сервера: ход считает тот, кто
 * закончил последним, а остальные узнают о нём подпиской.
 */
async function refreshAfterTurn(): Promise<void> {
  const { game, credentials } = useGameStore.getState();
  if (!game || !credentials) {
    return;
  }
  const [details, map, research, espionage, fleet, report, encounters] = await Promise.all([
    gameApi.getGame(game.id),
    gameApi.getMap(game.id, credentials.accessToken, readRevealGalaxy()),
    gameApi.getResearch(game.id, credentials.accessToken),
    gameApi.getEspionage(game.id, credentials.accessToken),
    gameApi.getFleet(game.id, credentials.accessToken),
    gameApi.getTurnReport(game.id, credentials.accessToken),
    gameApi.getEncounters(game.id, credentials.accessToken),
  ]);
  const store = useGameStore.getState();
  store.setLobby(details.game, details.players);
  store.setMap(map);
  store.setResearch(research);
  store.setEmpire(espionage, fleet);
  store.setTurnReport(report);
  store.setEncounters(encounters);
  store.setWaitingFor([]);
  // Ход наступил, пока вкладка не на виду, — сказать об этом (backlog-promo, пункт 11).
  // В отпуске (пункт 177) не зовут: ИИ ведёт империю, и отпуск в том и состоит, что партия
  // о себе не напоминает.
  const me = details.players.find((player) => player.id === credentials.playerId);
  if (!me?.vacationUntil) {
    noticeYourTurn(details.game.turn, details.game.name);
  }

  // Достроенная колониальная база ждёт, какую планету заселить — п. 4.1. Экран системы
  // открывается сам: иначе игроку пришлось бы искать по карте, где именно база готова.
  const playerId = credentials.playerId;
  const waiting = map.systems.find((system) =>
    system.planets.some((planet) => planet.colonyBaseReady && planet.ownerPlayerId === playerId),
  );
  if (waiting) {
    store.setOpenedSystem(waiting);
  }
}

export const appMachine = setup({
  types: {
    context: {} as AppContext,
    events: {} as AppEvent,
  },
  actors: {
    /** Подключение к серверу: проверка доступности и загрузка справочников. */
    loadReference: fromPromise(async () => {
      await gameApi.health();
      const [galaxySizes, planetClimates, races, raceDesign, researchTree] = await Promise.all([
        gameApi.reference.galaxySizes(),
        gameApi.reference.planetClimates(),
        gameApi.reference.races(),
        gameApi.reference.raceTraits(),
        gameApi.reference.research(),
      ]);
      useGameStore
        .getState()
        .setReference({ galaxySizes, planetClimates, races, raceDesign, researchTree });
      return galaxySizes;
    }),

    /**
     * Список открытых игр — п. 3.1, и заодно своих.
     *
     * Свои партии берутся тем же движением: обновляют список одной кнопкой «обновить», и
     * разводить их по двум запросам в разное время значило бы показывать рядом два разной
     * свежести списка. Отказ по своим партиям список открытых не роняет: пропуск записи
     * мог протухнуть, и тогда меню всё равно обязано показать открытые.
     */
    loadGames: fromPromise(async () => {
      const games = await gameApi.listGames(true);
      useGameStore.getState().setOpenGames(games);
      useGameStore.getState().setMyGames(await gameApi.myGames().catch(() => []));
      return games;
    }),

    createGame: fromPromise(
      async ({
        input,
      }: {
        input: {
          gameName: string;
          galaxySize: string;
          playerName: string;
          homeStarName: string;
          raceName: string;
          raceTraits: string[];
          raceCode: string;
          banner: string;
          galacticEvents: boolean;
          totalPlayers: number;
          tutorial: boolean;
          guest: boolean;
          test: boolean;
          council: boolean;
          wardenholdVictory: boolean;
          mightVictory: boolean;
          turnSeconds?: number;
          spectators: boolean;
          inviteOnly: boolean;
          mightTurn: number;
          peacefulAi: boolean;
          galaxyFeature: string;
          aiSkill: string;
          weekly: boolean;
        };
      }) => {
        const joined = await (input.test ? gameApi.createTestGame : gameApi.createGame)({
          name: input.gameName,
          galaxySize: input.galaxySize,
          playerName: input.playerName,
          homeStarName: input.homeStarName,
          raceName: input.raceName,
          raceTraits: input.raceTraits,
          raceCode: input.raceCode || undefined,
          banner: input.banner || undefined,
          galacticEvents: input.galacticEvents,
          totalPlayers: input.totalPlayers,
          /*
            Совет выключается только у обучения, а не задаётся всегда: у обычной партии
            это выбор сервера, и подставлять за него `true` значило бы решать за него.
          */
          council: input.tutorial ? false : input.council,
          // Обучение кончается тогда, когда игрок научился, а не по чужой победе: новые
          // пути к победе у него выключены так же, как совет.
          wardenholdVictory: input.tutorial ? false : input.wardenholdVictory,
          mightVictory: input.tutorial ? false : input.mightVictory,
          // Срок хода нужен партии людей; обучению торопиться некуда.
          turnSeconds: input.tutorial ? undefined : input.turnSeconds,
          // Зрители — с согласия создателя (пункт 59); у обучения смотреть не на что.
          spectators: input.tutorial ? undefined : input.spectators || undefined,
          // Закрытая партия (пункт 67): у обучения звать некого.
          inviteOnly: input.tutorial ? undefined : input.inviteOnly || undefined,
          // Партия под вечер (пункт 24) и тихая галактика (пункт 186) — не у обучения.
          mightTurn: input.tutorial || input.mightTurn === 300 ? undefined : input.mightTurn,
          peacefulAi: input.tutorial ? undefined : input.peacefulAi || undefined,
          // Особенность галактики (пункт 94): обучение — без неё, оно учит обычной игре.
          galaxyFeature: input.tutorial ? undefined : input.galaxyFeature,
          // Уровень сложности (пункт 9): обучение берёт свой (новичок назначает сервер).
          aiSkill: input.tutorial ? undefined : input.aiSkill,
          weekly: input.weekly || undefined,
          // Учебная партия в звания не идёт (пункт 41).
          tutorial: input.tutorial || undefined,
          // Раса из кабинета (пункт 99): взятая по чужой ссылке засчитывается автору.
          raceTemplateId: takeChosenRaceTemplate(),
          // Свой набор справочников основателя (пункт 42) — не у обучения и не у недели.
          modId: input.tutorial || input.weekly ? undefined : takeChosenMod(),
        });
        useGameStore.getState().setLobby(joined.game, joined.players, joined.credentials);
        writeActiveSession(sessionOf(joined, joined.credentials));
        /*
          Метка обучения ставится здесь, а не в меню: только тут известен идентификатор
          заведённой партии, а подсказки показываются ИМЕННО В НЕЙ — обучающая партия
          остаётся обычной, рядом с ней можно завести ещё одну.
        */
        /*
          Гостевая партия ведёт за руку тоже (backlog-promo, пункт 14): гость — это и есть
          новичок, а отдельное обучение ему не показывается (сервер подменил бы его гостевой
          партией). Подсказки те же и так же закрываются — кнопкой «закончить обучение».
        */
        if (input.tutorial || input.guest) {
          // Сделанное до карты (пункт 53): вход в партию — всегда, выбор расы и знамени с именами —
          // если игрок их выбирал (знамя приходит только с экрана выбора; обучение и быстрый
          // старт выбирают за него).
          writeTutorial({
            gameId: joined.game.id, step: 0, tutorial: Boolean(input.tutorial),
            given: input.banner ? 3 : 1,
          });
        }
        return joined;
      },
    ),

    rematch: fromPromise(async ({ input }: { input: { gameId: string } }) => {
      const joined = await gameApi.rematch(input.gameId);
      useGameStore.getState().setLobby(joined.game, joined.players, joined.credentials);
      writeActiveSession(sessionOf(joined, joined.credentials));
      return joined;
    }),

    quickMatch: fromPromise(async ({ input }: { input: { playerName: string } }) => {
      const joined = await gameApi.quickMatch(input.playerName);
      useGameStore.getState().setLobby(joined.game, joined.players, joined.credentials);
      writeActiveSession(sessionOf(joined, joined.credentials));
      return joined;
    }),

    joinGame: fromPromise(
      async ({
        input,
      }: {
        // Выбор может быть пуст — вход в лобби идёт сразу (20.12.2026): имя даст учётная
        // запись, расу и знамя подберёт сервер, игрок доиграет выбор уже в лобби.
        input: {
          gameId: string;
          playerName?: string;
          homeStarName?: string;
          raceName?: string;
          raceTraits?: string[];
          raceCode?: string;
          banner?: string;
        };
      }) => {
        const joined = await gameApi.joinGame(
          input.gameId,
          input.playerName,
          input.homeStarName,
          input.raceName,
          input.raceTraits,
          input.raceCode || undefined,
          input.banner || undefined,
          takeChosenRaceTemplate(),
        );
        useGameStore.getState().setLobby(joined.game, joined.players, joined.credentials);
        writeActiveSession(sessionOf(joined, joined.credentials));
        return joined;
      },
    ),

    /**
     * Возврат в партию по ссылке из хранилища браузера: после перезагрузки страницы
     * и при загрузке сохранения. Состояние партии лежит на сервере, клиент забирает
     * его заново — так восстановленная игра ничем не отличается от только что начатой.
     */
    restoreSession: fromPromise(
      async ({ input }: { input: { session: StoredSession | null } }) => {
        const session = input.session;
        if (!session) {
          throw new GameApiError(0, t('error.noSavedGame'));
        }
        const details = await gameApi.getGame(session.gameId);
        useGameStore.getState().setLobby(details.game, details.players, session.credentials);
        writeActiveSession(sessionOf(details, session.credentials));
        return details;
      },
    ),

    /**
     * Загрузка сохранённой партии: сервер поднимает из слепка новую партию, клиент получает
     * её состояние и пропуск игрока — дальше всё как в только что начатой игре. Партия из
     * реплея (п. 10) входит той же дорогой — с выбранного хода.
     */
    loadSave: fromPromise(async ({ input }: { input: {
      saveId?: string; file?: string; replay?: { replayId: string; turn: number };
    } }) => {
      // Партия из файла (пункт 160) и из реплея (п. 10) входит той же дорогой, что и из сохранения.
      const joined = input.replay !== undefined
        ? await gameApi.replayLoad(input.replay.replayId, input.replay.turn)
        : input.file !== undefined
          ? await gameApi.importSave(input.file)
          : await gameApi.loadSave(input.saveId!);
      useGameStore.getState().setLobby(joined.game, joined.players, joined.credentials);
      writeActiveSession(sessionOf(joined, joined.credentials));
      return joined;
    }),

    /**
     * Возврат в свою партию — п. 3.
     *
     * Отдельный вход, а не загрузка сохранения: партия уже идёт, поднимать нечего, нужен
     * лишь пропуск своего места. Дальше всё как после загрузки — состояние партии и карта.
     */
    /**
     * Одно нажатие от значка до своего хода — field-backlog, пункт 194: открыв игру без
     * партии в этом браузере (другая машина, новая вкладка после выхода), игрок попадает не
     * в меню, а в свою последнюю идущую партию. «Последняя» — первая в «Ваших партиях»:
     * сервер ставит идущие по последнему посчитанному ходу. Сданная (пункт 81) и не начатая
     * в счёт не идут. Нечего открыть — пусто, и машина идёт в меню.
     */
    resumeLastGame: fromPromise(async (): Promise<GameDetails | null> => {
      // Открытый поверх меню экран (пульт, мастерская, настройки) — это место, куда игрок
      // вернулся нарочно: перезагрузив его, он ждёт его же, а не карту.
      if (readMenuScreen() !== null) {
        return null;
      }
      // Пришёл по приглашению (пункт 15) — в меню, где его ждёт окно приглашения, а не в
      // свою прошлую партию.
      if (pendingInvite() !== null) {
        return null;
      }
      const mine = await gameApi.myGames().catch(() => []);
      useGameStore.getState().setMyGames(mine);
      const last = mine.find((game) => game.status === 'IN_PROGRESS' && game.yourConcededTurn === undefined);
      if (!last) {
        return null;
      }
      const joined = await gameApi.rejoinGame(last.id);
      useGameStore.getState().setLobby(joined.game, joined.players, joined.credentials);
      writeActiveSession(sessionOf(joined, joined.credentials));
      return joined;
    }),

    rejoinGame: fromPromise(async ({ input }: { input: { gameId: string } }) => {
      const joined = await gameApi.rejoinGame(input.gameId);
      useGameStore.getState().setLobby(joined.game, joined.players, joined.credentials);
      writeActiveSession(sessionOf(joined, joined.credentials));
      return joined;
    }),

    startGame: fromPromise(async () => {
      const { game, credentials } = useGameStore.getState();
      if (!game || !credentials) {
        throw new GameApiError(0, t('error.noActiveGame'));
      }
      const details = await gameApi.startGame(game.id, credentials.accessToken);
      useGameStore.getState().setLobby(details.game, details.players);
      return details;
    }),

    /**
     * Конец хода игрока — п. 11.1.
     *
     * Игрок объявляет, что закончил, и ждёт остальных: галактика считается, когда
     * закончили все люди партии. Если пересчёт случился по этому же запросу — перечитываем
     * всё, что ход поменял; если нет — запоминаем, кого ждём, и ждём события от сервера.
     */
    endTurn: fromPromise(async () => {
      const { game, credentials } = useGameStore.getState();
      if (!game || !credentials) {
        throw new GameApiError(0, t('error.noActiveGame'));
      }
      const result = await gameApi.endTurn(game.id, credentials.accessToken);
      useGameStore.getState().setLobby(result.state.game, result.state.players);
      useGameStore.getState().setWaitingFor(result.waitingFor);

      if (!result.advanced) {
        return result;
      }

      useGameStore.getState().setTurnReport(result.report ?? null);
      /*
        Новый ход — на экране СРАЗУ, по ответу конца хода (12.10.2026, замер хозяина проекта): в
        нём уже номер хода, казна, состав партии и отчёт. Карта, наука, флот и встречи
        дочитываются следом и кнопку хода не держат — прежде игрок ждал ещё 0,1–0,4 с, пока
        придут все семь ответов. Сбой дочитывания — строка в списке сбоев: ход уже посчитан, и
        следующее действие или событие партии перечитает состояние снова.
      */
      void refreshAfterTurn().catch((failure: unknown) =>
        recordFault('request', `после хода: ${String(failure)}`));
      return result;
    }),

    /** Ход посчитал кто-то другой: перечитываем состояние по событию подписки. */
    refreshTurn: fromPromise(async () => {
      await refreshAfterTurn();
    }),

    /** Состав партии изменился: обновляем только его, галактику трогать незачем. */
    refreshPlayers: fromPromise(async () => {
      const { game } = useGameStore.getState();
      if (!game) {
        return;
      }
      const details = await gameApi.getGame(game.id);
      useGameStore.getState().setLobby(details.game, details.players);
    }),

    /**
     * Подписка на события партии — п. 11.1.
     *
     * Пока игрок думает над ходом, партия живёт: соседи заканчивают ходы, галактика
     * пересчитывается. Опрашивать сервер ради этого пришлось бы постоянно и всем, поэтому
     * сервер сам присылает события, а машина превращает их в переходы.
     */
    gameEvents: fromCallback(({ sendBack }) => {
      const { game, credentials } = useGameStore.getState();
      if (!game || !credentials) {
        return () => undefined;
      }
      return gameApi.subscribe(game.id, credentials.accessToken, (event) => {
        if (event.type === 'TURN_ADVANCED') {
          setTurnPhase(null);
          sendBack({ type: 'TURN_ADVANCED' });
        }
        // Какая фаза конца хода идёт — пункт 100: только показ, переходов машины нет.
        if (event.type === 'TURN_PHASE' && event.text) {
          setTurnPhase({ turn: event.turn ?? 0, code: event.text });
        }
        if (event.type === 'PLAYER_READY' || event.type === 'PLAYER_JOINED') {
          sendBack({ type: 'PLAYERS_CHANGED' });
        }
        // Короткий знак (пункт 183): переходов нет — панель и строка над картой перечитают сами.
        if (event.type === 'SIGNAL') {
          bumpSignals();
        }
      });
    }),

    /**
     * Карта генерируется на сервере при старте, клиент её только загружает. Вместе с
     * картой приходит состояние исследований — п. 9: оно серверное и нужно сразу,
     * потому что правая панель показывает текущее исследование.
     */
    loadMap: fromPromise(async () => {
      const { game, credentials } = useGameStore.getState();
      if (!game || !credentials) {
        throw new GameApiError(0, t('error.noActiveGame'));
      }
      const [map, research, espionage, fleet, report, encounters] = await Promise.all([
        gameApi.getMap(game.id, credentials.accessToken, readRevealGalaxy()),
        gameApi.getResearch(game.id, credentials.accessToken),
        gameApi.getEspionage(game.id, credentials.accessToken),
        gameApi.getFleet(game.id, credentials.accessToken),
        gameApi.getTurnReport(game.id, credentials.accessToken),
        gameApi.getEncounters(game.id, credentials.accessToken),
      ]);
      useGameStore.getState().setMap(map);
      useGameStore.getState().setResearch(research);
      useGameStore.getState().setEmpire(espionage, fleet);
      // Итоги прошлого хода и незакрытые встречи флотов — то же, что после конца хода:
      // игрок мог перезагрузить страницу, не прочитав их (п. 11.1, п. 8).
      useGameStore.getState().setTurnReport(report);
      useGameStore.getState().setEncounters(encounters);
      return map;
    }),

    /** Обновление состава лобби, пока хост не стартовал игру — п. 3.2. */
    pollLobby: fromPromise(async () => {
      const { game } = useGameStore.getState();
      if (!game) {
        return null;
      }
      const details = await gameApi.getGame(game.id);
      useGameStore.getState().setLobby(details.game, details.players);
      return details;
    }),
  },
  actions: {
    clearError: assign({ error: null }),
    storeError: assign({ error: ({ event }) => message((event as { error?: unknown }).error) }),
    publishError: ({ context }) => useGameStore.getState().setError(context.error),
    // Сообщение об ошибке живёт до следующего экрана: там его гасим и в хранилище тоже,
    // иначе ошибка прошлого шага висела бы поверх нового экрана.
    hideError: () => useGameStore.getState().setError(null),
    // Выход в главное меню: партия на сервере остаётся, но клиент в неё больше
    // не возвращается — ни сейчас, ни после перезагрузки страницы.
    resetGame: assign(() => {
      clearActiveSession();
      clearView();
      clearTutorial();
      useGameStore.getState().reset();
      // Признак обучения гаснет вместе с партией: иначе следующая обычная партия
      // проскочила бы лобби и стартовала сама.
      return { tutorial: false, guest: false, test: false };
    }),
    readSession: assign({ session: () => readActiveSession() }),
    /*
      Вход в игру — п. 3.1. Пропуск учётной записи поднимается из хранилища браузера до
      первого запроса: без него сервер не пустит ни в новую партию, ни в чужую, ни в
      сохранение.
    */
    restoreAccount: () => restoreAccount(),
    /*
      Выход из учётной записи — п. 3.1: гасим пропуск на сервере и забываем всё своё.
      Партию на сервере это не трогает: игрок в неё вернётся, войдя заново.
    */
    signOut: () => {
      gameApi.logoutAccount().catch(() => undefined);
      clearAccount();
      clearActiveSession();
      clearView();
      useGameStore.getState().reset();
    },
    forgetSession: assign({
      session: () => {
        clearActiveSession();
        return null;
      },
    }),
  },
  guards: {
    // Пришёл по приглашению (пункт 15) — открытую партию не поднимаем: ждёт окно приглашения в
    // меню, и иначе ссылка друга молча уводила бы в свою прошлую партию.
    hasSession: ({ context }) => context.session !== null && pendingInvite() === null,
    /**
     * Партия стартует сама, минуя лобби: обучение (соперник один и он ИИ) и гостевая
     * партия (соперники только ИИ, людей к гостю не пускают).
     */
    skipsLobby: ({ context }) => context.tutorial || context.guest || context.test,
    /**
     * Не авторизован — п. 3.1: дальше экрана входа игрока не пускают.
     *
     * Ссылка из письма (`?confirm=`) тоже ведёт на экран входа, даже когда запись в браузере
     * есть: подтверждение разбирает он. Так открывает письмо гость, который зарегистрировался,
     * не выходя из записи (field-backlog, пункт 1), — без этого ссылка молча пропадала бы, а
     * запись оставалась гостевой.
     */
    noAccount: () =>
      readAccount() === null || new URLSearchParams(window.location.search).has('confirm'),
    isStartedGame: ({ event }) => isStarted((event as unknown as { output: GameDetails }).output),
    resumedStartedGame: ({ event }) => {
      const output = (event as unknown as { output: GameDetails | null }).output;
      return output !== null && isStarted(output);
    },
  },
}).createMachine({
  id: 'sddnw',
  initial: 'connecting',
  /*
    Выход из учётной записи возможен с любого экрана, включая партию, — п. 3.1: событие
    верхнего уровня, а не своё у каждого состояния. Партия при этом остаётся на сервере,
    уходит только этот клиент.
  */
  on: {
    SIGN_OUT: { target: '.auth', actions: ['signOut', 'hideError'] },
  },
  context: {
    tutorial: false,
    guest: false,
    test: false,
    playerName: t('player.default'),
    homeStarName: '',
    /*
      Пусто — значит «размер ещё не выбран», и окно новой игры берёт тот, что сервер
      отметил умолчанием (`defaultChoice`, GalaxySize.DEFAULT). Прежде здесь стояло 'HUGE',
      и это значение ПЕРЕБИВАЛО серверное: признак сервера не срабатывал никогда. Правило
      должно жить в одном месте, иначе два умолчания однажды разъедутся.
    */
    galaxySize: '',
    gameName: '',
    // События включены, пока их не выключили, — как в оригинале (п. 11.1).
    galacticEvents: true,
    /*
      Четыре империи, а не восемь: первая партия на восьмерых — марафон, который новичок
      не доигрывает (трек техдолга, пункт 5). Настройку сервера (`total-players: 8`) это не
      трогает: она — ответ API для запроса, не назвавшего число, и на ней держится
      проверка прогона «старт: добор ИИ до 8». Окно же число называет всегда.
    */
    totalPlayers: 4,
    // Пути к победе включены по умолчанию — решение хозяина проекта (backlog-promo, п. 2). Итог по
    // могуществу — путь по выбору (09.10.2026): выключен, пока создатель партии его не включит.
    council: true,
    wardenholdVictory: true,
    mightVictory: false,
    spectators: false,
    inviteOnly: false,
    mightTurn: 300,
    peacefulAi: false,
    galaxyFeature: 'RANDOM',
    aiSkill: 'NORMAL',
    weekly: false,
    raceName: '',
    raceTraits: [],
    raceCode: '',
    banner: '',
    error: null,
    session: null,
  },
  states: {
    /** Подключение клиента к серверу. */
    connecting: {
      entry: ['clearError', 'hideError', 'readSession', 'restoreAccount'],
      invoke: {
        src: 'loadReference',
        onDone: [
          // До партии игрок называет себя — п. 3.1: без входа дальше не пускают.
          { target: 'auth', guard: 'noAccount' },
          // Игрок обновил страницу, не выходя из партии, — возвращаем его в неё.
          { target: 'restoring', guard: 'hasSession' },
          // Партии в этом браузере нет — сперва последняя партия записи (пункт 194).
          { target: 'resuming' },
        ],
        onError: { target: 'offline', actions: ['storeError', 'publishError'] },
      },
    },

    /**
     * Вход в игру — п. 3.1: регистрация и авторизация до всякой партии.
     *
     * Отсюда выходят только с пропуском учётной записи, поэтому справочники уже
     * загружены: экран входа стоит после подключения, а не до него — иначе неудачный
     * вход выглядел бы как недоступный сервер.
     */
    auth: {
      entry: ['clearError', 'hideError'],
      on: {
        AUTHORIZED: [
          { target: 'restoring', guard: 'hasSession' },
          { target: 'resuming' },
        ],
      },
    },

    /** Возврат в партию, из которой игрок не выходил: после перезагрузки страницы. */
    restoring: {
      entry: ['clearError', 'hideError'],
      invoke: {
        src: 'restoreSession',
        input: ({ context }) => ({ session: context.session }),
        onDone: [
          { target: 'loadingMap', guard: 'isStartedGame' },
          { target: 'lobby' },
        ],
        onError: {
          target: 'menu',
          actions: ['forgetSession', 'resetGame', 'storeError', 'publishError'],
        },
      },
    },

    /**
     * Своя последняя партия — field-backlog, пункт 194: вошедший без партии в браузере
     * открывает её сразу, а не меню. Сбой — тихо в меню: это удобство, а не условие входа.
     */
    resuming: {
      invoke: {
        src: 'resumeLastGame',
        onDone: [
          { target: 'loadingMap', guard: 'resumedStartedGame' },
          { target: 'menu' },
        ],
        onError: { target: 'menu', actions: 'resetGame' },
      },
    },

    offline: {
      on: { RETRY: 'connecting' },
    },

    /**
     * Главное меню: список игр, создание новой, присоединение к чужой.
     * Сообщение об ошибке здесь не гасится — именно сюда возвращают неудачные попытки
     * создать, найти или восстановить партию, и игрок должен увидеть причину.
     */
    menu: {
      entry: 'clearError',
      invoke: { src: 'loadGames' },
      on: {
        REFRESH_GAMES: { target: 'menu', reenter: true },
        CREATE_GAME: {
          target: 'creatingGame',
          actions: assign({
            tutorial: ({ event }) => event.tutorial ?? false,
            guest: ({ event }) => event.guest ?? false,
            test: ({ event }) => event.test ?? false,
            playerName: ({ event }) => event.playerName,
            homeStarName: ({ event }) => event.homeStarName,
            raceName: ({ event }) => event.raceName,
            raceTraits: ({ event }) => event.raceTraits,
            raceCode: ({ event }) => event.raceCode ?? '',
            banner: ({ event }) => event.banner ?? '',
            galaxySize: ({ event }) => event.galaxySize,
            gameName: ({ event }) => event.gameName,
            galacticEvents: ({ event }) => event.galacticEvents,
            totalPlayers: ({ event }) => event.totalPlayers,
            council: ({ event }) => event.council ?? true,
            wardenholdVictory: ({ event }) => event.wardenholdVictory ?? true,
            mightVictory: ({ event }) => event.mightVictory ?? true,
            turnSeconds: ({ event }) => event.turnSeconds,
            spectators: ({ event }) => event.spectators ?? false,
            inviteOnly: ({ event }) => event.inviteOnly ?? false,
            mightTurn: ({ event }) => event.mightTurn ?? 300,
            peacefulAi: ({ event }) => event.peacefulAi ?? false,
            galaxyFeature: ({ event }) => event.galaxyFeature ?? 'RANDOM',
            aiSkill: ({ event }) => event.aiSkill ?? 'NORMAL',
            weekly: ({ event }) => event.weekly ?? false,
          }),
        },
        JOIN_GAME: {
          target: 'joiningGame',
          actions: assign({
            playerName: ({ event }) => event.playerName ?? '',
            homeStarName: ({ event }) => event.homeStarName ?? '',
            raceName: ({ event }) => event.raceName ?? '',
            raceTraits: ({ event }) => event.raceTraits ?? [],
            raceCode: ({ event }) => event.raceCode ?? '',
            banner: ({ event }) => event.banner ?? '',
          }),
        },
        LOAD_SAVE: 'loadingSave',
        REJOIN_GAME: 'rejoiningGame',
        QUICK_MATCH: 'quickMatching',
        REMATCH: 'rematching',
      },
    },

    /** Тем же составом — пункт 149: в лобби новой партии. */
    rematching: {
      entry: ['clearError', 'hideError'],
      invoke: {
        src: 'rematch',
        input: ({ event }) => ({
          gameId: (event as Extract<AppEvent, { type: 'REMATCH' }>).gameId,
        }),
        onDone: { target: 'lobby' },
        onError: { target: 'menu', actions: ['storeError', 'publishError'] },
      },
    },

    /** Место за столом подбора — пункт 65: дальше лобби с отсчётом до автостарта. */
    quickMatching: {
      entry: ['clearError', 'hideError'],
      invoke: {
        src: 'quickMatch',
        input: ({ event }) => ({
          playerName: (event as Extract<AppEvent, { type: 'QUICK_MATCH' }>).playerName,
        }),
        onDone: { target: 'lobby' },
        onError: { target: 'menu', actions: ['storeError', 'publishError'] },
      },
    },

    /** Возврат в свою партию — п. 3: пропуск места выдаётся по учётной записи. */
    rejoiningGame: {
      entry: ['clearError', 'hideError'],
      invoke: {
        src: 'rejoinGame',
        input: ({ event }) => ({
          gameId: (event as Extract<AppEvent, { type: 'REJOIN_GAME' }>).gameId,
        }),
        onDone: [
          { target: 'loadingMap', guard: 'isStartedGame' },
          { target: 'lobby' },
        ],
        onError: { target: 'menu', actions: ['resetGame', 'storeError', 'publishError'] },
      },
    },

    /** Загрузка сохранённой партии — «Игра» → «Загрузить»; реплей — той же дорогой (п. 10). */
    loadingSave: {
      entry: ['clearError', 'hideError'],
      invoke: {
        src: 'loadSave',
        input: ({ event }) => ({
          saveId: (event as Extract<AppEvent, { type: 'LOAD_SAVE' }>).saveId,
          file: (event as Extract<AppEvent, { type: 'LOAD_SAVE' }>).file,
          replay: (event as Extract<AppEvent, { type: 'LOAD_SAVE' }>).replay,
        }),
        onDone: [
          { target: 'loadingMap', guard: 'isStartedGame' },
          { target: 'lobby' },
        ],
        onError: { target: 'menu', actions: ['resetGame', 'storeError', 'publishError'] },
      },
    },

    creatingGame: {
      invoke: {
        src: 'createGame',
        input: ({ context }) => ({
          gameName: context.gameName,
          galaxySize: context.galaxySize,
          playerName: context.playerName,
          homeStarName: context.homeStarName,
          raceName: context.raceName,
          raceTraits: context.raceTraits,
          raceCode: context.raceCode,
          banner: context.banner,
          galacticEvents: context.galacticEvents,
          totalPlayers: context.totalPlayers,
          tutorial: context.tutorial,
          guest: context.guest,
          test: context.test,
          council: context.council,
          wardenholdVictory: context.wardenholdVictory,
          mightVictory: context.mightVictory,
          turnSeconds: context.turnSeconds,
          spectators: context.spectators,
          inviteOnly: context.inviteOnly,
          mightTurn: context.mightTurn,
          peacefulAi: context.peacefulAi,
          galaxyFeature: context.galaxyFeature,
          aiSkill: context.aiSkill,
          weekly: context.weekly,
        }),
        onDone: { target: 'lobby' },
        onError: { target: 'menu', actions: ['storeError', 'publishError'] },
      },
    },

    joiningGame: {
      invoke: {
        src: 'joinGame',
        input: ({ context, event }) => ({
          gameId: (event as Extract<AppEvent, { type: 'JOIN_GAME' }>).gameId,
          playerName: context.playerName,
          homeStarName: context.homeStarName,
          raceName: context.raceName,
          raceTraits: context.raceTraits,
          raceCode: context.raceCode,
          banner: context.banner,
        }),
        onDone: { target: 'lobby' },
        onError: { target: 'menu', actions: ['storeError', 'publishError'] },
      },
    },

    /** Лобби: ждём игроков, хост может стартовать в любой момент — п. 3.2. */
    lobby: {
      entry: ['clearError', 'hideError'],
      /*
        Обучение лобби проскакивает: второго человека там ждать не от кого — соперник
        один и он машинный, — а пустой экран со списком свободных мест первым делом
        объяснил бы новичку то, чего в его партии нет.
      */
      always: { target: 'startingGame', guard: 'skipsLobby' },
      /*
        Партию стартовал не этот игрок — создатель или часы стола подбора (пункт 65): опрос лобби
        видит её идущей и ведёт на карту. Прежде лобби этого не замечало вовсе, и вошедший в чужую
        партию оставался перед списком мест после её старта.
      */
      invoke: { src: 'pollLobby', onDone: { target: 'loadingMap', guard: 'resumedStartedGame' } },
      after: {
        3000: { target: 'lobby', reenter: true },
      },
      on: {
        START_GAME: 'startingGame',
        LEAVE: { target: 'menu', actions: 'resetGame' },
      },
    },

    startingGame: {
      invoke: {
        src: 'startGame',
        onDone: { target: 'loadingMap' },
        onError: { target: 'lobby', actions: ['storeError', 'publishError'] },
      },
    },

    loadingMap: {
      invoke: {
        src: 'loadMap',
        onDone: { target: 'inGame' },
        onError: { target: 'lobby', actions: ['storeError', 'publishError'] },
      },
    },

    /**
     * Игра идёт: карта галактики отрисована, работают экраны HUD.
     *
     * Конец хода — вложенное состояние, а не соседнее: экран остаётся тем же, и вход
     * в inGame при возврате не повторяется, поэтому сообщение о неудавшемся ходе
     * не гаснет сразу же.
     */
    inGame: {
      entry: ['clearError', 'hideError'],
      initial: 'idle',
      // Подписка живёт всё время партии: события приходят и пока игрок думает над ходом.
      invoke: { src: 'gameEvents' },
      states: {
        idle: {
          on: {
            END_TURN: 'endingTurn',
            TURN_ADVANCED: 'refreshing',
            PLAYERS_CHANGED: 'refreshingPlayers',
          },
        },
        /**
         * Свой конец хода событий не слушает: он и так перечитает состояние, когда
         * сервер ответит. Иначе своё же «ход посчитан» обрывало бы собственный запрос.
         */
        endingTurn: {
          invoke: {
            src: 'endTurn',
            onDone: { target: 'idle' },
            onError: { target: 'idle', actions: ['storeError', 'publishError'] },
          },
        },
        /**
         * Ход посчитал кто-то другой: перечитываем галактику. Отдельное состояние нужно,
         * чтобы событие, пришедшее во время своего конца хода, не запускало второй
         * пересчёт поверх первого.
         */
        refreshing: {
          invoke: {
            src: 'refreshTurn',
            onDone: { target: 'idle' },
            onError: { target: 'idle', actions: ['storeError', 'publishError'] },
          },
          // Следующий ход посчитался, пока читали предыдущий: начинаем чтение заново.
          on: { TURN_ADVANCED: { target: 'refreshing', reenter: true } },
        },
        /** Кто-то вошёл или закончил ход: обновляем только состав партии. */
        refreshingPlayers: {
          invoke: {
            src: 'refreshPlayers',
            onDone: { target: 'idle' },
            onError: { target: 'idle' },
          },
          // Ход важнее состава: он меняет всё, а состав придёт вместе с ним.
          on: { TURN_ADVANCED: 'refreshing' },
        },
      },
      on: {
        LOAD_SAVE: { target: 'loadingSave', actions: 'resetGame' },
        LEAVE: { target: 'menu', actions: 'resetGame' },
      },
    },
  },
});
