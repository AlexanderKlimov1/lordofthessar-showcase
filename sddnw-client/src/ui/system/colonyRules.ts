import type { Colony, Planet } from '../../api/types';

/**
 * Правила колонии, повторённые на клиенте, — п. 4.1.1 и п. 10.
 *
 * Считаются те же формулы, что на сервере, и по одной причине: житель переносится между
 * занятиями мгновенно, и выработка с приростом должны меняться вместе с ним, не дожидаясь
 * ответа. Ставки и прибавки приходят готовыми числами, поэтому повторяется только
 * арифметика. Источник истины — сервер: его ответ заменяет планету целиком.
 */

/**
 * Сколько грузовиков занимает житель в рейсе между системами — п. 4.1.1, правило MOO II
 * (21.10.2026): пять, то есть один заказ грузового флота. Тот же счёт, что на сервере
 * (`PopulationCalculator.FREIGHTERS_PER_POPULATION`).
 */
export const FREIGHTERS_PER_COLONIST = 5;

export interface Jobs {
  farmers: number;
  workers: number;
  scientists: number;
}

/**
 * Сколько производства уходит на уборку за собой — п. 10, правило MOO II.
 *
 * Из добытого вычитается твёрдая прибавка зданий (заводы и рудники не чадят), остаток
 * делится очистными сооружениями, из него вычитается терпимость планеты, и половина
 * оставшегося уходит на уборку — с округлением вверх. Считается здесь вместе с
 * выработкой по той же причине, что и всё в этом файле: жителя переносят мгновенно, и
 * грязь должна меняться вместе с ним.
 */
export const pollution = (colony: Colony, produced: number, clean: number): number => {
  if (colony.pollutionFree) {
    return 0;
  }
  const dirty = Math.max(0, produced - clean);
  const over = dirty - colony.pollutionTolerance * colony.pollutionDivisor;
  if (over <= 0) {
    return 0;
  }
  return Math.min(produced, Math.ceil(over / (2 * colony.pollutionDivisor)));
};

/**
 * Что колония даёт за ход при таком распределении жителей.
 *
 * Производство отдаётся дважды: `mined` — добытое жителями, `production` — то, что
 * осталось колонии после уборки. Стройке достаётся второе, а первое нужно, чтобы было
 * видно, откуда взялась разница.
 */
/**
 * Процент строя, тяжести и морали — п. 7, п. 10.1: берётся от выработки всех работников
 * разом и округляется (ROUND), как на сервере (`PopulationCalculator.percent`). Твёрдые
 * прибавки зданий под него не попадают.
 */
/** Производства на единицу еды пищевых репликаторов — `PopulationCalculator.REPLICATOR_PRODUCTION_PER_FOOD`. */
export const REPLICATOR_PRODUCTION_PER_FOOD = 2;

// Округление — ROUND (половина вверх), как на сервере (`PopulationCalculator.percent`, формула MOO II, 24.10.2026);
// выработка жителя бывает дробной (полторы еды у плохих фермеров), поэтому округляется и без процентов.
const withPercent = (amount: number, percent: number | undefined): number =>
  Math.floor((amount * (100 + (percent ?? 0))) / 100 + 0.5 + 1e-9);

export const output = (colony: Colony, jobs: Jobs) => {
  // Переработка рециклотрона идёт с каждого жителя, а не с рабочего, — п. 10, и она же
  // вместе с твёрдым производством зданий составляет чистую часть добычи.
  const people = jobs.farmers + jobs.workers + jobs.scientists;
  const clean = colony.productionFlat + people * colony.productionPerColonist;
  const mined = withPercent(jobs.workers * colony.productionPerWorker, colony.productionPercent) + clean
    + (colony.productionDirtyFlat ?? 0);
  const waste = pollution(colony, mined, clean);
  const grown = withPercent(jobs.farmers * colony.foodPerFarmer, colony.foodPercent) + colony.foodFlat;
  // Пищевые репликаторы (`ColonyService.replicated`): недостающее после подвоза делается из
  // производства — классика MOO II, единица еды за `REPLICATOR_PRODUCTION_PER_FOOD` производства
  // (и кредит из дохода, его считает сервер), — но не больше, чем производство оплатит.
  const lack = Math.max(0, colony.foodConsumption - grown - colony.foodDelivered);
  const replicated = colony.foodReplicator
    ? Math.min(lack, Math.max(0, Math.floor((mined - waste) / REPLICATOR_PRODUCTION_PER_FOOD)))
    : 0;
  return {
    food: grown + replicated,
    mined,
    pollution: waste,
    production: mined - waste - replicated * REPLICATOR_PRODUCTION_PER_FOOD,
    research: withPercent(jobs.scientists * colony.researchPerScientist, colony.researchPercent) + colony.researchFlat,
  };
};

/**
 * Прибавка к рождаемости от домов — п. 10: всё производство колонии уходит в жильё.
 * Колония, которая дома не строит, не получает ничего.
 */
export const housingBonusPercent = (
  colony: Colony,
  production: number,
  population: number,
): number =>
  colony.projectCode === 'HOUSING' && population > 0
    ? Math.floor((production * 40) / population)
    : 0;

/**
 * Прирост населения колонии за ход в тысячах жителей — формула MOO II, п. 4.1.1.
 *
 * Подвоз еды грузовым флотом (`colony.foodDelivered`) считает сервер: он знает все
 * колонии империи, а клиент — только открытую. Здесь он просто прибавляется к своей еде,
 * иначе накормленная колония в прогнозе всё равно голодала бы.
 */
export const growthK = (planet: Planet, colony: Colony, jobs: Jobs): number => {
  const { food, production } = output(colony, jobs);
  const foodLack = Math.max(0, planet.population - food - colony.foodDelivered);
  const capacity = colony.maxPopulation;
  const freeSpace = Math.max(0, capacity - planet.population);
  const basic = Math.floor(Math.sqrt((2000 * planet.population * freeSpace) / capacity));
  const bonus = colony.medicineBonusPercent + housingBonusPercent(colony, production, planet.population);
  return Math.floor((basic * (100 + bonus)) / 100) + colony.growthFlatK - 50 * foodLack;
};

/**
 * Резерв грузовиков под подвоз еды — прикидка тем же правилом, что сервер (п. 18, 21.12.2026):
 * грузовик везёт единицу еды, нужда — меньшее из излишка кормильц и нехватки голодающих.
 * Рейс жителей больше не может занять эти грузовики: окно переноса вычитает резерв из
 * свободных, и его предел обещает ровно то, что разрешит сервер (`transfer.noFreighters`).
 * Числа — из карточек колоний (`colony.food` у сервера уже с репликаторами, и колония,
 * кормящая себя сама, в нехватку не попадает); блокированные колонии подвоз минует.
 */
export const foodFreightersNeeded = (colonies: Colony[]): number => {
  let surplus = 0;
  let deficit = 0;
  for (const colony of colonies) {
    if (colony.blockaded) {
      continue;
    }
    const balance = colony.food - colony.foodConsumption;
    if (balance > 0) {
      surplus += balance;
    } else if (balance < 0) {
      deficit += -balance;
    }
  }
  return Math.min(surplus, deficit);
};

/**
 * Через сколько ходов у колонии появится следующий колонист при нынешнем приросте (24.10.2026, решение хозяина
 * проекта): колонист — целая тысяча жителей (`PlanetEntity.populationK`), прирост идёт тысячами за ход. Пусто —
 * колонист не появится: прироста нет, колония убывает или уже полна.
 */
export const nextColonistTurns = (populationK: number, maxPopulation: number, growthK: number): number | null => {
  const people = Math.floor(populationK / 1000);
  if (growthK <= 0 || people >= maxPopulation) {
    return null;
  }
  return Math.max(1, Math.ceil(((people + 1) * 1000 - populationK) / growthK));
};

/**
 * Сколько тысяч жителей за ход колонии прибавляют дома — разница прироста с домами и без них при той же
 * расстановке (23.10.2026, решение хозяина проекта: рядом с домами в стройке видно не только процент, но и
 * прирост колонии, и долю домов в нём). Колония, что дома не строит, прибавки не получает — ноль.
 */
export const housingGrowthK = (planet: Planet, colony: Colony): number => {
  if (colony.projectCode !== 'HOUSING') {
    return 0;
  }
  const served = { farmers: colony.farmers, workers: colony.workers, scientists: colony.scientists };
  return Math.max(0, growthK(planet, colony, served) - growthK(planet, { ...colony, projectCode: 'TRADE_GOODS' }, served));
};

/**
 * Сводка колонии при ЭТОЙ расстановке жителей — шапка экрана колонии и строка списка колоний
 * (21.10.2026, баг хозяина проекта: грязь, еда и прирост менялись только с ответом сервера, а
 * запас терпимости — не менялся вовсе).
 *
 * Берётся число сервера и к нему прибавляется разница, которую дала перестановка: сервер знает
 * подвоз, лидеров и зданий больше одной колонии, а клиенту надо лишь сдвинуть его итог вместе с
 * переставленными жителями — так же, как это делают строки жителей. Запас терпимости считается
 * целиком здесь: это то, сколько ещё грязной добычи планета стерпит при этой расстановке, и
 * неизменная терпимость планеты на его месте врала с первого же переставленного рабочего.
 */
export const liveStats = (planet: Planet, colony: Colony, jobs: Jobs) => {
  const served = { farmers: colony.farmers, workers: colony.workers, scientists: colony.scientists };
  const before = output(colony, served);
  const after = output(colony, jobs);
  const people = jobs.farmers + jobs.workers + jobs.scientists;
  const clean = colony.productionFlat + people * colony.productionPerColonist;
  return {
    /** Остаток еды после прокорма, с подвозом. */
    foodBalance: colony.foodBalance + colony.foodDelivered + after.food - before.food,
    production: colony.production + after.production - before.production,
    research: colony.research + after.research - before.research,
    pollution: colony.pollutionFree ? 0 : Math.max(0, colony.pollution + after.pollution - before.pollution),
    /** Сколько ещё грязной добычи планета стерпит без уборки; 0 — уже убирает. */
    headroom: colony.pollutionFree
      ? 0
      : Math.max(0, colony.pollutionTolerance * colony.pollutionDivisor - (after.mined - clean)),
    growthK: colony.growthK + growthK(planet, colony, jobs) - growthK(planet, colony, served),
  };
};

/**
 * Сколько ходов осталось до конца стройки — п. 10.
 *
 * Пусто, когда считать нечего: колония ничего не строит, строит бесконечное (дома
 * и товары стоимости не имеют) или стоит без производства — тогда срока нет вовсе.
 *
 * Живёт здесь, а не в панели стройки: срок показывают два экрана — колония и список
 * колоний империи.
 */
export const turnsLeft = (colony: Colony): number | null => {
  if (!colony.projectCode || colony.projectCost === undefined || colony.production <= 0) {
    return null;
  }
  return Math.ceil(Math.max(0, colony.projectCost - colony.projectPoints) / colony.production);
};

/**
 * Сколько ходов колония будет строить этот проект — п. 10.
 *
 * Считается по тому производству, что у колонии сейчас: оно уже за вычетом уборки
 * (п. 10) и прокорма, то есть ровно то, что уходит в стройку. Пусто, когда срока нет
 * вовсе: у домов и товаров конца не бывает, а колония без производства не достроит
 * ничего и никогда.
 *
 * Вложенное в стройку здесь не учитывается нарочно: это срок самого проекта, а не
 * остаток текущей стройки (его считает {@link turnsLeft}). Очередь ждёт своей очереди
 * с чистого листа — накопленное уйдёт в то, что строится сейчас.
 */
export const projectTurns = (colony: Colony, cost: number | undefined): number | null =>
  cost === undefined || colony.production <= 0 ? null : Math.ceil(cost / colony.production);

/**
 * Через сколько ходов колония ДОСТРОИТ то, что стоит в очереди под этим номером — п. 10.
 *
 * Отличается от {@link projectTurns} тем, ради чего очередь и заводят: считает не сам
 * проект в отрыве от остальных, а ОЖИДАНИЕ — остаток текущей стройки плюс всё, что стоит
 * впереди. Игрок спрашивает «когда это будет», а не «сколько оно само по себе», и на
 * второй вопрос очередь отвечала числами, которые не складываются ни во что.
 *
 * Складываются ЕДИНИЦЫ, а не ходы: ход у проекта дробный, и сумма округлений набирала бы
 * лишний ход на каждой строке — к седьмой очередь врала бы на неделю.
 *
 * Пусто в трёх случаях, и каждый значит своё:
 * <ul>
 *   <li>колония без производства — не достроит ничего и никогда;</li>
 *   <li>сам проект бесконечный (дома, товары) — у него конца нет;</li>
 *   <li><b>на стапеле стоит бесконечное</b> — и вот это ловушка: очередь забирают только
 *       ЗА достроенным, а дома не достраиваются никогда, и очередь за ними стоит вечно.
 *       Экран обязан сказать об этом словами, а не молчать прочерком.</li>
 * </ul>
 */
export const queueEta = (
  colony: Colony,
  queue: { cost?: number }[],
  index: number,
): number | null => {
  if (colony.production <= 0 || queue[index]?.cost === undefined) {
    return null;
  }
  if (queueStalled(colony)) {
    return null;
  }
  // Остаток текущей стройки; пустой стапель не стоит ничего.
  let points = colony.projectCost === undefined
    ? 0
    : Math.max(0, colony.projectCost - colony.projectPoints);
  for (let ahead = 0; ahead <= index; ahead += 1) {
    // Бесконечное из середины очереди фаза производства пропускает, значит и ждать
    // его не приходится (ProductionPhase.advanceQueue).
    points += queue[ahead].cost ?? 0;
  }
  return Math.ceil(points / colony.production);
};

/**
 * Очередь стоит намертво: колония занята бесконечной стройкой — п. 10.
 *
 * Дома и товары не кончаются, а очередь забирают только за достроенным, — поэтому всё,
 * что стоит за ними, не наступит никогда. Само по себе это правило верное (и на сервере
 * объяснено), но молчащий об этом экран выглядит поломкой игры.
 */
export const queueStalled = (colony: Colony): boolean =>
  !!colony.projectCode && colony.projectCost === undefined && colony.projectCode !== STORAGE;

/**
 * Накопление (21.10.2026, `ColonyProject.STORAGE` сервера): колония копит производство в запас, и
 * он уходит в следующее здание или корабль. На нём колония стоит, пока ей ничего не выбрано, —
 * поэтому очередь его не ждёт, а сразу занимает (`queueStalled` его не считает).
 */
export const STORAGE = 'STORAGE';

/**
 * Колония без дела — строить ей не выбрано ничего: товары или накопление, и очередь пуста. Тем же
 * правилом её ищут клавиша «следующий без приказа», итоги отсутствия и подсказка «что дальше».
 */
export const idleColony = (colony: Colony): boolean =>
  (colony.projectCode === 'TRADE_GOODS' || colony.projectCode === STORAGE) && colony.queue.length === 0;

/** Тратит ли стройка запас колонии: дома и товары — нет, они расходуют производство хода. */
export const usesStorage = (code: string | undefined): boolean =>
  !!code && code !== 'HOUSING' && code !== 'TRADE_GOODS';

/**
 * Сколько единиц запаса пропадёт, если сменить стройку на `to` (22.10.2026, правило сервера
 * `ProductionSwitchRules`, доли — в `switchKeepPercent` и `spyKeepPercent`). Ноль — смены нет
 * или терять нечего; по нему окно стройки решает, спрашивать ли игрока.
 * <p>
 * Штраф берётся в КОНЦЕ хода, а не в момент смены (19.12.2026): начатая в этот ход смена
 * считается от стройки начала хода (`switchFromProject`), и вернуться на неё до конца хода
 * можно без потерь — предупреждение на такой возврат молчит, терять нечего.
 */
export const switchLoss = (colony: Colony, to: string): number => {
  if (!colony.projectCode || colony.projectCode === to || colony.storedPoints <= 0) {
    return 0;
  }
  if (colony.switchFromProject && to === colony.switchFromProject) {
    return 0;
  }
  // Дома и товары в механике запаса не участвуют (20.12.2026): переход на них — без потерь,
  // предупреждения нет. Уход С них сервер и так оценивает в 100% (switchKeepPercent).
  if (to === 'HOUSING' || to === 'TRADE_GOODS') {
    return 0;
  }
  const keep = to === 'SPY' ? colony.spyKeepPercent : colony.switchKeepPercent;
  return colony.storedPoints - Math.floor((colony.storedPoints * keep) / 100);
};

/**
 * Сколько запаса переживёт КОНЕЦ хода (жалоба хозяина 27.12.2026: после перестановки стройки
 * окно обещало «уже оплачено — завершится концом хода», а отложенный в конец хода штраф смены
 * режет запас — и стройка не достраивалась, хотя её предлагалось выкупать заново). Смены в этот
 * ход не было (`switchFromProject` пуст) или стройка вернулась к началу хода — запас целиком;
 * иначе выживает доля `switchKeepPercent` (шпион — свою), домам и товарам запас не режут вовсе.
 * <p>
 * Корабль хранится кодом «SHIP», а стройка начала хода — с проектом «SHIP:…»: возврат к тому же
 * проекту — тоже без потерь, потому сравнение и с префиксом.
 */
export const switchKeptPoints = (colony: Colony): number => {
  if (!colony.switchFromProject) {
    return colony.projectPoints;
  }
  const code = colony.projectCode ?? '';
  const returned = colony.switchFromProject === code
    || (code === 'SHIP' && colony.switchFromProject.startsWith('SHIP:'));
  if (returned || code === 'HOUSING' || code === 'TRADE_GOODS') {
    return colony.projectPoints;
  }
  const keep = code === 'SPY' ? colony.spyKeepPercent : colony.switchKeepPercent;
  return Math.floor((colony.projectPoints * keep) / 100);
};
