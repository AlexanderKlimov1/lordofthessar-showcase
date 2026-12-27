package com.sddnw.server.service;

import com.sddnw.server.domain.enums.AiSkill;
import com.sddnw.server.domain.enums.WeaponKind;
import com.sddnw.server.domain.enums.ShipComponentSlot;
import com.sddnw.server.domain.ShipComponent;
import com.sddnw.server.dto.FleetShipOrder;
import com.sddnw.server.domain.Building;
import com.sddnw.server.domain.BuildingEffects;
import com.sddnw.server.domain.ColonyProject;
import com.sddnw.server.domain.PopulationJobs;
import com.sddnw.server.domain.RaceEffects;
import com.sddnw.server.domain.enums.BuildingEffectType;
import com.sddnw.server.domain.enums.FuelTech;
import com.sddnw.server.domain.enums.GroundCombatTech;
import com.sddnw.server.domain.entity.DiplomacyRelationEntity;
import com.sddnw.server.domain.entity.FleetEncounterEntity;
import com.sddnw.server.domain.entity.FleetEntity;
import com.sddnw.server.domain.entity.FleetShipEntity;
import com.sddnw.server.domain.entity.PlanetEntity;
import com.sddnw.server.domain.entity.PlayerEntity;
import com.sddnw.server.domain.entity.PlayerLeaderEntity;
import com.sddnw.server.domain.entity.ShipDesignEntity;
import com.sddnw.server.domain.entity.SpyEntity;
import com.sddnw.server.domain.entity.StarSystemEntity;
import com.sddnw.server.domain.enums.AiObjective;
import com.sddnw.server.domain.enums.AiPersonality;
import com.sddnw.server.domain.enums.DiplomacyStance;
import com.sddnw.server.domain.enums.DiplomacyTreaty;
import com.sddnw.server.domain.enums.EncounterDecision;
import com.sddnw.server.domain.enums.EncounterState;
import com.sddnw.server.domain.enums.LeaderKind;
import com.sddnw.server.domain.enums.LeaderState;
import com.sddnw.server.domain.enums.PlayerType;
import com.sddnw.server.domain.enums.ShipMission;
import com.sddnw.server.domain.enums.ShipRole;
import com.sddnw.server.domain.enums.SpyMission;
import com.sddnw.server.dto.AssignSpyRequest;
import com.sddnw.server.dto.ColonyProjectDto;
import com.sddnw.server.repository.DiplomacyRelationRepository;
import com.sddnw.server.repository.FleetRepository;
import com.sddnw.server.repository.FleetShipRepository;
import com.sddnw.server.repository.SpyRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Империя ИИ играет сама — п. 15.
 * <p>
 * До сих пор сосед только исследовал и переписывался: колонии его строили товары, флот
 * не появлялся вовсе, а галактика из восьми таких империй не могла кончиться ничем.
 * Здесь он делает всё остальное, что делает игрок: <b>распоряжается стройкой колоний,
 * расселяется, шлёт флоты, высаживает десант и решает встречи флотов</b>.
 * <p>
 * <b>Чем он руководствуется.</b> Тем же, чем и в дипломатии: характером правителя
 * ({@link AiPersonality}) и его устремлением ({@link AiObjective}). Промышленник строит
 * заводы, учёный — лаборатории, завоеватель — корабли; беспощадный шлёт десант, едва
 * появится перевес, миролюбивый не шлёт вовсе. Никакого второго набора характеров у
 * колоний нет: сосед в MOO II один и тот же и в переговорах, и на карте.
 * <p>
 * <b>Что он знает.</b> Карту целиком — как и ИИ оригинала, который разведкой не занят.
 * Поэтому цели для расселения и десанта выбираются по настоящему состоянию галактики, а
 * не по разведанному; разведка остаётся делом игрока (п. 15).
 * <p>
 * <b>Как считается.</b> Фаза идёт внутри посчитанного хода, и каждый запрос в базу здесь
 * сбрасывает туда всё, что ход успел изменить. Поэтому всё, что можно, берётся из
 * {@link TurnContext} — галактика, колонии, изученное, — а флоты, их состав, проекты и
 * отношения читаются <b>одной выборкой на партию</b>, а не на игрока.
 */
@Service
public class AiEmpireService {

    private static final Logger log = LoggerFactory.getLogger(AiEmpireService.class);

    /**
     * Порядок стройки колонии ИИ — реконструкция.
     * <p>
     * Точного плана застройки MOO II не публиковала, поэтому взят порядок, которым играет
     * человек: сперва то, что окупается быстрее всего (завод и лаборатория стоят по 60 и
     * дают прибавку сразу), потом еда и деньги, и только затем дорогие здания. Список —
     * данные, а не ветки в коде: новое здание встаёт сюда строкой.
     */
    private static final List<String> DEVELOPMENT = List.of(
            "automated-factory",
            "research-laboratory",
            "hydroponic-farm",
            "space-port",
            "marine-barracks",
            "biospheres",
            "robo-miners",
            "supercomputer",
            // Досуг поднимает мораль, то есть ВСЮ выработку жителей разом (п. 10.1), а у
            // объединения не даёт ничего — его в списке пропустит окупаемость: там, где
            // колония считает мораль, у такого строя она нулевая.
            "holo-simulator",
            "alien-management-center",
            "soil-enrichment",
            "cloning-center",
            "stock-exchange",
            "subterranean-farms",
            "galactic-cybernet",
            "astro-university",
            "deep-core-mine",
            "autolab",
            "armor-barracks",
            "weather-controller",
            "pleasure-dome",
            // Оборона колонии в мирное время идёт последней: она ничего не производит.
            // Звёздная база при этом нужна не только обороне — без неё колония не
            // поднимает корпуса крупнее эсминца (п. 8), и потому стоит первой.
            "star-base",
            "battle-station",
            "missile-base",
            "ground-batteries",
            "fighter-garrison",
            "star-fortress",
            "planetary-flux-shield",
            "artemis-system-net",
            "planetary-barrier-shield");

    /**
     * Оборона колонии, которую воюющая империя строит раньше кораблей, — п. 8, п. 11, п. 12.
     * <p>
     * Порядок здесь и есть порядок предпочтения: сперва казармы (десант приходит чаще, чем
     * флот), потом орбита от базы к крепости, потом наземные батареи. Платформа обороны
     * бьётся тем, что изучено, и переделывать её не нужно — за это как раз и стоит платить
     * раньше нового корабля: корабль уйдёт, а станция останется.
     */
    private static final List<String> DEFENCE = List.of(
            // Бронеказармы — +100 % к обороне колонии на земле (п. 12): стоя только в общем списке развития, они за
            // 500 ходов не строились ни разу (замер tools/ai_unused.py, 14.10.2026), хотя по делу это оборона.
            "marine-barracks", "armor-barracks", "star-base", "battle-station", "star-fortress",
            "missile-base", "ground-batteries", "fighter-garrison",
            // Щиты и мины — последними: они дороже всего и приходят поздними технологиями.
            // Барьер при этом стоит того: пока он цел, колонию не взять десантом вовсе.
            "planetary-flux-shield", "artemis-system-net", "planetary-barrier-shield");

    /**
     * Казармы — п. 12: то, чем колония защищается от десанта.
     * <p>
     * Стоят они шестьдесят единиц против нескольких сотен у боевого корабля, а спасают от
     * того, от чего корабль не спасает вовсе: флот противника можно обойти, колонию без
     * казарм берут первой же высадкой. Поэтому воюющая колония строит их РАНЬШЕ кораблей
     * и раньше расселения, а мирная — в общем порядке развития, между космопортом и
     * биосферами.
     * <p>
     * Место в порядке выбрано замером, а не на глаз: пока казармы стояли только в списке
     * развития, за 150 ходов их получали ровно восемь колоний из сорока — то есть одни
     * родные миры, которым они и так даны с первого хода.
     */
    private static final String MARINE_BARRACKS = "marine-barracks";

    /** Что строит колония голодающей империи в первую очередь. */
    private static final List<String> FOOD = List.of(
            "hydroponic-farm", "soil-enrichment", "subterranean-farms", "weather-controller",
            // Пищевые репликаторы — последними (15.10.2026): еда из производства, когда фермы уже стоят, а колонии
            // всё равно не хватает. Прежде их в списке еды не было, и голодная колония ими не пользовалась.
            "food-replicators");

    /**
     * С чего начинается любая колония — до всякого расселения.
     * <p>
     * Автоматический завод стоит 60 и удваивает выработку рабочего: колония окупает его
     * ходов за шесть, а колониальный корабль стоит 500. Строить корабль раньше завода
     * значит строить его втрое дольше — эту ошибку первый прогон и показал: империи
     * расселялись так медленно, что за две сотни ходов ни разу не встретились.
     * <p>
     * <b>Лаборатория стоит здесь по той же причине и попала сюда позже</b> (журнал, п. 3.73).
     * Она тоже стоит 60 и тоже удваивает работника — только учёного. Пока она лежала среди
     * ДВАДЦАТИ СЕМИ зданий развития, до неё не доходила очередь НИ РАЗУ: расселение всегда
     * находится раньше. Летопись сильнейшей империи это и показала — технологию она изучила
     * на 98-м ходу, а здание не построила до конца партии, и наука её за полтораста ходов
     * выросла с шести очков до двенадцати.
     */
    private static final List<String> FOUNDATION = List.of(
            "automated-factory", "research-laboratory");

    /**
     * За сколько ходов здание обязано вернуть свою цену, чтобы строить его РАНЬШЕ
     * расселения, — п. 10, п. 15 (журнал, п. 3.94).
     * <p>
     * <b>Зачем правило вместо списка.</b> Раньше выше расселения стояли ровно два здания
     * ({@link #FOUNDATION}), а остальные двадцать пять ждали, пока селиться станет некуда.
     * Измерено живой партией (HUGE, восемь империй, 200 ходов): 84 колонии и 86 зданий на
     * всех, то есть ОДНО здание на колонию, и 61 % колоний без единой постройки вовсе.
     * Суперкомпьютер знали три империи из восьми и не построили НИ ОДНОГО — очередь до него
     * не доходила никогда. Для прибора балансировки это значит, что двадцать пять зданий из
     * двадцати семи и вся отдача науки сверх корабельных деталей были мертвы: механика, к
     * которой у ИИ нет пути, ничего о себе не говорит.
     * <p>
     * <b>Откуда двадцать ходов.</b> Это не подгонка, а граница размена с расселением:
     * колониальный корабль стоит 500 единиц и приносит колонию с ОДНИМ жителем, которая
     * первые десятки ходов не даёт почти ничего. Здание, возвращающее свою цену быстрее
     * двадцати ходов, выгоднее этого корабля при любом разумном счёте.
     */
    private static final Integer PAYBACK_TURNS = 20;

    /**
     * А это порог, с которым здание идёт ВПЕРЁД расселения, — п. 10, п. 15.
     * <p>
     * Порогов два, и вот почему. Отдача считается по колонии, и у дешёвого здания она велика
     * даже на пустом месте: суперкомпьютер даёт десять очков науки просто фактом
     * существования, то есть окупается за пятнадцать ходов и при нуле учёных. Пропусти такие
     * вперёд расселения — и молодая колония, дающая две единицы производства в ход, засядет
     * строить его семьдесят пять ходов вместо колониальной базы. Это не бережливость, а
     * паралич — та самая ошибка в другую сторону, которой опасна всякая починка ИИ.
     * <p>
     * Поэтому выше расселения идёт только бесспорное — то, что возвращает цену за восемь
     * ходов (завод на пяти рабочих — шесть, робошахты на пяти — семь). Всё прочее ждёт своей
     * очереди НИЖЕ расселения, но выше общего списка развития: очередь до него теперь
     * доходит, а порядок внутри задаёт не список, а сама окупаемость.
     */
    private static final Integer FAST_PAYBACK_TURNS = 8;

    /**
     * Дороже этого хозяйственное здание не выкупается на всю казну — п. 10.
     * <p>
     * Прежнее правило «хозяйство выкупается на всю казну» опиралось на то, что в списке два
     * здания по шестьдесят единиц и дороже 240 кредитов такая покупка не бывает. Правило
     * окупаемости впускает туда здания подороже (глубинная шахта — 250 единиц, то есть до
     * тысячи кредитов), и оставлять им всю казну уже опасно: содержание платится каждый ход.
     * Поэтому на всю казну берутся только дешёвые, остальные — по общему правилу половины.
     */
    private static final Integer FULL_TREASURY_COST = 150;

    /**
     * Во сколько ходов содержания должен укладываться запас, прежде чем закладывать новое, —
     * п. 10, п. 15 (журнал, п. 3.96).
     * <p>
     * <b>Чего не было.</b> Решение строить не смотрело на деньги ВООБЩЕ: ни на казну, ни на
     * доход, ни на содержание того, что уже стоит. Реплей партии показал, чем это кончается:
     * сильнейшая сборка круга 5 ушла в долг на 272-м ходу и закончила партию с −56 690
     * кредитов, продолжая строить. На 62 колонии у неё стояло 42 звёздные базы, 41 ангар
     * истребителей, 41 наземная батарея и 42 казармы — содержания больше, чем вся выручка.
     * <p>
     * <b>Правило.</b> Новое здание закладывается, только если ДОХОД империи покрывает его
     * содержание, а в казне лежит запас на десять ходов этого содержания. Доход берётся
     * тем же {@link ColonyService#income}, каким его считает производство, — второго счёта
     * денег в игре нет.
     * <p>
     * Десять ходов — реконструкция: столько строится среднее здание, то есть это ровно тот
     * срок, на который империя связывает себя решением. Порог нарочно мягкий: он отсекает
     * не «дорогие» здания, а те, что империи сейчас не по карману.
     */
    private static final Integer UPKEEP_RESERVE_TURNS = 10;

    /**
     * Сколько парсеков считается «рядом» при оценке угрозы — п. 15 (журнал, п. 3.94).
     * <p>
     * Реконструкция: это два-три хода хода среднего флота, то есть расстояние, с которого
     * сосед успевает дойти раньше, чем колония достроит оборону. Дальше этого строить
     * оборону в мирное время значит строить её везде и всегда — а это уже не осторожность, а
     * паралич: в MOO II оборону ставят на границе, а не по всей империи.
     */
    private static final Integer THREAT_PARSECS = 12;

    /**
     * С какой доли своей мощи сосед считается опасным — п. 15.
     * <p>
     * Восемьдесят процентов: заметно слабее — не угроза, вровень и сильнее — угроза. Мера
     * та же, по которой ИИ решает, объявлять ли войну ({@link EmpireMightRules}), — второго
     * взгляда на «кто сильнее» в игре нет.
     */
    private static final Integer THREAT_MIGHT_PERCENT = 80;

    /**
     * Что строит колония на границе, пока война ещё не объявлена, — п. 8, п. 11, п. 12.
     * <p>
     * Короче военного списка нарочно: казармы от десанта, звёздная база от флота, ракетная
     * база вдогонку. Всё прочее (крепости, щиты, мины) — дело военного времени: в мирное
     * оно стоит дороже, чем угроза, которую отводит.
     */
    private static final List<String> BORDER_DEFENCE =
            List.of("marine-barracks", "star-base", "missile-base");

    /**
     * Технологии хозяйства, которых империя ИИ хочет наравне с расселением — п. 15.
     * <p>
     * <b>Чего не хватало.</b> Список нужд науки просил ровно три вещи: колониальный корабль,
     * заставу и (на войне) транспорт. Всё остальное отдавалось вкусу правителя, а хозяйство
     * ни одному устремлению не любимо целиком, — и завод с лабораторией изучались только
     * по счастливой случайности. Измерено разбором живой партии (журнал, п. 3.67): за 150
     * ходов восемь империй построили ЧЕТЫРНАДЦАТЬ зданий на тридцать девять колоний, из них
     * хозяйственных ДЕСЯТЬ; двадцать четыре колонии из тридцати девяти не имели ни одной
     * постройки вовсе.
     * <p>
     * Порядок стройки был при этом ни при чём, и это важно: завод стоит в {@link #FOUNDATION},
     * то есть ВЫШЕ расселения, — колония бралась бы за него первой, будь он доступен.
     * Недоставало не решения, а технологии.
     * <p>
     * Просим ЧЕТЫРЕ и ровно те, что окупаются быстрее расселения (см. {@link #PAYBACK_TURNS}):
     * завод и лаборатория удваивают рабочего и учёного за шестьдесят единиц, суперкомпьютер и
     * робошахты — вторая их ступень за полтораста. Последних двух здесь не было, и вот чем
     * это обернулось: за 200 ходов их изучали ТРИ империи из восьми — по случайности, попав
     * разделом в любимый, — а строили НОЛЬ раз. Прочие двадцать три здания развития остаются
     * вкусу: список нужд не должен подменять собой устремление правителя, иначе все империи
     * станут одинаковыми. Коды здесь — ТЕХНОЛОГИЙ, а не зданий (они совпадают по написанию не
     * случайно, но и не по правилу).
     */
    static final List<String> ECONOMY_TECHNOLOGIES =
            List.of("automated-factory", "research-laboratory", "supercomputer", "robo-miners");

    /**
     * Сколько колониальных кораблей империя держит разом.
     * <p>
     * Один: корабль стоит 500 единиц производства, и вторым молодая империя надолго
     * оставила бы без стройки все свои колонии. Как этот высадится — заложат следующий.
     */
    private static final Integer COLONY_SHIPS_AT_ONCE = 1;

    /**
     * Сколько агентов империя держит — реконструкция.
     * <p>
     * В MOO II число шпионов ничем не ограничено, но каждый стоит содержания и готовится
     * колонией вместо чего-то другого. Трое — столько, чтобы разведка работала и её сила
     * была измерима (balance-metrics-works.txt, п. 6), и при этом не съедала стройку
     * молодой империи. Один из них всегда остаётся дома на контрразведке.
     */
    private static final Integer SPIES_AT_ONCE = 3;

    /**
     * Сколько агентов столица заводит РАНО, поперёд расселения, — реконструкция.
     * <p>
     * Двое, и ровно потому, что первый агент по правилам разведки остаётся дома
     * контрразведкой и заданий не выполняет: с одним агентом счётчик разведки так и
     * показывал бы ноль. Третьего и дальше набирают обычным порядком — когда строить
     * больше нечего.
     */
    private static final Integer SPIES_FROM_CAPITAL = 2;

    /**
     * Сколько разведчиков империя держит в пути разом — реконструкция.
     * <p>
     * Один оказался слишком робок: галактика оставалась неисхоженной, и знакомы были шесть
     * пар империй из двадцати восьми. Трое — столько, чтобы соседей находили, и при этом
     * гарнизон не разъехался: боевых кораблей у молодой империи всё равно немного.
     */
    private static final Integer SCOUTS_AT_ONCE = 3;

    /** Во скольких местах колонии империя ценит находку на планете — п. 4.1, см. worthFor. */
    private static final Integer FIND_WORTH = 3;

    /** Больше этого числа транспортов империя не копит: десант должен успеть вылететь. */
    private static final Integer TRANSPORTS_AT_ONCE = 12;

    /**
     * Сколько боевых кораблей империя заводит, прежде чем взяться за транспорты.
     * <p>
     * Гражданский корабль в MOO II уничтожается первым же нападением, поэтому десант без
     * прикрытия не долетает. Двух хватает: дальше стройка уходит в транспорты, иначе
     * империя копит флот, которым некого высаживать, — так и вышло в первом долгом
     * прогоне: почти десять тысяч боевых кораблей и десять высадок за девять сотен ходов.
     */
    private static final Integer WARSHIPS_BEFORE_TRANSPORTS = 2;

    /**
     * Сколько кораблей-застав империя держит разом — п. 8.
     * <p>
     * Один: застава ставится ради дальности, и следующая понадобится только тогда, когда
     * эта раздвинет пузырь и покажет, куда идти дальше.
     */
    private static final Integer OUTPOST_SHIPS_AT_ONCE = 1;

    /**
     * Во сколько процентов от силы Стража должен быть флот, чтобы идти на него, —
     * backlog-promo, пункт 3. Бой ИИ с чудищем считается силами (п. 11.1): флот сильнее —
     * сторож гибнет, а флот платит по его силе. Двадцать процентов запаса — чтобы после
     * боя у звезды осталось что-то, чем её держать, а не пустое место для соседа.
     */
    private static final Integer WARDEN_STRIKE_PERCENT = 120;

    /**
     * Перевес похода на крепость, в процентах силы видимых защитников, — 15.10.2026, решение хозяина
     * проекта (журнал, пункт 32). <i>Реконструкция</i> по походу на Стража ({@link #WARDEN_STRIKE_PERCENT}):
     * там запас 20 % на одного сторожа, а у крепости бьют и платформы, и флот, и запас взят вдвое шире.
     * Правится вдвое.
     */
    private static final Integer SIEGE_STRIKE_PERCENT = 140;

    /**
     * Поход на защищённую цель войны: где собирается флот ({@code rally}), куда идёт ({@code front}) и
     * сколько силы нужно, чтобы выйти ({@code needed}).
     */
    private record Siege(StarSystemEntity rally, StarSystemEntity front, long needed) {
    }

    /**
     * Какая доля свободных жителей идёт в науку — реконструкция.
     * <p>
     * В MOO II устремление правителя видно по тому, куда он вкладывается: технолог живёт
     * наукой, промышленник — заводами. Здесь это доля учёных среди тех, кого не пришлось
     * ставить к еде; остальные идут в рабочие. Без этого правила наука ИИ стояла на месте
     * всю партию: новые жители по умолчанию становятся рабочими, а переставлять их было
     * некому — первый прогон это и показал.
     * <p>
     * С 24.10.2026 это не доля, а ВЕС науки в расчёте вариантов ({@link AiJobsRules}): сколько
     * учёных где стоять, решает выгода каждой колонии, а устремление лишь кренит итог империи.
     */
    private static final Map<AiObjective, Integer> SCIENCE_PERCENT = Map.of(
            AiObjective.TECHNOLOGIST, 60,
            AiObjective.DIPLOMAT, 50,
            AiObjective.ECOLOGIST, 50,
            AiObjective.EXPANSIONIST, 40,
            AiObjective.MILITARIST, 35,
            AiObjective.INDUSTRIALIST, 30);

    /** Доля учёных у правителя без устремления — партия из старого слепка. */
    private static final Integer SCIENCE_PERCENT_DEFAULT = 40;

    /**
     * Сколько боевых кораблей империя держит в мирное время — по одному на колонию.
     * <p>
     * Раньше ИИ не строил боевого корабля вовсе, пока его не втянут в войну: стройка
     * доходила до военной ветки только при {@code atWar}, и прогон показывал ноль боевой
     * силы у всех сорока восьми империй к полутораста ходу. Гарнизон это чинит и
     * укладывается в командные очки империи ({@link CommandRules}: колония даёт два очка,
     * фрегат занимает одно) — флот сверх них проедал бы казну.
     */
    private static final Integer WARSHIPS_PER_COLONY_IN_PEACE = 1;

    /**
     * Сколько боевых кораблей на колонию империя держит НА ВОЙНЕ — п. 8.
     * <p>
     * Два, и это не осторожность, а предел командных очков: колония даёт два очка, фрегат
     * занимает одно ({@link CommandRules}), поэтому два корабля на колонию — ровно то, что
     * империя содержит даром. Больше пришлось бы оплачивать из казны каждый ход.
     * <p>
     * Почему мирной нормы мало. Она равна одному кораблю на колонию, и в поход из неё
     * невозможно увести ни одного: гарнизон — это она и есть. Пока норма была одна на
     * войну и мир, флоты не двигались вовсе, а без них не брали и защищённых колоний:
     * за 150 ходов восьми империй выходило НОЛЬ БОЁВ и одна высадка на партию. Разница
     * между войной и миром должна быть видна в том, что империя строит, иначе воевать ей
     * нечем.
     */
    private static final Integer WARSHIPS_PER_COLONY_AT_WAR = 2;

    /**
     * Во сколько раз десант должен превосходить ОБОРОНУ колонии, чтобы её брали.
     * <p>
     * Наземный бой считается силами сторон (п. 12), поэтому меньший десант просто гибнет.
     * Полуторный перевес — та же осторожность, с какой ИИ объявляет войну.
     * <p>
     * Считается именно оборона, а не население. Пока у колоний не было ни казарм, ни
     * оружия, эти две величины отличались только расовой подготовкой, и перевес брался над
     * числом жителей. С казармами (+50 % и ещё +100 % за бронеказармы) такая оценка стала
     * бы враньём: ИИ вёл бы полуторный десант на вдвое более сильную оборону и терял бы
     * его весь, раз за разом, — а прибор балансировки записал бы это в «десант не
     * случается».
     */
    private static final Integer INVASION_ADVANTAGE_PERCENT = 150;

    /**
     * Сколько кредитов империя не тратит на офицеров — реконструкция.
     * <p>
     * Лидер берёт плату разом, а казна нужна каждый ход: в MOO II пустая казна съедает
     * содержание зданий и рушит колонии. Сотня — цена самой дешёвой особой постройки,
     * ниже которой опускаться незачем.
     * <p>
     * Жалованье — двадцатая доля цены за ход (см. {@code LeaderRules}). Прежде сверх запаса
     * империя откладывала ещё одну цену найма — двадцать ходов жалованья. С 24.10.2026 лидеры
     * приходят только такие, на кого хватит казны и дохода за двадцать ходов
     * ({@code LeaderRules.affordable}), то есть жалованье и так укладывается в доход; а вторую
     * цену ИИ не копил никогда — за 120 ходов прогона не нанял ни одного лидера. Поэтому теперь
     * в казне после найма должен остаться только запас.
     */
    private static final Integer LEADER_TREASURY_RESERVE = 100;

    private final ColonyService colonyService;
    private final ShipCatalog shipCatalog;
    private final GalacticEffects galacticEffects;
    private final GalacticEventService galacticEventService;
    private final TechSightService techSight;
    private final SalvageService salvageService;
    private final IntelService intelService;
    private final FleetService fleetService;
    private final ExpeditionService expeditionService;
    private final ShipDesignService shipDesignService;
    private final EncounterService encounterService;
    private final RaceService raceService;
    private final FlightRules flightRules;
    private final PopulationCalculator populationCalculator;
    private final FleetRepository fleetRepository;
    private final FleetShipRepository fleetShipRepository;
    private final DiplomacyRelationRepository relationRepository;
    private final EmpireInfoService empireInfoService;
    private final LeaderService leaderService;
    private final EmpireActivityService activity;
    private final EspionageService espionageService;
    private final ExplorationService explorationService;
    private final SpyRepository spyRepository;

    private final GroundCombatService groundCombatService;
    private final BuildingCatalog buildingCatalog;

    /** Перевозка жителей между своими колониями — п. 4.1.1 (журнал, п. 3.102). */
    private final PopulationTransferService transferService;
    /** Кто из людей ушёл из-за стола — его империю ведёт ИИ (backlog-promo, пункт 11). */
    private final PresenceService presence;

    /**
     * Книга дебютов сложного уровня — field-backlog, пункт 9. Полем, а не параметром конструктора:
     * проверки собирают службу без контекста Spring, и книга им не нужна — без неё сложный играет
     * как обычный.
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AiOpeningBook openingBook;

    public AiEmpireService(ColonyService colonyService,
                           FleetService fleetService,
                           ExpeditionService expeditionService,
                           ShipDesignService shipDesignService,
                           EncounterService encounterService,
                           RaceService raceService,
                           FlightRules flightRules,
                           PopulationCalculator populationCalculator,
                           FleetRepository fleetRepository,
                           FleetShipRepository fleetShipRepository,
                           DiplomacyRelationRepository relationRepository,
                           EmpireInfoService empireInfoService,
                           LeaderService leaderService,
                           EmpireActivityService activity,
                           EspionageService espionageService,
                           ExplorationService explorationService,
                           SpyRepository spyRepository,
                           GroundCombatService groundCombatService,
                           BuildingCatalog buildingCatalog,
                           PopulationTransferService transferService,
                           PresenceService presence,
                           IntelService intelService,
                           SalvageService salvageService,
                           TechSightService techSight,
                           ShipCatalog shipCatalog,
                           GalacticEffects galacticEffects,
                           @org.springframework.context.annotation.Lazy GalacticEventService galacticEventService) {
        this.galacticEffects = galacticEffects;
        this.galacticEventService = galacticEventService;
        this.shipCatalog = shipCatalog;
        this.techSight = techSight;
        this.salvageService = salvageService;
        this.intelService = intelService;
        this.presence = presence;
        this.transferService = transferService;
        this.groundCombatService = groundCombatService;
        this.buildingCatalog = buildingCatalog;
        this.activity = activity;
        this.espionageService = espionageService;
        this.explorationService = explorationService;
        this.spyRepository = spyRepository;
        this.colonyService = colonyService;
        this.fleetService = fleetService;
        this.expeditionService = expeditionService;
        this.shipDesignService = shipDesignService;
        this.encounterService = encounterService;
        this.raceService = raceService;
        this.flightRules = flightRules;
        this.populationCalculator = populationCalculator;
        this.fleetRepository = fleetRepository;
        this.fleetShipRepository = fleetShipRepository;
        this.relationRepository = relationRepository;
        this.empireInfoService = empireInfoService;
        this.leaderService = leaderService;
    }

    /** Ход всех империй ИИ партии: стройка, расселение, флоты, десант, встречи. */
    public void play(TurnContext context) {
        // Ведёт ИИ и империю ушедшего человека — backlog-promo, пункт 11: опекун тот же ИИ.
        List<PlayerEntity> empires = context.players().stream()
                .filter(player -> Boolean.TRUE.equals(presence.aiDriven(player)))
                .toList();
        if (empires.isEmpty()) {
            return;
        }

        Galaxy galaxy = load(context, empires);
        Set<UUID> outmatched = resolveEncounters(context, galaxy);
        Map<UUID, List<PlayerLeaderEntity>> officers = leaderService.ofAll(
                empires.stream().map(PlayerEntity::getId).toList());

        for (PlayerEntity empire : empires) {
            landings(context, galaxy, empire);
            // Переселение идёт ДО расстановки: оно меняет население обеих колоний, а
            // расстановка считает фермеров по населению — иначе она считала бы по
            // вчерашнему.
            transfers(context, empire);
            distribute(context, empire);
            leaders(context, galaxy, empire, officers.getOrDefault(empire.getId(), List.of()));
            missions(context, galaxy, empire);
            // ПРОЕКТЫ ПОД НОВУЮ УГРОЗУ (23.10.2026, журнал, пункт 44): проекты ИИ меряют стволы увиденными у врагов
            // щитами и противоракетами (ShipDesignService.Threats), но пересобирались только при изучении — новая
            // увиденная угроза ждала прорыва науки. Теперь сверка и раз в REDESIGN_EVERY ходов; сдвиг по месту
            // разносит империи по разным ходам, а ход и место — от партии, и она повторяется.
            if ((context.turn() + empire.getSlot()) % REDESIGN_EVERY == 0) {
                shipDesignService.ensureAutoDesigns(context.game().getId(), empire, context.turn());
            }
            projects(context, galaxy, empire);
            salvage(context, galaxy, empire);
            retire(context, galaxy, empire);
            orders(context, galaxy, empire, outmatched);
        }
    }

    /**
     * Разбор трофеев — п. 8: «captured ships can be scrapped for tech». Взятый абордажем
     * корабль, в составе которого есть неизвестная империи технология, идёт на слом и
     * приносит её — тем же путём, каким это делает игрок ({@link SalvageService}). Прежде ИИ
     * трофеи брал, но не разбирал никогда: разбор жил только кнопкой экрана флота.
     * <p>
     * Один корабль за ход и только тот, что принесёт новое: трофей без новинок — обычный
     * боевой корабль, и ломать его незачем.
     */
    private void salvage(TurnContext context, Galaxy galaxy, PlayerEntity empire) {
        Set<String> known = context.colonyContext().technologiesByOwner().getOrDefault(empire.getId(), Set.of());
        // Только живые стоящие флоты (standing): карта хода собрана ДО встреч, которые фаза
        // решает сама, и флот, погибший в таком бою, остаётся в ней с нулём кораблей, а его
        // строки состава — с прежними (удаляются они запросом мимо объектов). Слом трофея с
        // погибшего флота отказывал «флот не найден» и ронял ход (малая галактика, ход 267).
        for (FleetEntity fleet : galaxy.standing(empire.getId())) {
            for (FleetShipEntity row : galaxy.composition().getOrDefault(fleet.getId(), List.of())) {
                ShipDesignEntity design = galaxy.designs().get(row.getDesignId());
                if (design == null || row.getShips() <= 0 || salvageService.fresh(design, known).isEmpty()) {
                    continue;
                }
                salvageService.scrap(context.game(), empire, fleet.getId(),
                        List.of(new FleetShipOrder(design.getId(), 1)));
                // Строка состава в карте хода — та же сущность, что правит слом: Hibernate
                // отдаёт один объект на строку, и уменьшать её здесь второй раз нельзя.
                log.info("ИИ {} разобрал трофей «{}» на технологии", empire.getName(), design.getName());
                return;
            }
        }
    }

    /**
     * ОБНОВЛЕНИЕ ФЛОТА (16.10.2026, журнал, пункт 31): норма флота считает корабли числом, и, заполненная однажды,
     * она держала в строю корабли первых проектов до конца партии — новые закладывались только взамен погибших.
     * След партии на 450-м ходу: почти весь флот сильнейшего на вытесненных проектах, а дисраптор, вставший в
     * проекты, не попал в строй ни разу. Когда норма полна, империя списывает по кораблю вытесненного проекта за
     * ход — старейшего, — и освободившееся место занимает корабль нового. Так в MOO II игрок и обновляет флот.
     * <p>
     * Только из стоящих флотов в два корабля и больше: опустевший флот удаляется, а приказы этого же хода
     * ({@link #orders}) пошли бы ему по карте хода, где он ещё числится. Трофеи и платформы не трогаются.
     */
    private void retire(TurnContext context, Galaxy galaxy, PlayerEntity empire) {
        Integer quota = Boolean.TRUE.equals(atWar(galaxy, empire)) ? WARSHIPS_PER_COLONY_AT_WAR : WARSHIPS_PER_COLONY_IN_PEACE;
        if (warshipsAndYards(context, galaxy, empire) < galaxy.coloniesOf(empire.getId()) * quota) {
            return;
        }
        FleetEntity from = null;
        ShipDesignEntity oldest = null;
        for (FleetEntity fleet : galaxy.standing(empire.getId())) {
            if (fleet.getShips() < 2) {
                continue;
            }
            for (FleetShipEntity row : galaxy.composition().getOrDefault(fleet.getId(), List.of())) {
                ShipDesignEntity design = galaxy.designs().get(row.getDesignId());
                if (design == null || row.getShips() <= 0 || galaxy.role(row) != ShipRole.WARSHIP
                        || !Boolean.TRUE.equals(design.getObsolete()) || Boolean.TRUE.equals(design.getTrophy())) {
                    continue;
                }
                if (oldest == null || Comparator.comparing(ShipDesignEntity::getCreatedTurn)
                        .thenComparing(GameOrder.DESIGNS).compare(design, oldest) < 0) {
                    oldest = design;
                    from = fleet;
                }
            }
        }
        if (oldest == null) {
            return;
        }
        fleetService.scrap(empire, from.getId(), List.of(new FleetShipOrder(oldest.getId(), 1)));
        log.debug("ИИ {} списал устаревший «{}» (ход {}) — место новому проекту",
                empire.getName(), oldest.getName(), oldest.getCreatedTurn());
    }

    /**
     * Всё, что нужно решениям, — одной выборкой на партию.
     *
     * @param stance  чужая империя → отношения с ней, по строкам самого ИИ
     * @param speeds  проект корабля → его скорость в парсеках за ход
     * @param designs проект корабля → сам проект: по нему видно, боевой он или гражданский
     */
    private record Galaxy(List<FleetEntity> fleets,
                          Map<UUID, List<FleetShipEntity>> composition,
                          Map<UUID, ShipDesignEntity> designs,
                          Map<UUID, Integer> speeds,
                          Map<UUID, Map<UUID, DiplomacyRelationEntity>> stance,
                          Map<UUID, Integer> might,
                          Map<UUID, StarSystemEntity> systemById,
                          /** Сколько колоний у каждой империи — п. 8: по ним меряется гарнизон. */
                          Map<UUID, Integer> colonies,
                          /** Стороны расы каждой империи: по ним видно телепата — п. 7. */
                          Map<UUID, RaceEffects> races,
                          /** Агенты каждой империи — п. 13: по ним решается, кого куда слать. */
                          Map<UUID, List<SpyEntity>> spies,
                          /**
                           * Что каждая империя РАЗВЕДАЛА — п. 15.
                           * <p>
                           * До этого поля ИИ видел галактику целиком и решал по всей карте:
                           * куда селиться, где ставить заставу, на кого идти. Оттого две
                           * стороны расы были мертвы по построению — «всевидящие» не давали
                           * ему ничего (он и так видел всё), а «скрытным кораблям» не от
                           * кого было прятаться. Теперь он видит столько же, сколько
                           * человек, и решает по разведанному.
                           */
                          Map<UUID, Set<UUID>> explored,
                          /** Место каждой империи — ключ порядка, выведенный из зерна партии. */
                          Map<UUID, Integer> slots,
                          /**
                           * Системы, где у империи есть колония или застава, — её глаза
                           * (backlog-promo, пункт 8): чужой флот видно только там, где
                           * смотрящий стоит сам.
                           */
                          Map<UUID, Set<UUID>> colonySystems,
                          /**
                           * Туман войны о чужих колониях — п. 15 ({@link IntelService}): где у
                           * каждой империи глаза, что она помнит, кто её союзники и чем
                           * правду спросить. Человек видит чужую колонию ровно так же — одной
                           * линзой, — и ИИ не знает о ней ничего сверх этого.
                           */
                          Map<UUID, Set<UUID>> eyes,
                          Map<UUID, Map<UUID, IntelService.Known>> memory,
                          Map<UUID, Set<UUID>> allies,
                          java.util.function.Function<PlanetEntity, java.util.Collection<Building>> built,
                          IntelService intel,
                          /** Память империй о сторожах систем — п. 11.1, п. 15. */
                          Map<UUID, Map<UUID, IntelService.SeenMonster>> monsters,
                          /** Увиденные технологии соперников: смотрящий → соперник → коды (п. 15). */
                          Map<UUID, Map<UUID, Set<String>>> observed) {

        /** Сторож системы глазами империи: правда под глазами, иначе память, иначе — никого. */
        IntelService.SeenMonster monster(UUID ownerId, StarSystemEntity system) {
            return intel.monsterView(system, eyes.getOrDefault(ownerId, Set.of()),
                    monsters.getOrDefault(ownerId, Map.of()));
        }

        /**
         * Страж Wardenhold глазами империи — backlog-promo, пункт 3. Что звезду сторожит Страж,
         * знают все с первого хода (это объявленная цель партии), поэтому без наблюдений он
         * считается живым и в полную силу; иное империя узнаёт, только увидев сама.
         */
        IntelService.SeenMonster wardenGuard(UUID ownerId, StarSystemEntity warden) {
            Map<UUID, IntelService.SeenMonster> memory = monsters.getOrDefault(ownerId, Map.of());
            if (eyes.getOrDefault(ownerId, Set.of()).contains(warden.getId()) || memory.containsKey(warden.getId())) {
                return monster(ownerId, warden);
            }
            return new IntelService.SeenMonster(com.sddnw.server.domain.enums.SpaceMonster.GUARDIAN,
                    com.sddnw.server.domain.enums.SpaceMonster.GUARDIAN.getStrength(), null);
        }

        /** Что империя видит о планете: правду под глазами, память без них, иначе ничего. */
        IntelService.Known seen(UUID ownerId, PlanetEntity planet) {
            return intel.view(ownerId, allies.getOrDefault(ownerId, Set.of()), planet,
                    planet.getStarSystem().getId(), eyes.getOrDefault(ownerId, Set.of()),
                    memory.getOrDefault(ownerId, Map.of()), built);
        }

        /**
         * Чужие колонии, о которых империя знает, — в разведанных системах, глазами (п. 15).
         * Порядок — по названию звезды и орбите: обход по идентификаторам расходился бы
         * между двумя прогонами одной партии.
         */
        List<Sighting> sightings(UUID ownerId) {
            List<Sighting> found = new ArrayList<>();
            systemById.values().stream()
                    .filter(system -> Boolean.TRUE.equals(knows(ownerId, system.getId())))
                    .sorted(Comparator.comparing(StarSystemEntity::getName))
                    .forEach(system -> system.getPlanets().stream()
                            .sorted(Comparator.comparing(PlanetEntity::getOrbit))
                            .forEach(planet -> {
                                IntelService.Known known = seen(ownerId, planet);
                                if (known != null && !ownerId.equals(known.ownerId())) {
                                    found.add(new Sighting(planet, system, known));
                                }
                            }));
            return found;
        }

        /** Держит ли орбиту системы видимый боевой флот врага — тогда десант не сядет (журнал задач, пункт 40). */
        Boolean orbitHeld(UUID invaderId, UUID systemId) {
            return fleets.stream()
                    .filter(fleet -> !Boolean.TRUE.equals(fleet.isInFlight()))
                    .filter(fleet -> systemId.equals(fleet.getStarSystemId()))
                    .filter(fleet -> !fleet.getOwnerPlayerId().equals(invaderId))
                    .filter(fleet -> stanceOf(invaderId, fleet.getOwnerPlayerId()) == DiplomacyStance.WAR)
                    .filter(fleet -> count(fleet, ShipRole.WARSHIP) > 0)
                    .anyMatch(fleet -> Boolean.TRUE.equals(sees(invaderId, fleet)));
        }

        /** Пустит ли колония десант — по ВИДИМОЙ обороне (п. 12, п. 15). */
        Boolean landable(UUID ownerId, PlanetEntity planet) {
            IntelService.Known known = seen(ownerId, planet);
            return known != null && !Boolean.TRUE.equals(intel.blocksLanding(known));
        }

        /** Знает ли империя эту систему: по разведанному, а не по всей карте. */
        Boolean knows(UUID ownerId, UUID systemId) {
            return explored.getOrDefault(ownerId, Set.of()).contains(systemId);
        }

        /**
         * Видит ли империя этот чужой флот — п. 7, п. 15, backlog-promo, пункт 8.
         * <p>
         * <b>Чужой флот видно только там, где смотрящий стоит сам</b> — своей колонией,
         * заставой или стоящим флотом. Так и у человека: на его карте чужих флотов нет вовсе,
         * сканер говорит лишь «там кто-то есть», а состав виден, только когда встал рядом.
         * Прежде ИИ видел состав любого флота в любой системе галактики и слал транспорты
         * без прикрытия ровно туда, где флота не было, — а игрок такое читает как
         * жульничество, а не как удачу. Всевидящая раса (п. 7) видит всё, как и прежде: в
         * этом её сторона.
         * <p>
         * <b>Скрытные корабли (п. 7) от планов ИИ прятались только на словах.</b> Игроку
         * они и правда не показывались на карте, а ИИ читал список флотов целиком — и
         * сторона расы за шесть очков не давала против него РОВНО НИЧЕГО. Правило здесь то
         * же, что у сканеров игрока ({@code ExplorationService.occupiedBy}): скрытный флот
         * не виден, если смотрящий не всевидящий и сам не стоит в той же системе. В бою
         * такой флот, разумеется, участвует — прячется он от разведки, а не от пушек.
         */
        Boolean sees(UUID observerId, FleetEntity fleet) {
            if (observerId.equals(fleet.getOwnerPlayerId())) {
                return Boolean.TRUE;
            }
            RaceEffects mine = races.get(observerId);
            if (mine != null && Boolean.TRUE.equals(mine.omniscient())) {
                return Boolean.TRUE;
            }
            if (fleet.getStarSystemId() == null || Boolean.TRUE.equals(fleet.isInFlight())) {
                return Boolean.FALSE;
            }
            // Глаза — те же, что у игрока (п. 15, IntelService): своя колония, застава, флот и
            // радиус сканеров от них. Скрытный флот (п. 7) виден только тому, кто стоит в той
            // же системе флотом: скрытность и есть умение стоять незамеченным у чужих колоний
            // и под чужими сканерами.
            boolean fleetThere = fleets.stream()
                    .filter(one -> one.getOwnerPlayerId().equals(observerId))
                    .filter(one -> !Boolean.TRUE.equals(one.isInFlight()))
                    .anyMatch(one -> fleet.getStarSystemId().equals(one.getStarSystemId()));
            if (fleetThere) {
                return Boolean.TRUE;
            }
            RaceEffects theirs = races.get(fleet.getOwnerPlayerId());
            boolean stealthy = theirs != null && Boolean.TRUE.equals(theirs.stealthyShips());
            if (stealthy) {
                return Boolean.FALSE;
            }
            return eyes.getOrDefault(observerId, Set.of()).contains(fleet.getStarSystemId());
        }

        /**
         * Есть ли у империи глаза в системе: свой стоящий флот, колония или застава — или
         * всевидящая раса (backlog-promo, пункт 8). Без глаз о чужих флотах там не
         * известно ничего, и решать приходится, как решил бы осторожный человек.
         */
        Boolean hasEyes(UUID observerId, UUID systemId) {
            RaceEffects mine = races.get(observerId);
            if (mine != null && Boolean.TRUE.equals(mine.omniscient())) {
                return Boolean.TRUE;
            }
            // Те же глаза, что у игрока: со сканерами — и соседние системы (п. 15).
            return eyes.getOrDefault(observerId, Set.of()).contains(systemId);
        }

        List<FleetEntity> standing(UUID ownerId) {
            return fleets.stream()
                    .filter(fleet -> fleet.getOwnerPlayerId().equals(ownerId))
                    .filter(fleet -> fleet.getShips() > 0)
                    .filter(fleet -> !Boolean.TRUE.equals(fleet.isInFlight()))
                    .toList();
        }

        /**
         * Сколько у империи кораблей этой роли — во всех флотах, включая летящие.
         * Стройка смотрит именно на всё: корабль в пути уже построен и своё дело сделает.
         */
        Integer owned(UUID ownerId, ShipRole role) {
            return fleets.stream()
                    .filter(fleet -> fleet.getOwnerPlayerId().equals(ownerId))
                    .mapToInt(fleet -> count(fleet, role))
                    .sum();
        }

        /** Сколько у империи колоний: по ним меряется и гарнизон, и командные очки. */
        Integer coloniesOf(UUID ownerId) {
            return colonies.getOrDefault(ownerId, 0);
        }

        /** Есть ли во флоте корабли этой роли и сколько их. */
        Integer count(FleetEntity fleet, ShipRole role) {
            return composition.getOrDefault(fleet.getId(), List.of()).stream()
                    .filter(row -> role(row) == role)
                    .mapToInt(FleetShipEntity::getShips)
                    .sum();
        }

        /** Сколько бойцов везёт флот: сумма груза его транспортов — п. 12. */
        Integer troops(FleetEntity fleet) {
            return composition.getOrDefault(fleet.getId(), List.of()).stream()
                    .filter(row -> role(row) == ShipRole.TRANSPORT)
                    .mapToInt(FleetShipEntity::getColonists)
                    .sum();
        }

        ShipRole role(FleetShipEntity row) {
            ShipDesignEntity design = designs.get(row.getDesignId());
            return design == null ? ShipRole.WARSHIP : design.getRole();
        }

        /** Скорость флота — по самому медленному его кораблю (п. 8). */
        Integer speed(FleetEntity fleet) {
            return composition.getOrDefault(fleet.getId(), List.of()).stream()
                    .map(row -> speeds.getOrDefault(row.getDesignId(), 1))
                    .min(Comparator.naturalOrder())
                    .orElse(1);
        }

        /** Агенты империи — п. 13; порядок задан выборкой, и он важен для повторимости. */
        List<SpyEntity> spiesOf(UUID ownerId) {
            return spies.getOrDefault(ownerId, List.of());
        }

        /**
         * Знакомые империи — п. 15: с кем есть строка отношений, тот и знаком.
         * Порядок — по МЕСТУ империи: решения ИИ полны выборов «первый подходящий», а
         * партия с одним зерном обязана повторяться. Здесь стоял порядок по
         * идентификатору с уверением, что он задан, — а идентификатор это случайный UUID,
         * и первый подходящий сосед от прогона к прогону был разным (трек техдолга, п. 16).
         */
        /**
         * С кем империя знакома СЕЙЧАС — п. 15. Знакомство на паузе (потеряно по
         * дальности) не в счёт: шпионов и разведку к такому соседу не шлют. Война и
         * договоры при этом читаются как есть ({@link #stanceOf}) — пауза их не снимает.
         */
        List<UUID> knownRivals(UUID ownerId) {
            return stance.getOrDefault(ownerId, Map.of()).entrySet().stream()
                    .filter(entry -> Boolean.TRUE.equals(entry.getValue().getInContact()))
                    .map(Map.Entry::getKey)
                    .sorted(Comparator.comparing((UUID id) -> slots.getOrDefault(id, 0)))
                    .toList();
        }

        DiplomacyStance stanceOf(UUID playerId, UUID otherId) {
            DiplomacyRelationEntity relation = stance.getOrDefault(playerId, Map.of()).get(otherId);
            return relation == null ? null : relation.getStance();
        }

        /** Связывают ли империю договоры: пакт и союз запрещают нападение — п. 15. */
        Boolean attackForbidden(UUID playerId, UUID otherId) {
            DiplomacyRelationEntity relation = stance.getOrDefault(playerId, Map.of()).get(otherId);
            if (relation == null) {
                return Boolean.FALSE;
            }
            Set<DiplomacyTreaty> treaties = relation.getTreaties();
            return treaties.contains(DiplomacyTreaty.ALLIANCE)
                    || treaties.contains(DiplomacyTreaty.NON_AGGRESSION);
        }
    }

    /** Чужая колония глазами империи: планета, её система и то, что о ней известно. */
    private record Sighting(PlanetEntity planet, StarSystemEntity system, IntelService.Known known) {
    }

    private Galaxy load(TurnContext context, List<PlayerEntity> empires) {
        UUID gameId = context.game().getId();
        // Порядок флотов и их строк задаётся явно: база отдаёт строки как ей удобно, а
        // решения ИИ полны выборов «первый подходящий» и «наименьший из равных». Партия с
        // тем же зерном обязана повторяться до последнего числа — на этом держатся парные
        // прогоны балансировки (balance-metrics-works.txt, этап 0).
        // Ключи порядка — ИГРОВЫЕ, а не идентификаторы строк: id это случайный UUID, и
        // порядок по нему между двумя прогонами одной партии разный (см. выкуп ниже).
        // Место игрока и название звезды выводятся из зерна партии, ход создания — из
        // самой партии.
        Map<UUID, Integer> slotByPlayer = context.players().stream()
                .collect(Collectors.toMap(PlayerEntity::getId, PlayerEntity::getSlot));
        Map<UUID, String> systemNames = context.systems().stream()
                .collect(Collectors.toMap(StarSystemEntity::getId, StarSystemEntity::getName));
        List<FleetEntity> fleets = fleetRepository.findAllByGameId(gameId).stream()
                .sorted(Comparator
                        .comparing((FleetEntity fleet) ->
                                slotByPlayer.getOrDefault(fleet.getOwnerPlayerId(), 0))
                        .thenComparing(fleet ->
                                systemNames.getOrDefault(fleet.getStarSystemId(), ""))
                        .thenComparing(FleetEntity::getCreatedTurn)
                        // Последним ключом — курс и размер, а НЕ идентификатор строки: тот
                        // случайный, и два флота одного хозяина, заведённых в один ход у
                        // одной звезды, ложились бы в список по-разному от прогона к прогону.
                        .thenComparing(fleet ->
                                systemNames.getOrDefault(fleet.getTargetSystemId(), ""))
                        .thenComparing(FleetEntity::getShips))
                .toList();
        Map<UUID, ShipDesignEntity> designsById = shipDesignService.designsOfGame(gameId);
        Map<UUID, List<FleetShipEntity>> composition = fleets.isEmpty()
                ? Map.of()
                : fleetShipRepository.findAllByFleetIdIn(
                        fleets.stream().map(FleetEntity::getId).toList()).stream()
                // Порядок строк состава — порядком самих проектов: по названию их не
                // различить, у вытесненного и нового оно одно и то же (п. 8), а спор равных
                // решался идентификатором строки — случайным UUID.
                .sorted(GameOrder.fleetShips(designsById))
                .collect(Collectors.groupingBy(FleetShipEntity::getFleetId));

        Map<UUID, RaceEffects> races = context.players().stream()
                .collect(Collectors.toMap(PlayerEntity::getId, raceService::effects));

        Map<UUID, Map<UUID, DiplomacyRelationEntity>> stance = relationRepository
                .findAllByPlayerIdIn(empires.stream().map(PlayerEntity::getId).toList()).stream()
                .collect(Collectors.groupingBy(DiplomacyRelationEntity::getPlayerId,
                        Collectors.toMap(DiplomacyRelationEntity::getOtherPlayerId,
                                relation -> relation, (first, second) -> first)));

        // Агенты — одной выборкой на партию, как флоты и отношения: решение о них
        // принимается за каждую империю, и выборка «на игрока» била бы по всему ходу.
        Map<UUID, List<SpyEntity>> spies = spyRepository
                .findAllByOwnerPlayerIdIn(
                        empires.stream().map(PlayerEntity::getId).toList()).stream()
                .sorted(GameOrder.SPIES)
                .collect(Collectors.groupingBy(SpyEntity::getOwnerPlayerId));

        return new Galaxy(
                fleets,
                composition,
                designsById,
                fleetService.designSpeeds(designsById.values(), races),
                stance,
                empireInfoService.mightByPlayer(context),
                context.systems().stream()
                        .collect(Collectors.toMap(StarSystemEntity::getId, system -> system)),
                // Колонии считаются один раз на партию: гарнизон спрашивает их у каждой
                // колонии каждый ход, а ход галактику вычитывает ровно один раз.
                context.colonies().stream()
                        .filter(colony -> colony.getOwnerPlayerId() != null)
                        .collect(Collectors.groupingBy(PlanetEntity::getOwnerPlayerId,
                                Collectors.reducing(0, colony -> 1, Integer::sum))),
                races,
                spies,
                // Разведка всех империй — ОДНОЙ выборкой: спрашивать её на игрока значило
                // бы три запроса на империю каждый ход изнутри посчитанного хода.
                explorationService.exploredByAll(context.systems(), empires),
                slotByPlayer,
                context.colonies().stream()
                        .filter(colony -> colony.getOwnerPlayerId() != null)
                        .collect(Collectors.groupingBy(PlanetEntity::getOwnerPlayerId,
                                Collectors.mapping(context::systemOf, Collectors.toSet()))),
                // Туман войны — п. 15: глаза всех империй и память партии — одной выборкой.
                intelService.eyesByAll(context.systems(), empires, fleets, scannerRanges(context, empires)),
                intelService.memoryOfGame(gameId),
                intelService.alliesOfAll(empires.stream().map(PlayerEntity::getId).toList()),
                context.colonyContext()::buildings,
                intelService,
                intelService.monstersOfGame(gameId),
                techSight.observedInGame(gameId));
    }

    /** Дальность сканеров империй — по изученному из контекста хода, без выборок. */
    private Map<UUID, Integer> scannerRanges(TurnContext context, List<PlayerEntity> empires) {
        Map<UUID, Integer> ranges = new HashMap<>();
        for (PlayerEntity empire : empires) {
            ranges.put(empire.getId(), com.sddnw.server.domain.enums.ScannerTech.bestRange(
                    context.colonyContext().technologiesByOwner().getOrDefault(empire.getId(), Set.of()),
                    context.game().getGalaxyFeature()));
        }
        return ranges;
    }

    /**
     * Встречи флотов, оставшиеся с прошлого хода, — п. 8.
     * <p>
     * Фаза встреч ищет их <b>после</b> этой (порядок 14 против 8), поэтому решение
     * принимается ходом позже — так же, как у человека: он тоже видит встречу в итогах
     * хода и решает на следующем.
     * <p>
     * Бой двух империй ИИ считается «авто»: ставить их на тактическое поле незачем. Против живого
     * игрока ИИ открывает ТАКТИЧЕСКИЙ бой (22.10.2026, решение хозяина проекта): прежде и тут шёл
     * «авто», и игрок терял флот без поля и без обороны колонии на нём. Сторону ИИ на поле ведёт
     * сервер ({@code TacticalBattleService.isAi}), игрок узнаёт о бое в начале хода. Пока в системе
     * идёт другой бой, встреча ждёт. Само решение — от характера и от сил (см. {@link #attacks}).
     */
    private Set<UUID> resolveEncounters(TurnContext context, Galaxy galaxy) {
        // Флоты, которым на встрече не хватило сил напасть: они отходят к своим колониям (см. orders).
        Set<UUID> outmatched = new java.util.HashSet<>();
        Map<UUID, PlayerEntity> players = context.players().stream()
                .collect(Collectors.toMap(PlayerEntity::getId, java.util.function.Function.identity()));
        Set<UUID> busy = new java.util.HashSet<>(encounterService.battleSystems(context.game().getId()));
        for (FleetEncounterEntity encounter : encounterService.pendingOf(context)) {
            // Одна встреча может дойти до обеих сторон: первый разошёлся — решает второй.
            for (int step = 0; step < 2; step++) {
                if (!Boolean.TRUE.equals(encounter.getState().isPending())) {
                    break;
                }
                UUID deciderId = encounter.getState() == EncounterState.WAITING_FIRST
                        ? encounter.getFirstPlayerId()
                        : encounter.getSecondPlayerId();
                PlayerEntity decider = player(context, deciderId);
                if (decider == null || !Boolean.TRUE.equals(presence.aiDriven(decider))) {
                    break;
                }
                UUID opponentId = encounter.opponentOf(deciderId);
                PlayerEntity opponent = opponentId == null ? null : players.get(opponentId);
                boolean human = opponent != null && !Boolean.TRUE.equals(presence.aiDriven(opponent));
                if (human && busy.contains(encounter.getStarSystemId())) {
                    break;
                }
                EncounterDecision decision = Boolean.TRUE.equals(encounter.getBombard())
                        ? (Boolean.TRUE.equals(encounterService.bombardable(encounter, decider))
                                ? bombs(context, galaxy, decider, opponentId, encounter.getStarSystemId())
                                : notBombardable(decider))
                        : attacks(decider, opponentId, galaxy)
                                ? (strongEnough(encounter, decider, players)
                                        ? EncounterDecision.ATTACK
                                        : outmatched(galaxy, decider, encounter, outmatched))
                                : EncounterDecision.IGNORE;
                boolean tactical = human && decision == EncounterDecision.ATTACK;
                encounterService.decide(decider, context.turn(), encounter.getId(), decision, !tactical);
                if (tactical) {
                    busy.add(encounter.getStarSystemId());
                }
            }
        }
        return outmatched;
    }

    /** Раз в сколько ходов ИИ сверяет проекты кораблей с увиденными угрозами. <i>Реконструкция</i>, правится вдвое. */
    static final int REDESIGN_EVERY = 10;

    /**
     * Беды на подлёте к колониям империи — журнал, пункт 45: система → какая сила нужна стоящему там флоту, чтобы
     * беду отвести. Комету разбивает любой боевой флот (нужна сила больше нуля), чудище налёта — флот сильнее него.
     * Систему, где своего флота уже хватает, угроза не числит. От дракона, которого отвести нечем, ИИ откупается,
     * если казна держит откуп дважды (второй — на чёрный день): иначе дракон рушит колонию.
     */
    private Map<UUID, Integer> perils(TurnContext context, Galaxy galaxy, PlayerEntity empire) {
        Map<UUID, Integer> needed = new LinkedHashMap<>();
        List<com.sddnw.server.domain.entity.GalacticEffectEntity> mine = galacticEffects.active(context).stream()
                .filter(effect -> empire.getId().equals(effect.getPlayerId()) && effect.getStarSystemId() != null)
                .filter(effect -> effect.getKind() == com.sddnw.server.domain.enums.GalacticEvent.COMET
                        || (effect.getKind() == com.sddnw.server.domain.enums.GalacticEvent.MONSTER_RAID
                        && effect.getMonster() != null))
                .sorted(Comparator.comparing(com.sddnw.server.domain.entity.GalacticEffectEntity::getEndTurn))
                .toList();
        if (mine.isEmpty()) {
            return needed;
        }
        Map<UUID, Integer> powers = fleetService.powers(empire, galaxy.standing(empire.getId()), galaxy.composition());
        Map<UUID, Integer> present = new HashMap<>();
        for (FleetEntity fleet : galaxy.standing(empire.getId())) {
            present.merge(fleet.getStarSystemId(), powers.getOrDefault(fleet.getId(), 0), Integer::sum);
        }
        int strongest = powers.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        for (com.sddnw.server.domain.entity.GalacticEffectEntity effect : mine) {
            int need = effect.getKind() == com.sddnw.server.domain.enums.GalacticEvent.COMET
                    ? 0 : effect.getMonster().getStrength();
            if (present.getOrDefault(effect.getStarSystemId(), 0) > need) {
                continue;
            }
            if (effect.getMonster() == com.sddnw.server.domain.enums.SpaceMonster.DRAGON && strongest <= need
                    && empire.getCredits() >= 2 * GalacticEventService.DRAGON_BRIBE) {
                galacticEventService.bribe(empire, effect.getId());
                galacticEffects.active(context).remove(effect);
                log.info("ИИ {} откупился от дракона", empire.getName());
                continue;
            }
            needed.merge(effect.getStarSystemId(), need, Math::max);
        }
        return needed;
    }

    /**
     * Боевые корабли флота числом до {@code limit} — часть, которую можно увести, оставив гарнизон. Порядок —
     * по названию проекта: идентификаторы строк случайны, а партия обязана повторяться (см. «Грабли»).
     */
    private Map<UUID, Integer> warshipsUpTo(Galaxy galaxy, FleetEntity fleet, int limit) {
        Map<UUID, Integer> part = new LinkedHashMap<>();
        int left = limit;
        List<FleetShipEntity> rows = galaxy.composition().getOrDefault(fleet.getId(), List.of()).stream()
                .filter(row -> galaxy.role(row) == ShipRole.WARSHIP && row.getShips() > 0)
                .sorted(Comparator.comparing((FleetShipEntity row) -> {
                    ShipDesignEntity design = galaxy.designs.get(row.getDesignId());
                    return design == null ? "" : design.getName();
                }))
                .toList();
        for (FleetShipEntity row : rows) {
            if (left <= 0) {
                break;
            }
            int take = Math.min(left, row.getShips());
            part.merge(row.getDesignId(), take, Integer::sum);
            left -= take;
        }
        return part;
    }

    /**
     * Сил напасть не хватило — флот ИИ запоминается для отступления (22.10.2026, журнал, пункт 46): прежде он
     * оставался стоять под сильнейшим врагом и гиб, как только тот нападал сам.
     */
    private EncounterDecision outmatched(Galaxy galaxy, PlayerEntity decider, FleetEncounterEntity encounter,
                                         Set<UUID> outmatched) {
        galaxy.standing(decider.getId()).stream()
                .filter(fleet -> encounter.getStarSystemId().equals(fleet.getStarSystemId()))
                .forEach(fleet -> outmatched.add(fleet.getId()));
        return EncounterDecision.IGNORE;
    }

    /**
     * Перевес, без которого ИИ на встреченный флот не нападает, — в процентах от силы защиты (флот и оборона
     * колоний соперника). <i>Реконструкция</i> по осаде ({@code SIEGE_STRIKE_PERCENT} = 140): там ИИ идёт на
     * подготовленную оборону, здесь бой уже навязан встречей, и запас меньше.
     */
    static final int ATTACK_ADVANTAGE_PERCENT = 120;

    /**
     * Хватает ли сил напасть — п. 8, 22.10.2026 (решение хозяина проекта: «самоубийственные нападения на
     * заведомо более сильный флот и оборону ИИ допускать не должен»). Мера — та же, что у быстрого боя.
     */
    private boolean strongEnough(FleetEncounterEntity encounter, PlayerEntity decider, Map<UUID, PlayerEntity> players) {
        int[] forces = encounterService.strengths(encounter, decider, players);
        boolean enough = forces[0] * 100L >= (long) forces[1] * ATTACK_ADVANTAGE_PERCENT;
        if (!enough) {
            log.debug("ИИ {}: не нападает — сила {} против {}", decider.getName(), forces[0], forces[1]);
        }
        return enough;
    }

    /**
     * Бомбить ли беззащитную колонию — пункт 25. Только на войне, и только ту, которую не
     * берут десантом: колония, на которую хватает бойцов в системе, дороже живой — её
     * захватят. Остальное — «выжженная земля» оригинала: колония, которую не взять, стоит
     * врагу производства, науки и денег, а нам не стоит ничего.
     */
    private EncounterDecision bombs(TurnContext context, Galaxy galaxy, PlayerEntity decider, UUID opponentId,
                                    UUID systemId) {
        if (Boolean.TRUE.equals(galaxy.attackForbidden(decider.getId(), opponentId))) {
            log.debug("ИИ {}: бомбить не стал — договор", decider.getName());
            return EncounterDecision.IGNORE;
        }
        if (galaxy.stanceOf(decider.getId(), opponentId) != DiplomacyStance.WAR) {
            log.debug("ИИ {}: бомбить не стал — нет войны", decider.getName());
            return EncounterDecision.IGNORE;
        }
        int troops = galaxy.fleets().stream()
                .filter(fleet -> fleet.getOwnerPlayerId().equals(decider.getId()))
                .filter(fleet -> systemId.equals(fleet.getStarSystemId()) && !Boolean.TRUE.equals(fleet.isInFlight()))
                .mapToInt(galaxy::troops)
                .sum();
        boolean takeable = context.colonies().stream()
                .filter(colony -> opponentId.equals(colony.getOwnerPlayerId()))
                .filter(colony -> systemId.equals(context.systemOf(colony)))
                .anyMatch(colony -> troops >= troopsFor(context, galaxy, decider, colony));
        if (takeable) {
            log.debug("ИИ {}: бомбить не стал — колонию берёт десант", decider.getName());
        }
        return takeable ? EncounterDecision.IGNORE : EncounterDecision.BOMBARD;
    }

    /** Встреча «бомбить» устарела за ход: бомб, колонии или беззащитности уже нет. */
    private EncounterDecision notBombardable(PlayerEntity decider) {
        log.debug("ИИ {}: бомбить не стал — встреча устарела", decider.getName());
        return EncounterDecision.IGNORE;
    }

    /**
     * Нападать ли на встреченный флот.
     * <p>
     * Договор сильнее характера: пакт о ненападении и союз связывают руки, и проверить
     * это надо <b>до</b> вызова — отказ изнутри посчитанного хода валит весь ход.
     */
    private Boolean attacks(PlayerEntity decider, UUID opponentId, Galaxy galaxy) {
        if (Boolean.TRUE.equals(galaxy.attackForbidden(decider.getId(), opponentId))) {
            return Boolean.FALSE;
        }
        if (galaxy.stanceOf(decider.getId(), opponentId) == DiplomacyStance.WAR) {
            return Boolean.TRUE;
        }
        AiPersonality personality = decider.getAiPersonality();
        if (personality == null || Boolean.TRUE.equals(personality.seeksPeace())) {
            return Boolean.FALSE;
        }
        // Перевес меряется той же мощью империй, что и решение объявить войну (п. 15):
        // нападать на встречный флот, уступая сопернику вдвое, — не характер, а самоубийство.
        Integer mine = galaxy.might().getOrDefault(decider.getId(), 0);
        Integer theirs = galaxy.might().getOrDefault(opponentId, 0);
        return mine * 100 >= theirs * personality.getWarAdvantagePercent();
    }

    /**
     * Что флоты делают там, где уже стоят, — п. 4.1 и п. 12: основывают колонию и
     * высаживают десант. Сюда же попадает готовая колониальная база: селиться по соседству
     * ей можно, не отходя от планеты.
     */
    private void landings(TurnContext context, Galaxy galaxy, PlayerEntity empire) {
        settleReadyBases(context, empire);

        for (FleetEntity fleet : galaxy.standing(empire.getId())) {
            StarSystemEntity system = galaxy.systemById().get(fleet.getStarSystemId());
            if (system == null) {
                continue;
            }
            // Под сторожем не селятся (п. 11.1). Летела империя сюда, не зная о нём (туман
            // войны, п. 15), — а стоя в системе, видит его своими глазами. Без этой проверки
            // отказ «система под сторожем» прилетал изнутри хода и ронял его целиком.
            boolean guarded = galaxy.monster(empire.getId(), system) != null;
            if (!guarded && galaxy.count(fleet, ShipRole.COLONY) > 0) {
                bestFreePlanet(system, raceService.effects(empire))
                        .ifPresent(planet -> settle(context, empire, fleet, planet));
            }
            if (!guarded && galaxy.count(fleet, ShipRole.OUTPOST) > 0) {
                outpostSpot(system).ifPresent(planet -> plant(context, empire, fleet, planet));
            }
            if (galaxy.count(fleet, ShipRole.TRANSPORT) > 0) {
                invasionTarget(context, galaxy, empire, system, galaxy.troops(fleet))
                        .ifPresent(planet -> land(context, galaxy, empire, fleet, planet));
            }
            mindControl(context, galaxy, empire, fleet, system);
        }
    }

    /**
     * Готовая колониальная база заселяет соседнюю планету своей системы — п. 4.1.
     * <p>
     * Правило повторено здесь, а не взято у {@code ColonyService.colonize}: тот читает
     * планету из базы и сохраняет её сам, а фаза идёт внутри посчитанного хода, где
     * лишний запрос сбрасывает в базу всё, что ход успел изменить. Копии две, и держать
     * их в ногу приходится руками — счётчик механик про это уже забывали: колония от
     * базы у ИИ не считалась колонией, и в тесной галактике, где ИИ расселяется почти
     * одними базами, замер показывал ноль основанных колоний при тринадцати на карте.
     */
    private void settleReadyBases(TurnContext context, PlayerEntity empire) {
        for (PlanetEntity colony : context.coloniesOf(empire.getId())) {
            if (!Boolean.TRUE.equals(colony.getColonyBaseReady())) {
                continue;
            }
            Optional<PlanetEntity> target = bestFreePlanet(
                    colony.getStarSystem(), context.colonyContext().race(colony));
            if (target.isEmpty()) {
                continue;
            }
            PlanetEntity planet = target.get();
            planet.setOwnerPlayerId(empire.getId());
            planet.setCapturedTurn(null);
            planet.setPopulation(1);
            planet.setJobs(populationCalculator.defaultJobs(planet.getClimate(), 1));
            planet.setProjectCode(ColonyProject.TRADE_GOODS);
            planet.setProjectPoints(0);
            colony.setColonyBaseReady(Boolean.FALSE);
            activity.record(context.game().getId(), empire.getId(),
                    EmpireActivityService.COLONIZED);

            context.report().add(empire.getId(), "COLONY",
                    new MessageKey("turn.ai.settledByBase", empire.getName(), planet.getName()),
                    colony.getStarSystem().getId(), planet.getId());
            log.info("ИИ {} заселил {} колониальной базой", empire.getName(), planet.getName());
        }
    }

    /** Высадка колонии с корабля: дальше проверок и правил — дело {@link ExpeditionService}. */
    private void settle(TurnContext context, PlayerEntity empire, FleetEntity fleet, PlanetEntity planet) {
        expeditionService.colonize(empire, fleet.getId(), planet.getId());
        context.report().add(empire.getId(), "COLONY",
                new MessageKey("turn.ai.colonyFounded", empire.getName(), planet.getName()),
                planet.getStarSystem().getId(), planet.getId());
        log.info("ИИ {} основал колонию на {}", empire.getName(), planet.getName());
    }

    /** Застава на планете системы, где стоит флот, — п. 8. */
    private void plant(TurnContext context, PlayerEntity empire, FleetEntity fleet, PlanetEntity planet) {
        expeditionService.outpost(empire, fleet.getId(), planet.getId());
        context.report().add(empire.getId(), "OUTPOST",
                new MessageKey("turn.ai.outpostPlanted", empire.getName(), planet.getName()),
                planet.getStarSystem().getId(), planet.getId());
        log.info("ИИ {} поставил заставу на {}", empire.getName(), planet.getName());
    }

    /**
     * Куда ставить заставу в этой системе — п. 8.
     * <p>
     * Прежде всего на негодную для жизни планету: пояс астероидов или газовый гигант
     * колонии всё равно не достанется, а дальность от него та же. Годная под колонию
     * планета идёт в дело, только если другой в системе нет.
     */
    private Optional<PlanetEntity> outpostSpot(StarSystemEntity system) {
        List<PlanetEntity> free = system.getPlanets().stream()
                .filter(planet -> planet.getOwnerPlayerId() == null)
                .toList();
        return free.stream()
                .filter(planet -> !Boolean.TRUE.equals(planet.getClimate().getColonizable()))
                .findFirst()
                .or(() -> free.stream().findFirst());
    }

    /**
     * Кем работают жители колоний империи — п. 4.1.
     * <p>
     * Расстановка пересчитывается каждый ход: сперва столько фермеров, чтобы колония
     * себя кормила, остальные делятся между рабочими и учёными расчётом вариантов
     * ({@link AiJobsRules}, 24.10.2026) с весами по устремлению правителя.
     * Игроку так не делают — у него есть экран, — а у ИИ иначе новые жители навсегда
     * оставались бы рабочими, и наука империи стояла бы на месте.
     * <p>
     * <b>Фермеры считаются ПО СВОЕЙ РАСЕ И ЗДАНИЯМ</b>, а не по одному климату. Прежде
     * здесь стоял расчёт, знающий только климат, и империя ИИ расставляла жителей так,
     * будто раса у неё средняя: с плохими фермерами колония получала на четверть меньше
     * нужного и голодала вечно, а с хорошими копила излишек вместо того, чтобы отпустить
     * людей к станку. Сторона расы за −8 очков мерилась при этом силой −18,61 — это была
     * не её цена, а непочиненная расстановка (журнал, п. 3.66).
     * <p>
     * <b>А теперь фермеры считаются ПО ВСЕЙ ИМПЕРИИ, а не по колонии</b> — п. 4.1.1
     * (журнал, п. 3.100). Самопрокорм каждой колонии означал, что империя не
     * специализируется никогда, хотя игра умеет развозить излишек грузовым флотом. Цена
     * этого промаха была не в удобстве, а в замере: кормовая сторона расы прибавляла еду
     * на КАЖДОЙ колонии сразу, и вся кормовая ось оказалась переоценена — «хорошие
     * фермеры» за семь очков мерились восемнадцатью, литоворы за тринадцать —
     * пятьюдесятью. Правило целиком живёт в
     * {@link PopulationCalculator#farmersAcrossEmpire}; здесь только сбор таблиц.
     */
    private void distribute(TurnContext context, PlayerEntity empire) {
        Integer sciencePercent = SCIENCE_PERCENT.getOrDefault(
                empire.getAiObjective(), SCIENCE_PERCENT_DEFAULT);
        List<PlanetEntity> own = context.coloniesOf(empire.getId());
        if (own.isEmpty()) {
            return;
        }
        Farmlands lands = farmlands(context, own);
        List<Integer> farmers = populationCalculator.farmersAcrossEmpire(
                lands.tables(), lands.needs(),
                populationCalculator.freightCapacity(empire.getFreighters()));

        // Рабочие и учёные — расчётом вариантов (AiJobsRules, 24.10.2026): у каждой колонии таблица чистого
        // производства и науки при 0, 1, 2… учёных, посчитанная правилами самой колонии, и империя выбирает лучшее
        // сочетание под устремление правителя. Прежде — постоянная доля, слепая к недрам, лабораториям и грязи;
        // прежнее правило «хотя бы один учёный» (журнал, п. 3.73) расчёт покрывает сам: наука без единого учёного
        // для него ничего не стоит, и он её не бросает.
        ColonyService.ColonyContext colonies = context.colonyContext();
        List<List<AiJobsRules.Output>> tables = new ArrayList<>(own.size());
        List<Integer> start = new ArrayList<>(own.size());
        for (int index = 0; index < own.size(); index++) {
            PlanetEntity colony = own.get(index);
            int farming = farmers.get(index);
            int free = Math.max(0, colony.getPopulation() - farming);
            PopulationJobs before = colony.getJobs();
            List<AiJobsRules.Output> table = new ArrayList<>(free + 1);
            for (int scientists = 0; scientists <= free; scientists++) {
                // Колония считается при этой расстановке теми же правилами, что и в ходе: уборка, прокорм,
                // проценты строя и лидера. Расстановка ставится на время счёта и возвращается.
                colony.setJobs(new PopulationJobs(farming, free - scientists, scientists));
                table.add(new AiJobsRules.Output(colonyService.production(colony, colonies),
                        populationCalculator.research(scientists, colonies.effects(colony))));
            }
            colony.setJobs(before);
            tables.add(table);
            start.add(Math.min(free, Math.max(free > 0 ? 1 : 0, free * sciencePercent / 100)));
        }
        List<Integer> scientists = AiJobsRules.scientists(tables, start, sciencePercent);

        for (int index = 0; index < own.size(); index++) {
            PlanetEntity colony = own.get(index);
            int free = Math.max(0, colony.getPopulation() - farmers.get(index));
            PopulationJobs wanted = new PopulationJobs(
                    farmers.get(index), free - scientists.get(index), scientists.get(index));
            if (!wanted.equals(colony.getJobs())) {
                colony.setJobs(wanted);
            }
        }
    }

    /**
     * Колонии империи глазами расстановки фермеров — п. 4.1.1.
     *
     * @param tables еда каждой колонии при 0, 1, 2… фермерах
     * @param needs  сколько съедает каждая колония
     */
    private record Farmlands(List<List<Integer>> tables, List<Integer> needs) {
    }

    /**
     * Собирает таблицы еды по колониям империи — п. 4.1.1 (журнал, п. 3.100).
     * <p>
     * Таблицей, а не формулой: еду колонии считает {@code PopulationCalculator.food} — с
     * процентами зданий, надбавкой ферм и расой, — и обращать её значило бы завести
     * второе правило, которое однажды разъедется с первым. Население колонии измеряется
     * десятками, поэтому таблица дешевле обращения.
     * <p>
     * Ходов в базу здесь нет: и здания, и раса уже лежат в контексте хода.
     */
    private Farmlands farmlands(TurnContext context, List<PlanetEntity> own) {
        ColonyService.ColonyContext colonies = context.colonyContext();
        List<List<Integer>> tables = new ArrayList<>(own.size());
        List<Integer> needs = new ArrayList<>(own.size());
        for (PlanetEntity colony : own) {
            BuildingEffects effects = colonies.effects(colony);
            RaceEffects race = colonies.race(colony);
            List<Integer> table = new ArrayList<>(colony.getPopulation() + 1);
            for (int farmers = 0; farmers <= colony.getPopulation(); farmers++) {
                table.add(populationCalculator.food(colony.getClimate(), farmers, effects, race));
            }
            tables.add(List.copyOf(table));
            needs.add(populationCalculator.foodConsumption(colony.getPopulation(), race));
        }
        return new Farmlands(List.copyOf(tables), List.copyOf(needs));
    }

    /**
     * Сколько грузовиков нужно империи — п. 4.1.1 (журнал, п. 3.100).
     * <p>
     * Столько, чтобы развезти еду при ПОЛНОЙ специализации: в поле одни кормилицы,
     * остальные у станка. Это и есть та цель, ради которой грузовик строится; пока флота
     * не хватает, расстановка сама откатывается к самопрокорму — правило одно, и живёт оно
     * в {@link PopulationCalculator#farmersAcrossEmpire}.
     * <p>
     * <b>Почему это вообще понадобилось.</b> {@code FREIGHTER} не встречался в этой службе
     * НИ РАЗУ: империя ИИ грузовиков не строила, значит подвоз еды по империи был для неё
     * мёртв целиком, а ответ на голод — ровно один, загнать в поле ещё одного жителя.
     */
    private Integer freightersWanted(TurnContext context, PlayerEntity empire) {
        Integer forFood = foodFreighters(context, empire);
        // И РЕЙС ЖИТЕЛЕЙ СВЕРХ ЕДЫ — п. 4.1.1 (журнал, п. 3.102). Без этого слагаемого
        // литоворы не строили ни одного грузовика: еды им не надо вовсе, нужда выходила
        // нулём, — и перевозить жителей им было нечем. А именно им она и нужна больше
        // прочих: расселение у литоворов упирается только в людей.
        Integer forMove = wantedTransfer(context, empire)
                .filter(move -> !Boolean.TRUE.equals(move.sameSystem()))
                .map(move -> populationCalculator.freightersForTransfer(move.population()))
                .orElse(0);
        return forFood + forMove;
    }

    /** Сколько грузовиков нужно империи на один только подвоз еды — п. 4.1.1. */
    private Integer foodFreighters(TurnContext context, PlayerEntity empire) {
        List<PlanetEntity> own = context.coloniesOf(empire.getId());
        if (own.isEmpty()) {
            return 0;
        }
        Farmlands lands = farmlands(context, own);
        return populationCalculator.freightersForFood(
                populationCalculator.freightForSpecialisation(lands.tables(), lands.needs()));
    }

    /**
     * Переселение, которого империя хочет прямо сейчас — п. 4.1.1 (журнал, п. 3.102).
     *
     * @param from       откуда: колония, которой расти уже некуда
     * @param to         куда: колония с самым большим свободным местом
     * @param population сколько жителей
     * @param sameSystem в своей системе жители переходят сразу и без грузовиков
     */
    private record Move(PlanetEntity from, PlanetEntity to, Integer population, Boolean sameSystem) {
    }

    /**
     * Сколько жителей империя увозит за один раз — п. 4.1.1.
     * <p>
     * Пятеро: столько поднимает один грузовик еды, и столько же стоит перевозка пятерых —
     * по грузовику на жителя. Больше значит надолго занять весь флот, меньше — возить
     * бесконечно.
     */
    private static final Integer TRANSFER_POPULATION = 5;

    /**
     * Насколько полной считается колония, из которой пора увозить, — п. 4.1.1.
     * <p>
     * Восемь десятых вместимости: прирост в MOO II наибольший на половине и обращается в
     * НОЛЬ у полной колонии, поэтому держать людей на забитой планете — значит не
     * получать с них ни роста, ни новых колоний.
     */
    private static final Integer CROWDED_PERCENT = 80;

    /**
     * Куда и откуда империя ИИ везёт жителей — п. 4.1.1 (журнал, п. 3.102).
     * <p>
     * <b>Зачем.</b> {@code PopulationTransferService} не встречался в этой службе НИ РАЗУ:
     * перевозка жителей была механикой только для игрока. А без неё разваливается вся
     * стратегия расселения MOO II — плохая планета копит людей и стоит забитой, потому что
     * у полной колонии прирост нулевой, а хорошая растёт с одного жителя десятки ходов.
     * Человек играет наоборот: плохие миры кормят людьми хорошие. Сильнее всего это било по
     * литоворам: еды им не надо вовсе, поэтому грузовиков они не строили ни одного — и
     * возить жителей им тоже стало нечем.
     * <p>
     * <b>Правило.</b> Везём с самой забитой колонии на ту, где больше всего свободного
     * места. Внутри своей системы — даром и сразу; между звёздами — грузовиками, и только
     * тем флотом, что остался сверх подвоза еды: голод дороже расселения.
     * <p>
     * <b>Один рейс за ход на империю.</b> Рейс уходит в {@code TransferPhase} следующего
     * хода (порядок 6, раньше фазы ИИ), поэтому больше одного в воздухе не бывает — и
     * занятые грузовики можно не спрашивать у базы, а вычесть здесь же.
     */
    private Optional<Move> wantedTransfer(TurnContext context, PlayerEntity empire) {
        List<PlanetEntity> own = context.coloniesOf(empire.getId());
        if (own.size() < 2) {
            return Optional.empty();
        }
        ColonyService.ColonyContext colonies = context.colonyContext();

        PlanetEntity crowded = null;
        PlanetEntity roomiest = null;
        int mostRoom = 0;
        int fullest = 0;
        for (PlanetEntity colony : own) {
            Integer capacity = colonyService.maxPopulation(
                    colony, colonies.effects(colony), colonies.race(colony));
            if (capacity <= 0) {
                continue;
            }
            int room = capacity - colony.getPopulation();
            int filled = colony.getPopulation() * 100 / capacity;
            // Строгое сравнение и разбор равенства по имени: партия обязана повторяться,
            // а «первый подходящий из равных» без явного порядка расходится от прогона
            // к прогону.
            if (room > mostRoom
                    || (room == mostRoom && roomiest != null
                            && colony.getName().compareTo(roomiest.getName()) < 0)) {
                mostRoom = room;
                roomiest = colony;
            }
            if (colony.getPopulation() > 1 && filled >= CROWDED_PERCENT
                    && (filled > fullest
                            || (filled == fullest && crowded != null
                                    && colony.getName().compareTo(crowded.getName()) < 0))) {
                fullest = filled;
                crowded = colony;
            }
        }
        if (crowded == null || roomiest == null || crowded.getId().equals(roomiest.getId())) {
            return Optional.empty();
        }
        // Колонию нельзя оставить без населения, а привезти больше, чем поместится, —
        // некуда: оба предела правила перевозки, и оба проверены до отправки.
        int population = Math.min(TRANSFER_POPULATION,
                Math.min(crowded.getPopulation() - 1, mostRoom));
        if (population <= 0) {
            return Optional.empty();
        }
        Boolean sameSystem = crowded.getStarSystem() != null && roomiest.getStarSystem() != null
                && crowded.getStarSystem().getId().equals(roomiest.getStarSystem().getId());
        return Optional.of(new Move(crowded, roomiest, population, sameSystem));
    }

    /**
     * Есть ли этой колонии куда расти — п. 4.1.1 (журнал, п. 3.102).
     * <p>
     * Половина вместимости: по формуле прироста MOO II он наибольший ровно на половине и
     * обращается в ноль у полной колонии, поэтому дома окупаются на молодой колонии и почти
     * ничего не дают подросшей.
     */
    private Boolean roomToGrow(TurnContext context, PlanetEntity colony) {
        ColonyService.ColonyContext colonies = context.colonyContext();
        Integer capacity = colonyService.maxPopulation(
                colony, colonies.effects(colony), colonies.race(colony));
        return colony.getPopulation() * 2 <= capacity;
    }

    /**
     * Какого андроида строить колонии ИИ — п. 4.1 (перенос MOO II, {@code ColonyProject.ANDROID_*}).
     * <i>Реконструкция</i> правила выбора: колонии не хватает еды — фермер (он даёт еду и там, где
     * климат её не даёт); недра бедные и рабочий даёт меньше андроида — рабочий; иначе учёный.
     * Сверх потолка по размеру планеты андроид места не занимает и берётся всегда; занимающих место — не больше
     * трети вместимости: место нужно и жителям, иначе колония перестанет расти людьми, а каждый андроид съедает
     * единицу производства.
     */
    private String android(TurnContext context, PlanetEntity colony, Map<String, ColonyProjectDto> available) {
        ColonyService.ColonyContext colonies = context.colonyContext();
        Integer capacity = colonyService.maxPopulation(colony, colonies.effects(colony), colonies.race(colony));
        // Вместимость уже уменьшена на андроидов, занявших места, — третья доля считается от полной.
        Integer free = ColonyProject.androidsBeyondCap(colony.getPlanetSize());
        Integer taking = ColonyProject.androidsTakingRoom(colony.androids(), colony.getPlanetSize());
        if (colony.androids() >= free && (taking + 1) * 3 > capacity + taking) {
            return null;
        }
        String wanted;
        if (colonyService.foodLack(colony, colonies) > 0) {
            wanted = ColonyProject.ANDROID_FARMER;
        } else if (colony.getMinerals().getProductionPerWorker() + colonies.effects(colony).productionPerWorker()
                >= populationCalculator.researchPerScientist() + colonies.effects(colony).researchPerScientist()) {
            // Андроид работает как житель своего дела и ещё на 3 лучше (25.10.2026) — значит, к станку там, где рабочий
            // даёт не меньше учёного.
            wanted = ColonyProject.ANDROID_WORKER;
        } else {
            wanted = ColonyProject.ANDROID_SCIENTIST;
        }
        if (available.containsKey(wanted)) {
            return wanted;
        }
        // Изучены не все три вида (наука ИИ просит рабочих первыми) — берётся любой изученный: андроид даёт три
        // единицы своего дела в любом случае.
        for (String kind : List.of(ColonyProject.ANDROID_WORKER, ColonyProject.ANDROID_SCIENTIST,
                ColonyProject.ANDROID_FARMER)) {
            if (available.containsKey(kind)) {
                return kind;
            }
        }
        return null;
    }

    /** Отправляет рейс, если он возможен и есть чем везти, — п. 4.1.1. */
    private void transfers(TurnContext context, PlayerEntity empire) {
        Optional<Move> wanted = wantedTransfer(context, empire);
        if (wanted.isEmpty()) {
            return;
        }
        Move move = wanted.get();
        if (!Boolean.TRUE.equals(move.sameSystem())) {
            // Грузовики сперва кормят: еда важнее расселения, и отнимать их у подвоза
            // значит устроить голод ради роста.
            Integer forFood = foodFreighters(context, empire);
            Integer needed = populationCalculator.freightersForTransfer(move.population());
            if (empire.getFreighters() - forFood < needed) {
                return;
            }
        }
        transferService.sendFromTurn(context, empire, move.from(), move.to(), move.population());
    }

    /**
     * Офицеры империи ИИ — п. 6.
     * <p>
     * В MOO II лидеры служат и соседям, поэтому империя ИИ нанимает их теми же правилами,
     * что и человек: те же четыре места на род, та же цена, тот же {@code hire}. Своей
     * ветки правил у неё нет — разъехаться им было бы негде, и предложения ей делает та
     * же фаза лидеров, с той же поправкой на расу.
     * <p>
     * <b>Кого берёт.</b> Самого дорогого из предложенных, кого тянет казна с запасом:
     * цена лидера в этой игре и есть мера его силы — она сложена из звания, числа
     * способностей и принесённых технологий. Выбирать «по способности» значило бы
     * заводить ИИ второй набор предпочтений вдобавок к устремлению правителя.
     * <p>
     * <b>Куда ставит.</b> Туда, где от него больше проку: колониального — в систему самой
     * людной своей колонии, где своего лидера ещё нет (в системе служит один — п. 6),
     * корабельного — в самый крупный стоящий флот. Флот тоже берётся один на лидера:
     * четыре адмирала на один флот дали бы прибавку четырежды, а в оригинале офицер
     * приписан к своему кораблю.
     * <p>
     * <b>Кого отпускает.</b> Того, кому больше не может платить: жалованье в этой игре
     * уводит казну в минус молча (см. {@code LeaderPhase}), и без такого правила ИИ,
     * набравший восьмерых, оставался бы в долгах до конца партии. Уходит самый дорогой —
     * тот, из-за кого долг и вырос.
     */
    private void leaders(TurnContext context, Galaxy galaxy, PlayerEntity empire,
                         List<PlayerLeaderEntity> own) {
        if (own.isEmpty()) {
            return;
        }

        // Казна в минусе — с новыми офицерами это не лечится: империя отпускает самого
        // дорогого из служащих и в этот ход не нанимает никого.
        if (empire.getCredits() < 0) {
            own.stream()
                    .filter(row -> row.getState() == LeaderState.HIRED)
                    .max(Comparator.comparing(PlayerLeaderEntity::getSalary))
                    .ifPresent(row -> {
                        leaderService.dismiss(empire, row.getId());
                        log.info("ИИ {} уволил лидера {}: казна в минусе ({} кр.)",
                                empire.getName(), row.getLeaderCode(), empire.getCredits());
                    });
            return;
        }

        // Сперва пристроить тех, кто уже нанят: место могло появиться позже — новая
        // колония, новый флот. Нанятый без места не делает почти ничего.
        for (PlayerLeaderEntity row : own) {
            if (row.getState() != LeaderState.HIRED
                    || row.getStarSystemId() != null || row.getFleetId() != null) {
                continue;
            }
            UUID target = place(context, galaxy, empire, own, row.getKind());
            if (target == null) {
                continue;
            }
            leaderService.assign(empire, row.getId(), target, context.turn(),
                    homeSystem(context, empire));
        }

        for (LeaderKind kind : LeaderKind.values()) {
            long hired = own.stream()
                    .filter(row -> row.getKind() == kind)
                    .filter(row -> row.getState() == LeaderState.HIRED)
                    .count();
            if (hired >= LeaderRules.SLOTS_PER_KIND) {
                continue;
            }
            // Ставить некуда — значит и нанимать незачем: лидер в резерве жалованье берёт,
            // а работает только теми способностями, что действуют всегда. Первый прогон
            // это и показал: империя ИИ держала семерых, из них при деле был один.
            UUID target = place(context, galaxy, empire, own, kind);
            if (target == null) {
                continue;
            }
            own.stream()
                    .filter(row -> row.getKind() == kind)
                    .filter(row -> row.getState() == LeaderState.OFFERED)
                    .filter(row -> empire.getCredits() - row.getHireCost()
                            >= LEADER_TREASURY_RESERVE)
                    .max(Comparator.comparing(PlayerLeaderEntity::getHireCost))
                    .ifPresent(row -> {
                        leaderService.hire(empire, row.getId(), context.turn(),
                                context.game().getSeed());
                        leaderService.assign(empire, row.getId(), target, context.turn(),
                                homeSystem(context, empire));
                        log.info("ИИ {} нанял лидера {} за {} кр.",
                                empire.getName(), row.getLeaderCode(), row.getHireCost());
                    });
        }
    }

    /** Куда империи поставить лидера этого рода — п. 6; {@code null} — ставить некуда. */
    private UUID place(TurnContext context, Galaxy galaxy, PlayerEntity empire,
                       List<PlayerLeaderEntity> own, LeaderKind kind) {
        return kind == LeaderKind.COLONY
                ? colonySeat(context, empire, own)
                : flagship(galaxy, empire, own);
    }

    /** Система самой людной колонии, где колониального лидера ещё нет, — п. 6. */
    private UUID colonySeat(TurnContext context, PlayerEntity empire, List<PlayerLeaderEntity> own) {
        Set<UUID> taken = own.stream()
                .filter(row -> row.getState() == LeaderState.HIRED)
                .map(PlayerLeaderEntity::getStarSystemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return context.coloniesOf(empire.getId()).stream()
                .filter(colony -> !taken.contains(colony.getStarSystem().getId()))
                .max(Comparator.comparing(PlanetEntity::getPopulation))
                .map(colony -> colony.getStarSystem().getId())
                .orElse(null);
    }

    /** Самый крупный стоящий флот без своего офицера — п. 6. */
    private UUID flagship(Galaxy galaxy, PlayerEntity empire, List<PlayerLeaderEntity> own) {
        Set<UUID> taken = own.stream()
                .filter(row -> row.getState() == LeaderState.HIRED)
                .map(PlayerLeaderEntity::getFleetId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return galaxy.standing(empire.getId()).stream()
                .filter(fleet -> !taken.contains(fleet.getId()))
                .max(Comparator.comparing(FleetEntity::getShips))
                .map(FleetEntity::getId)
                .orElse(null);
    }

    /**
     * Родная система империи — та, где стоит офицерский резерв: назначенный туда лидер
     * приступает сразу, а в прочие добирается пять ходов (п. 6).
     */
    private UUID homeSystem(TurnContext context, PlayerEntity empire) {
        return context.coloniesOf(empire.getId()).stream()
                .filter(colony -> Boolean.TRUE.equals(colony.getHomeworld()))
                .findFirst()
                .map(colony -> colony.getStarSystem().getId())
                .orElse(null);
    }

    /**
     * Задания агентам — п. 13.
     * <p>
     * Первый агент встаёт на защиту (COUNTER): без контрразведки соседи обкрадывали бы империю
     * безнаказанно. Прежде он стоял «дома», а защиту считают только агенты на защите — у ИИ её
     * не было вовсе (22.10.2026). Остальные уходят к самой сильной знакомой империи — красть
     * технологии, а во время войны срывать ей стройку.
     * <p>
     * Задание ставится тем же {@link EspionageService#assign}, которым его ставит игрок:
     * второго свода правил разведки для ИИ нет. Выборка при этом одна на партию — агенты
     * приходят из {@link Galaxy}; сам {@code assign} читает строку агента ещё раз, но
     * зовут его лишь тогда, когда агент и правда без дела, то есть считанные разы за
     * партию.
     */
    private void missions(TurnContext context, Galaxy galaxy, PlayerEntity empire) {
        List<SpyEntity> spies = galaxy.spiesOf(empire.getId());
        if (spies.isEmpty()) {
            return;
        }
        if (spies.getFirst().getMission() == SpyMission.HOME) {
            espionageService.assign(empire,
                    new AssignSpyRequest("ai", spies.getFirst().getId(), SpyMission.COUNTER, null), context.turn());
        }
        if (spies.size() < 2) {
            return;
        }
        List<UUID> rivals = galaxy.knownRivals(empire.getId());
        if (rivals.isEmpty()) {
            return;
        }

        // Цель — сильнейший из знакомых: у него и красть выгоднее, и срывать стройку
        // важнее. Мощь берётся та же, по которой ИИ решает, воевать ли (п. 15).
        UUID target = rivals.stream()
                .max(Comparator.comparing(rival -> galaxy.might().getOrDefault(rival, 0)))
                .orElse(null);
        if (target == null) {
            return;
        }
        SpyMission mission = galaxy.stanceOf(empire.getId(), target) == DiplomacyStance.WAR
                ? SpyMission.SABOTAGE
                : SpyMission.STEAL_TECH;

        // Первый агент — на защите, остальные в деле. Без дела считается только тот, кто стоит
        // дома: отзывать работающего ради другой цели значило бы каждый ход обнулять его
        // подготовку.
        for (SpyEntity spy : spies.subList(1, spies.size())) {
            if (spy.getMission() != SpyMission.HOME) {
                continue;
            }
            espionageService.assign(empire,
                    new AssignSpyRequest("ai", spy.getId(), mission, target), context.turn());
            log.info("ИИ {} отправил агента с заданием {}", empire.getName(), mission);
        }
    }

    /**
     * Подчинение чужой колонии телепатами — п. 7, п. 12.
     * <p>
     * Телепату не нужен ни десант, ни бомбёжка: крупный корабль на орбите — и колония
     * меняет хозяина вместе с жителями. Для ИИ это прямая замена десанту, и без неё
     * сторона расы «телепаты» была неизмерима прогонами: путь к {@code mindControl} вёл
     * только из контроллера флота, то есть существовал для игрока и не существовал для
     * соседа.
     * <p>
     * Условия проверяются здесь, а не ловятся отказом: отказ прилетел бы изнутри
     * посчитанного хода и уронил бы его целиком.
     */
    private void mindControl(TurnContext context, Galaxy galaxy, PlayerEntity empire,
                             FleetEntity fleet, StarSystemEntity system) {
        RaceEffects race = galaxy.races().get(empire.getId());
        if (race == null || !Boolean.TRUE.equals(race.telepathic()) || !bigShip(galaxy, fleet)) {
            return;
        }
        // Самая людная из тех, что подчинению поддаются. Раньше бралась просто самая
        // людная: условий у подчинения было одно (крейсер), и отказать оно не могло.
        // Теперь их три, и последнее слово — за ExpeditionService.controllable: оборона
        // колонии и лидер-телепат её хозяина (п. 7, журнал п. 3.92). Спрашивается он ПО
        // УБЫВАНИЮ населения и только у своих же кандидатов — щит над лучшей колонией не
        // повод бросить соседнюю, а список тут короткий: это колонии одной системы.
        PlanetEntity target = context.colonies().stream()
                .filter(colony -> system.getId().equals(context.systemOf(colony)))
                .filter(colony -> colony.getOwnerPlayerId() != null)
                .filter(colony -> !empire.getId().equals(colony.getOwnerPlayerId()))
                .filter(colony -> colony.getPopulation() > 0)
                .filter(colony -> galaxy.stanceOf(empire.getId(), colony.getOwnerPlayerId())
                        == DiplomacyStance.WAR)
                .filter(colony -> !Boolean.TRUE.equals(
                        galaxy.attackForbidden(empire.getId(), colony.getOwnerPlayerId())))
                .sorted(Comparator.comparing(PlanetEntity::getPopulation).reversed()
                        .thenComparing(PlanetEntity::getName))
                .filter(colony -> Boolean.TRUE.equals(expeditionService.controllable(colony)))
                .findFirst()
                .orElse(null);
        if (target == null) {
            return;
        }

        expeditionService.mindControl(empire, fleet.getId(), target.getId(),
                context.turn(), context.game().getId());
        context.report().add(empire.getId(), "MIND_CONTROL",
                new MessageKey("turn.ai.mindControlled", target.getName()),
                target.getStarSystem().getId(), target.getId());
        log.info("ИИ {} подчинил колонию {} телепатией", empire.getName(), target.getName());
    }

    /** Есть ли во флоте корабль не ниже крейсера — условие подчинения телепатами (п. 7). */
    private Boolean bigShip(Galaxy galaxy, FleetEntity fleet) {
        return galaxy.composition().getOrDefault(fleet.getId(), List.of()).stream()
                .filter(row -> row.getShips() > 0)
                .map(row -> galaxy.designs().get(row.getDesignId()))
                .filter(Objects::nonNull)
                .anyMatch(design -> shipDesignService.hullSize(design)
                        >= ExpeditionService.MIND_CONTROL_HULL_SIZE);
    }

    /** Высадка десанта с транспортов флота — п. 12. */
    private void land(TurnContext context, Galaxy galaxy, PlayerEntity empire,
                      FleetEntity fleet, PlanetEntity planet) {
        // Последнее слово — свежим взглядом, тем же, каким смотрит сам отказ
        // (GroundCombatService.land берёт постройки своей выборкой). Контекст хода однажды
        // разошёлся с ним: средняя галактика, ход 204, звёздная база Bellatrix II, достроенная
        // этим же ходом, — и отказ «оборона цела» уронил ход целиком. Высадка редка (единицы за
        // партию), и одна выборка на неё ход не утяжеляет.
        if (!Boolean.TRUE.equals(groundCombatService.landable(planet, colonyService.context(planet)))) {
            log.debug("ИИ {}: высадка на {} отложена — оборона цела", empire.getName(), planet.getName());
            return;
        }
        // Орбита за врагом — отказ изнутри хода уронил бы его целиком, поэтому спрашиваем заранее (пункт 40).
        if (Boolean.TRUE.equals(fleetService.orbitHeldAgainst(empire.getId(), planet.getStarSystem().getId()))) {
            log.debug("ИИ {}: высадка на {} отложена — орбиту держит враг", empire.getName(), planet.getName());
            return;
        }
        GroundCombatService.Outcome outcome = expeditionService.invade(
                empire, fleet.getId(), planet.getId(), context.turn(), context.game().getId());
        context.report().add(empire.getId(), "INVASION",
                new MessageKey(Boolean.TRUE.equals(outcome.captured())
                        ? "turn.ai.invasionWon"
                        : "turn.ai.invasionLost", planet.getName()),
                planet.getStarSystem().getId(), planet.getId());
        log.info("ИИ {} высадил десант на {}: {}", empire.getName(), planet.getName(),
                Boolean.TRUE.equals(outcome.captured()) ? "взята" : "отбит");
    }

    /**
     * Куда высаживать десант в этой системе — п. 12.
     * <p>
     * Годится только колония врага, с которым идёт война и которого не защищает договор,
     * и только если десанта хватает с перевесом: наземный бой считается силами сторон, и
     * слабый десант просто гибнет.
     */
    private Optional<PlanetEntity> invasionTarget(TurnContext context, Galaxy galaxy,
                                                  PlayerEntity empire, StarSystemEntity system,
                                                  Integer troops) {
        if (troops <= 0) {
            return Optional.empty();
        }
        return system.getPlanets().stream()
                .filter(planet -> planet.getOwnerPlayerId() != null)
                .filter(planet -> !planet.getOwnerPlayerId().equals(empire.getId()))
                .filter(planet -> planet.getPopulation() > 0)
                .filter(planet -> galaxy.stanceOf(empire.getId(), planet.getOwnerPlayerId())
                        == DiplomacyStance.WAR)
                .filter(planet -> !Boolean.TRUE.equals(
                        galaxy.attackForbidden(empire.getId(), planet.getOwnerPlayerId())))
                // БАРЬЕРНЫЙ ЩИТ НЕ ПУСКАЕТ ДЕСАНТ ВОВСЕ — п. 11, п. 12, и спросить об этом
                // надо ЗАРАНЕЕ: отказ прилетел бы изнутри посчитанного хода и уронил бы
                // ход целиком. Так и вышло на круге 7 — замер оборвался на 140-й партии из
                // пятисот. Правило живёт в GroundCombatService.landable, рядом с тем самым
                // местом, которое отказывает.
                .filter(planet -> Boolean.TRUE.equals(
                        groundCombatService.landable(planet, context.colonyContext())))
                // Орбиту держит видимый боевой флот врага — сесть нельзя, пока он там (пункт 40).
                .filter(planet -> !Boolean.TRUE.equals(galaxy.orbitHeld(empire.getId(), context.systemOf(planet))))
                .filter(planet -> worthLanding(context, galaxy, empire, planet, troops))
                .max(Comparator.comparing(PlanetEntity::getPopulation));
    }

    /**
     * Хватит ли этого десанта на эту колонию — п. 12.
     * <p>
     * Обе силы считает {@link GroundCombatService#strength} — тот самый, что потом и
     * решит бой: второго свода правил наземного боя в проекте нет, и оценка ИИ обязана
     * считаться тем же способом, что и сам бой. Иначе ИИ водил бы десанты в заведомо
     * проигранные высадки, а понять это можно было бы только по счётчику захватов.
     * <p>
     * Всё нужное лежит в контексте хода: изученное обеими сторонами, расы и постройки
     * колонии. Своих выборок фаза не делает — см. «Грабли» в правилах проекта.
     */
    private Boolean worthLanding(TurnContext context, Galaxy galaxy, PlayerEntity empire,
                                 PlanetEntity target, Integer troops) {
        return troops >= troopsFor(context, galaxy, empire, target);
    }

    /**
     * Сколько бойцов нужно, чтобы взять колонию с перевесом {@link #INVASION_ADVANTAGE_PERCENT},
     * — п. 12. Считается ТЕМ ЖЕ расчётом, что и сам бой ({@link GroundCombatService#strength}):
     * раса, изученные винтовки и броня, казармы колонии, домашняя прибавка подземных и
     * офицер системы-обороны (п. 6). Прежде так считалась только высадка, а цель, стройка
     * транспортов и полёт к цели — по головам («население × 1,5»): колония с казармами
     * намечалась, транспорты летели, а садиться было не по силам — и так по кругу
     * (проверка наземного боя, 03.10.2026). Сила линейна по числу бойцов, поэтому
     * нужное число — деление, а не подбор.
     */
    private Integer troopsFor(TurnContext context, Galaxy galaxy, PlayerEntity empire, PlanetEntity target) {
        /*
          ОЦЕНКА ПО ВИДИМОМУ — п. 15 (решение хозяина проекта, 03.10.2026): ИИ знает о чужой
          колонии ровно то, что увидел бы на её месте человек. Население — глазами или
          памятью ({@link IntelService}); казармы видны, их надбавка входит; раса защитника —
          только знакомого соседа (её стороны человек читает на экране «Расы»). Изученного
          защитником и его офицера обороны со стороны не видно никак — поэтому ИИ полагает
          чужую технику РАВНОЙ своей, а офицера нет. Прежде он считал по настоящим
          технологиям, казармам и офицеру цели, то есть знал больше любого игрока.
        */
        ColonyService.ColonyContext colony = context.colonyContext();
        IntelService.Known known = galaxy.seen(empire.getId(), target);
        if (known == null || known.population() <= 0) {
            return Integer.MAX_VALUE;
        }
        RaceEffects mine = colony.raceEffectsByOwner()
                .getOrDefault(empire.getId(), RaceEffects.NONE);
        RaceEffects theirs = galaxy.knownRivals(empire.getId()).contains(known.ownerId())
                ? galaxy.races().getOrDefault(known.ownerId(), RaceEffects.NONE)
                : RaceEffects.NONE;
        Set<String> ownTech = colony.technologiesByOwner().getOrDefault(empire.getId(), Set.of());
        int barracks = known.defences().stream()
                .map(code -> colony.catalog().get(code))
                .filter(java.util.Objects::nonNull)
                .mapToInt(building -> building.amount(BuildingEffectType.GROUND_DEFENCE_PERCENT))
                .sum();
        Integer perTrooper = groundCombatService.strength(1, mine, 0, Boolean.FALSE,
                GroundCombatTech.attackPercent(ownTech));
        Integer defence = groundCombatService.strength(known.population(), theirs, 0, Boolean.TRUE,
                defenderTechPercent(context, galaxy, empire, known.ownerId(), ownTech) + barracks);
        if (perTrooper <= 0) {
            return Integer.MAX_VALUE;
        }
        long needed = ((long) defence * INVASION_ADVANTAGE_PERCENT + perTrooper * 100L - 1) / (perTrooper * 100L);
        return (int) Math.max(1, Math.min(Integer.MAX_VALUE, needed));
    }

    /**
     * Наземная техника защитника, как её может знать ИИ (п. 15, решение хозяина проекта,
     * 03.10.2026): по УВИДЕННЫМ технологиям врага (винтовки, броня, снаряжение, разглядённые
     * в бою или сканерами) — или ПРЕДПОЛОЖЕНИЕМ по уровню его науки, когда тот виден: число
     * изученного знакомым соседом игрок читает на графике «Инфо». Предположение — доля своей
     * техники в той же пропорции, в какой его наука к своей, но не больше своей. Берётся
     * большее из двух: увиденное нельзя «забыть», а предположение не должно занижать то, что
     * уже видели. Незнакомый сосед — только увиденное.
     */
    private int defenderTechPercent(TurnContext context, Galaxy galaxy, PlayerEntity empire, UUID owner,
                                    Set<String> ownTech) {
        Set<String> observed = galaxy.observed().getOrDefault(empire.getId(), Map.of())
                .getOrDefault(owner, Set.of());
        int seen = GroundCombatTech.defencePercent(observed);
        if (!galaxy.knownRivals(empire.getId()).contains(owner)) {
            return seen;
        }
        int theirs = context.colonyContext().technologiesByOwner().getOrDefault(owner, Set.of()).size();
        int mine = Math.max(1, ownTech.size());
        int guess = GroundCombatTech.defencePercent(ownTech) * Math.min(theirs, mine) / mine;
        return Math.max(seen, guess);
    }

    /**
     * Стройка колоний империи — п. 10.
     * <p>
     * Переставляется только то, что стоит без дела: пустая стройка и товары. Начатое
     * здание ИИ не бросает — накопленное производство перешло бы в новую стройку, но
     * бросать начатое каждый ход значило бы не строить ничего.
     */
    private void projects(TurnContext context, Galaxy galaxy, PlayerEntity empire) {
        List<PlanetEntity> colonies = context.coloniesOf(empire.getId());
        if (colonies.isEmpty()) {
            return;
        }
        Boolean atWar = atWar(galaxy, empire);
        // Границу считаем ОДИН РАЗ на империю, а не на колонию: перебор «каждая моя
        // колония с каждой чужой» внутри посчитанного хода стоит дороже, чем кажется.
        Set<UUID> border = borderSystems(context, galaxy, empire);
        Set<UUID> alarm = alarmSystems(context, galaxy, empire);
        // Кузница похода на Стража (backlog-promo, пункт 3) — одна колония на империю.
        PlanetEntity forge = wardenForge(context, galaxy, empire);

        // Изученное — единственное, что открывает колонии НОВОЕ: здание, корпус, особый
        // проект. Число технологий империи и есть отметка, по которой колония понимает,
        // изменился ли список стройки с тех пор, как она смотрела его в последний раз.
        int known = context.colonyContext().technologiesByOwner()
                .getOrDefault(empire.getId(), Set.of()).size();

        // Грузовой флот считается ОДИН РАЗ на империю — п. 4.1.1 (журнал, п. 3.100): это
        // величина империи, а не колонии, и спрашивать её у каждой значило бы пересобирать
        // таблицы еды по три десятка раз за ход.
        Integer freightersWanted = freightersWanted(context, empire);
        // И закладывает грузовик ОДНА колония за ход. Без этого предела за грузовики
        // взялись бы разом все свободные — цель-то у них общая, — и империя на несколько
        // ходов перестала бы строить что-либо ещё.
        boolean freighterOrdered = false;

        for (PlanetEntity colony : colonies) {
            // КОЛОНИЯ НА ДОМАХ ТОЖЕ ПЕРЕСМАТРИВАЕТ ДЕЛО — п. 4.1.1 (журнал, п. 3.102).
            // Дома бесконечны, и «без дела» колония с ними не окажется никогда: выйти из
            // них нечем, кроме как подрасти. Поэтому условие выхода тут не технология, а
            // само население — пока расти есть куда, колония строит дома и не отвлекается;
            // переросла половину вместимости — возвращается в общую очередь дел.
            if (ColonyProject.HOUSING.equals(colony.getProjectCode())) {
                if (Boolean.TRUE.equals(roomToGrow(context, colony))) {
                    continue;
                }
            } else if (!Boolean.TRUE.equals(ColonyProject.idle(colony.getProjectCode()))
                    && !ColonyProject.TRADE_GOODS.equals(colony.getProjectCode())) {
                // Накопление (21.10.2026) — тоже «без дела»: на нём колония стоит, пока ей ничего не выбрали.
                continue;
            }
            // Эта колония уже смотрела список при том же числе технологий и не нашла
            // ничего — значит, не найдёт и сейчас. След лежит у КОЛОНИИ, а не у империи:
            // достроив здание, колония переходит на товары, то есть выглядит свободной, и
            // признак на уровне империи пропускал бы как раз тех, кому дело нужно.
            // Кузницу пометка «смотрела и не нашла» не останавливает: её дело — корабли, и
            // от числа технологий оно не зависит.
            boolean forging = forge != null && forge.getId().equals(colony.getId());
            if (Objects.equals(colony.getAiIdleTech(), known) && !forging) {
                // Смотрела и не нашла — дело у неё прежнее: товары. Накоплением ИИ «ничего» не
                // заменяет (21.10.2026): его казна и цены сторон рас меряны на товарах, и запас,
                // накопленный до этого хода, всё равно уйдёт в следующую стройку.
                if (ColonyProject.STORAGE.equals(colony.getProjectCode())) {
                    // Уход из накопления стоит запаса и у ИИ — правило одно (22.10.2026).
                    colonyService.applySwitch(colony, ColonyProject.STORAGE, ColonyProject.TRADE_GOODS,
                            context.colonyContext());
                    colony.setProjectCode(ColonyProject.TRADE_GOODS);
                    colony.setProjectDesignId(null);
                }
                continue;
            }
            Map<String, ColonyProjectDto> available = colonyService
                    .available(colony, context.colonyContext()).stream()
                    .collect(Collectors.toMap(ColonyProjectDto::code, project -> project,
                            (first, second) -> first));
            String choice = forging ? warship(context, galaxy, empire, available) : null;
            if (choice == null) {
                choice = choose(context, galaxy, empire, colony, available, atWar,
                        border.contains(context.systemOf(colony)),
                        alarm.contains(context.systemOf(colony)),
                        !freighterOrdered && empire.getFreighters() < freightersWanted);
            }
            if (ColonyProject.FREIGHTER.equals(choice)) {
                freighterOrdered = true;
            }
            if (choice == null || choice.equals(colony.getProjectCode())) {
                // Посмотрела и не нашла: до новой технологии список ей пересматривать
                // незачем.
                colony.setAiIdleTech(known);
                continue;
            }
            // Смена стройки стоит запаса и у ИИ — то же правило, что у игрока (22.10.2026).
            colonyService.applySwitch(colony, colony.getProjectCode(), choice, context.colonyContext());
            UUID designId = ColonyProject.shipDesign(choice);
            colony.setProjectCode(designId == null ? choice : ColonyProject.SHIP);
            colony.setProjectDesignId(designId);
            colony.setAiIdleTech(null);
            log.debug("ИИ {}: колония {} строит {}", empire.getName(), colony.getName(), choice);
        }

        buyProjects(context, empire, colonies);
    }

    /**
     * Выкуп стройки за кредиты — п. 10: ИИ докупает недостающее производство, как игрок.
     * <p>
     * <b>Зачем.</b> Деньги в игре есть, а девать их империи ИИ было некуда: казна росла и
     * лежала. От этого страдал не только ИИ, но и прибор балансировки — мерило денег
     * (этап 2) меряет доход за ход, а доход, который не во что превратить, ничего не
     * стоит: «богатые» за одиннадцать очков выходили силой +1,09, то есть почти нулём.
     * Механика, к которой у ИИ нет пути, для замера мертва — та же история, что была с
     * разведкой, телепатами и наземным боем.
     * <p>
     * <b>Правило покупки — реконструкция, и вот её смысл.</b> Оригинал говорит, что ИИ
     * выкупает, но не говорит когда. Взято то, как выкупает понимающий игрок:
     * <ul>
     *   <li>ОДНА покупка за ход на всю империю: казна общая, и спустить её за ход на пять
     *       колоний сразу значило бы остаться без содержания зданий;</li>
     *   <li>ПОЛОВИНА казны — потолок цены: так резерв остаётся сам собой, без отдельного
     *       числа, и растёт вместе с империей;</li>
     *   <li>берётся САМАЯ ДЕШЁВАЯ покупка: цена тем ниже, чем больше уже вложено (два
     *       кредита за единицу с половины стройки, четыре до неё —
     *       {@link PopulationCalculator#buyCost}), поэтому дешевле всего дотолкнуть почти
     *       готовое. Это же и самый выгодный размен кредитов на ходы.</li>
     * </ul>
     * Правила самой покупки здесь не повторяются: цену и списание считает
     * {@link ColonyService#buyFromTurn} — тот же путь, каким выкупает игрок.
     */
    private PlanetEntity buyProject(TurnContext context, PlayerEntity empire, List<PlanetEntity> colonies) {
        if (empire.getCredits() <= 0) {
            return null;
        }
        // ХОЗЯЙСТВО ВЫКУПАЕТСЯ ПЕРВЫМ И НА ВСЮ КАЗНУ — п. 10 (журнал, п. 3.74).
        PlanetEntity best = cheapest(context, colonies, empire.getCredits(), Kind.ECONOMY);
        // ОБОРОНА ПОД УГРОЗОЙ — ВТОРОЙ ОЧЕРЕДЬЮ И ТОЖЕ НА ВСЮ КАЗНУ (журнал, п. 3.94).
        // Деньги на то и нужны, чтобы успеть: станция, достроенная на ход позже десанта, не
        // стоит ничего. Правило общее с хозяйством — выкупается самое дешёвое из заложенного,
        // то есть ближайшее к готовности, а не самое грозное.
        if (best == null) {
            best = cheapest(context, colonies, empire.getCredits(), Kind.DEFENCE);
        }
        if (best == null) {
            best = cheapest(context, colonies, empire.getCredits() / 2, Kind.ANY);
        }
        if (best != null) {
            colonyService.buyFromTurn(empire, best, context.colonyContext());
        }
        return best;
    }

    /**
     * Выкуп по уровню — field-backlog, пункт 9: новичок и лёгкий денег на выкуп не тратят вовсе
     * (казна лежит — так играет тот, кто не знает о выкупе), обычный выкупает одно за ход, сложный —
     * до трёх, каждый раз заново по тому же правилу ({@link #buyProject}) и уже с оставшейся казной.
     * Выкупленная колония второй раз не берётся: её стройка оплачена.
     */
    private void buyProjects(TurnContext context, PlayerEntity empire, List<PlanetEntity> colonies) {
        List<PlanetEntity> left = new ArrayList<>(colonies);
        for (int i = 0; i < AiSkill.of(empire.getAiSkill()).getPurchasesPerTurn(); i++) {
            Integer before = empire.getCredits();
            PlanetEntity bought = buyProject(context, empire, left);
            if (bought == null || empire.getCredits().equals(before)) {
                return;
            }
            left.remove(bought);
        }
    }

    /**
     * Самая дешёвая покупка из доступных; {@code foundationOnly} — только хозяйство.
     * <p>
     * <b>Зачем разделение.</b> Правило «бери самую дешёвую» считает ОСТАТОК, а не цену вещи,
     * и потому систематически выбирало корабли: свежий завод (60 единиц, ничего не вложено)
     * стоит 240 кредитов, а колониальный корабль, достроенный на 460 из 500, — восемьдесят.
     * Корабль и правда выгоднее за кредит, и правило работало ровно как задумано. Измерено
     * летописью (журнал, п. 3.74): за 150 ходов ВСЕ ТРИНАДЦАТЬ покупок ушли в корабли, ни
     * одного здания; сила флота составила 2237 из 2649 мощи, и флот этот не воевал ни разу.
     * Империя обращала всю свою экономику в неподвижный флот.
     * <p>
     * <b>Потолок у хозяйства — вся казна, а не половина.</b> Половина оставалась резервом на
     * содержание зданий, но завод и лаборатория ДОХОД ПОДНИМАЮТ: купив их, империя бережёт
     * резерв, а не проедает. Прежний потолок требовал накопить 480 кредитов ради завода за
     * 240 — сорок ходов при доходе двенадцать, тогда как сам завод окупается за шесть ходов
     * производства. Риск при этом ограничен самим списком: в нём два здания по шестьдесят
     * единиц, дороже 240 кредитов такая покупка не бывает.
     */
    /** Что именно выкупаем: хозяйство, оборону или что угодно. */
    private enum Kind { ECONOMY, DEFENCE, ANY }

    /**
     * Годится ли эта стройка под такой выкуп.
     * <p>
     * Хозяйством считается то, что окупается по {@link #paybackTurns} и стоит не дороже
     * {@link #FULL_TREASURY_COST}: на всю казну берут дешёвое и быстро окупаемое, а
     * глубинная шахта за 250 единиц пусть ждёт общего правила половины.
     */
    private Boolean suits(TurnContext context, PlanetEntity colony, Kind kind) {
        if (kind == Kind.ANY) {
            return Boolean.TRUE;
        }
        String code = colony.getProjectCode();
        if (kind == Kind.DEFENCE) {
            return DEFENCE.contains(code);
        }
        Building building = buildingCatalog.byCode().get(code);
        if (building == null || building.cost() > FULL_TREASURY_COST) {
            return Boolean.FALSE;
        }
        Integer turns = paybackTurns(building, colony.getJobs(),
                colonyService.reliefGain(colony, context.colonyContext(), building));
        return turns != null && turns <= PAYBACK_TURNS;
    }

    private PlanetEntity cheapest(TurnContext context, List<PlanetEntity> colonies,
                                  Integer limit, Kind kind) {
        if (limit <= 0) {
            return null;
        }
        PlanetEntity best = null;
        Integer bestPrice = null;
        for (PlanetEntity colony : colonies) {
            if (!Boolean.TRUE.equals(suits(context, colony, kind))) {
                continue;
            }
            Integer price = colonyService.buyPrice(colony, context.colonyContext());
            if (price == null || price > limit) {
                continue;
            }
            if (bestPrice == null || price < bestPrice
                    // При равной цене выбор должен быть определённым, а не случайным:
                    // партия обязана повторяться до последнего числа (этап 0).
                    //
                    // ПО НАЗВАНИЮ, А НЕ ПО ИДЕНТИФИКАТОРУ, и это не придирка: id планеты —
                    // случайный UUID, который Hibernate выдаёт при записи строки, и во
                    // втором прогоне той же партии он выпадет другим. Ничья решалась
                    // определённо ВНУТРИ прогона и по-разному МЕЖДУ прогонами. Поймано
                    // сверкой по колониям: на 67-м ходу две только что основанные колонии
                    // одной системы (Alioth IV и Alioth V) стоили одинаково, и выкуп
                    // доставался то одной, то другой — дальше партии расходились целиком.
                    // Название планеты собрано из имени звезды и номера орбиты, выводится
                    // из зерна партии и уникально.
                    || (price.equals(bestPrice)
                            && colony.getName().compareTo(best.getName()) < 0)) {
                best = colony;
                bestPrice = price;
            }
        }
        return best;
    }

    /**
     * Что строить этой колонии — реконструкция поведения ИИ MOO II.
     * <p>
     * Порядок такой: сперва спасти колонию от голода, потом занять свободные планеты
     * (колониальная база в своей системе дешевле корабля вдвое с половиной и потому идёт
     * первой), потом обзавестись флотом, если идёт война, и только затем строить здания
     * по плану развития. Товары — ответ на «строить больше нечего», как и у человека.
     */
    private String choose(TurnContext context, Galaxy galaxy, PlayerEntity empire, PlanetEntity colony,
                          Map<String, ColonyProjectDto> available, Boolean atWar,
                          Boolean border, Boolean alarm, Boolean wantFreighter) {
        if (colonyService.foodLack(colony, context.colonyContext()) > 0) {
            String food = first(FOOD, available);
            if (food != null) {
                // ЕДА ИДЁТ МИМО ТОРМОЗА ПО СОДЕРЖАНИЮ, и нарочно: голод убивает жителей, а
                // с ними и доход, из которого содержание платится. Экономить на еде —
                // способ разориться быстрее, а не медленнее.
                return food;
            }
        }

        // СТОЛИЦА — п. 10.1: без неё мораль ВСЕХ колоний падает на пятую-половину, и новые
        // лидеры не приходят. Отстраивает её крупнейшая колония: у неё и производство больше,
        // и столица там простоит дольше. Список стройки предлагает её только империи без
        // столицы и только пока другая колония её не заложила.
        if (available.containsKey(CapitolRules.CODE) && colony == largestColony(context, empire)) {
            return CapitolRules.CODE;
        }

        // ГРУЗОВИК — п. 4.1.1 (журнал, п. 3.100), и стоит он здесь, рядом с едой, потому
        // что это та же еда, только чужая: без грузового флота излишек кормовых миров
        // некуда девать, и каждая колония вынуждена кормиться сама. Мимо тормоза по
        // содержанию он проходит по той же причине, что и ферма, — и заодно потому, что
        // содержания у него нет вовсе: грузовик не здание.
        if (Boolean.TRUE.equals(wantFreighter) && available.containsKey(ColonyProject.FREIGHTER)) {
            return ColonyProject.FREIGHTER;
        }

        // ТОРМОЗ ПО СОДЕРЖАНИЮ — п. 10 (журнал, п. 3.96). Дальше по цепочке колония не
        // увидит того, чего империи не прокормить: правило стоит ОДНИМ местом здесь, а не
        // повторяется в каждой ветке, потому что забыть его в одной из семи — вопрос
        // времени. Корабли через него не проходят: их содержание — командные очки, а не
        // кредиты, и меряется оно другим правилом (CommandRules).
        Map<String, Building> catalog = buildingCatalog.byCode();
        // Уровень сложности — field-backlog, пункт 9: как хорошо эта империя выбирает стройку.
        AiSkill skill = AiSkill.of(empire.getAiSkill());
        Map<String, ColonyProjectDto> affordable = available.entrySet().stream()
                .filter(entry -> {
                    Building building = catalog.get(entry.getKey());
                    return building == null
                            || (Boolean.TRUE.equals(affordable(context, empire, building))
                                    && !MoraleRules.useless(building, context.colonyContext().race(colony)));
                })
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue,
                        (first, second) -> first, LinkedHashMap::new));
        available = affordable;
        // Беззащитная чужая колония под боком — повод отложить мирные дела: десант
        // строится, пока цель есть, а не после того, как кончится всё остальное (п. 12).
        // Раньше транспорт стоял ниже зданий, колониальных кораблей и застав, и империя
        // добиралась до него только когда строить было больше нечего.
        // Андроиды сверх потолка по размеру планеты (ColonyProject.androidsBeyondCap) места жителя не занимают —
        // чистая прибавка разовой ценой (не больше пяти на колонию), и стоят они даже выше военной стройки: к позднему
        // ходу ИИ воюет почти всегда, и ниже неё андроидов за 500 ходов не строил никто — все колонии изучивших
        // андроидов строили корабли (замер tools/ai_unused.py, 14.10.2026).
        if (colony.androids() < ColonyProject.androidsBeyondCap(colony.getPlanetSize())) {
            String free = android(context, colony, available);
            if (free != null) {
                return free;
            }
        }
        if (Boolean.TRUE.equals(atWar)) {
            String assault = assault(context, galaxy, empire, available);
            if (assault != null) {
                return assault;
            }
        }

        // ХОЗЯЙСТВО, КОТОРОЕ ОКУПАЕТСЯ БЫСТРЕЕ РАССЕЛЕНИЯ, — п. 10 (журнал, п. 3.94).
        // Здесь стоял список из двух зданий; теперь на его месте сравнение, и оно впускает
        // сюда любое здание справочника, которое ЭТОЙ колонии вернёт цену за двадцать ходов.
        // Список остался ниже, в развитии: там ждут своей очереди те, что пока не окупаются.
        // Основание остаётся списком, и это не пережиток. Завод и лаборатория стоят по
        // шестьдесят единиц и нужны КАЖДОЙ колонии, даже пустой: на колонии без рабочих
        // завод окупается за двенадцать ходов, то есть не проходит порог бесспорного — а
        // строить его всё равно надо, потому что ничего лучше у такой колонии нет вовсе.
        // Измерено попыткой обойтись одним правилом: заводов стало 11 вместо 32,
        // лабораторий 8 вместо 30, а голых колоний — 82 % вместо 61 %. Правило хорошо
        // говорит, что ДОБАВИТЬ к основанию, и плохо — что основанием является.
        // КАЗАРМЫ ПРЕЖДЕ ЗАВОДА у диктатуры и феодализма — п. 10.1. Их колония без казарм
        // теряет пятую часть ВСЕЙ выработки (мораль −20 %), и казармы за шестьдесят единиц
        // возвращают её первыми: оригинал прямо говорит, что такие колонии «don't get going
        // properly until they have a Barracks».
        if (context.colonyContext().race(colony).moraleWithoutBarracks() < 0
                && !Boolean.TRUE.equals(BuildingEffects.sum(context.colonyContext().buildings(colony)).barracks())
                && available.containsKey(MARINE_BARRACKS)) {
            return MARINE_BARRACKS;
        }
        // ДЕБЮТ СВОЕЙ РАСЫ — сложный уровень (пункт 9): родной мир первые ходы строит то, что
        // строили сильнейшие империи этой расы в замерах ({@link AiOpeningBook}).
        String book = fromBook(context, empire, colony, available, skill);
        if (book != null) {
            return book;
        }
        String foundation = first(FOUNDATION, available);
        if (foundation != null) {
            return foundation;
        }
        // ПЕРВЫЙ КОРАБЛЬ — РАЗВЕДЧИК, и он идёт сразу за основанием (19.10.2026). Колонизировать ИИ может
        // только разведанное, а разведывают боевые корабли; прежде первый строился лишь после колониальных
        // баз и окупаемых зданий родного мира — к пятидесятому ходу. Пока соседей было много в четырёх
        // парсеках, это сходило; с окрестностью дома одной на всех (galaxy.HomeNeighbourhood) пять империй из
        // восьми не сделали к 80-му ходу ни одного перелёта и не основали ни одной колонии вне дома.
        if (Boolean.TRUE.equals(colony.getHomeworld())
                && warshipsAndYards(context, galaxy, empire) == 0
                && !unexplored(context, galaxy, empire, reachable(context, empire)).isEmpty()) {
            String scout = scout(available);
            if (scout != null) {
                return scout;
            }
        }
        // Окупаемость на месте — только у тех, кто умеет считать (пункт 9): лёгкие уровни строят
        // по списку развития, не спрашивая, что ЭТОЙ колонии выгоднее.
        String obvious = skill.getBuild() == AiSkill.BuildChoice.PAYBACK
                ? worthwhile(context, colony, available, FAST_PAYBACK_TURNS) : null;
        if (obvious != null) {
            return obvious;
        }

        // Космическая академия — п. 8 (14.10.2026): выработки у неё нет, окупаемость её не берёт никогда, и замер
        // tools/ai_unused.py показал ноль академий при изученной технологии у всех семи империй. Строится ОДНА на
        // империю, на главной верфи (колония с наибольшим производством), когда империя воюет или правитель
        // воинствен: построенные там корабли выходят обученными, а стоящие в системе учатся. Стоит ВЫШЕ кораблей и
        // обороны: ниже главная верфь до неё не доходила (второй замер — снова ноль), а стоит она 100 и одна на империю.
        if (available.containsKey(SPACE_ACADEMY) && Boolean.TRUE.equals(armsRace(empire.getAiPersonality(), atWar))
                && Boolean.TRUE.equals(academyYard(context, empire, colony))) {
            return SPACE_ACADEMY;
        }

        // ТРЕВОГА: над колонией стоит враг или чужой десант — п. 8, п. 12 (журнал, п. 3.94).
        // Единственная оборонительная ветка выше расселения, и список тут полный, военный:
        // выбирать между колониальным кораблём и станцией, когда транспорты уже на орбите,
        // не приходится вовсе.
        if (Boolean.TRUE.equals(alarm)) {
            String guard = first(DEFENCE, available);
            if (guard != null) {
                return guard;
            }
        }
        // РАЗВЕДКА — п. 13, и она стоит ЗДЕСЬ, выше расселения, нарочно.
        //
        // Стояла она в самом низу, после всех двадцати семи зданий развития, и намерение
        // было разумное: шпион ничего не производит, молодой империи он не по карману. На
        // деле очередь до него не доходила НИКОГДА — и не из-за зданий, а из-за
        // расселения: колониальная база, колониальный корабль или застава находятся у
        // растущей империи почти всегда, и решение принималось выше по цепочке. Замер
        // живой партии: НОЛЬ построенных агентов и ноль заданий за 150 ходов у восьми
        // империй. Прибор балансировки мерил не слабость «шпионов», а то, что игра их не
        // трогала, — та же история, что была с наземным боем, защитой кораблей и
        // договорами.
        //
        // Исключение узкое и ограниченное двумя агентами: первый по правилам разведки
        // сидит дома контрразведкой, и заданий не выполняет вовсе, поэтому для живого
        // мерила нужен второй. Дальше разведка снова уходит в самый низ — набирать третьего
        // колония будет, только когда строить ей больше нечего. Берётся за них СТОЛИЦА: у
        // провинций свои дела, а предел SPIES_AT_ONCE иначе выбрали бы все разом.
        if (Boolean.TRUE.equals(colony.getHomeworld())
                && available.containsKey(ColonyProject.SPY)
                && !galaxy.knownRivals(empire.getId()).isEmpty()
                && galaxy.spiesOf(empire.getId()).size() < SPIES_FROM_CAPITAL) {
            return ColonyProject.SPY;
        }

        if (available.containsKey(ColonyProject.COLONY_BASE)) {
            return ColonyProject.COLONY_BASE;
        }
        // Воюющая колония ставит оборону раньше кораблей и раньше расселения — п. 12.
        // Расширяться, теряя колонии, — худший из разменов: см. javadoc MARINE_BARRACKS.
        if (Boolean.TRUE.equals(atWar)) {
            String defence = first(DEFENCE, available);
            if (defence != null) {
                return defence;
            }
        }
        // Совсем без флота империя не живёт даже в мире: первый же чужой корабль отнимает
        // у неё колонию, а встречи флотов (п. 8) без кораблей не случаются вовсе. Один
        // боевой корабль поэтому строится раньше колониального: тот стоит впятеро дороже
        // и оставил бы колонию беззащитной на десятки ходов. Остальной гарнизон — потом,
        // когда строить больше нечего.
        if (warshipsAndYards(context, galaxy, empire) == 0) {
            String first = warship(context, galaxy, empire, available);
            if (first != null) {
                return first;
            }
        }

        Set<UUID> reachable = reachable(context, empire);
        if (available.containsKey(ColonyProject.COLONY_SHIP)
                && galaxy.owned(empire.getId(), ShipRole.COLONY) < COLONY_SHIPS_AT_ONCE
                && !settleTargets(context, galaxy, empire, reachable).isEmpty()) {
            return ColonyProject.COLONY_SHIP;
        }
        // Селиться некуда — значит, пора раздвигать дальность: застава ставится на любую
        // планету, и от неё империя дотянется до следующих звёзд (п. 8).
        if (available.containsKey(ColonyProject.OUTPOST_SHIP)
                && galaxy.owned(empire.getId(), ShipRole.OUTPOST) < OUTPOST_SHIPS_AT_ONCE
                && (!outpostTargets(context, galaxy, empire, reachable).isEmpty()
                        || wardenBreak(context, galaxy, empire, reachable) != null)) {
            return ColonyProject.OUTPOST_SHIP;
        }
        if (Boolean.TRUE.equals(atWar)) {
            String military = Boolean.TRUE.equals(warYard(context, empire, colony))
                    ? military(context, galaxy, empire, available) : null;
            if (military != null) {
                return military;
            }
        }

        // ГРАНИЦА С ОПАСНЫМ СОСЕДОМ — п. 15 (журнал, п. 3.94): оборона строится ДО войны,
        // а не после её объявления. Стоит ветка НИЖЕ расселения нарочно: война — это повод
        // бросить всё (там свой список выше), а сосед под боком — повод не оставлять границу
        // голой, но не повод перестать расти. Иначе империя на большой галактике, где соседи
        // видны почти всем, застроила бы оборону вместо колоний.
        if (Boolean.TRUE.equals(border)) {
            String guard = first(BORDER_DEFENCE, available);
            if (guard != null) {
                return guard;
            }
        }

        // Хозяйство, которое окупается не так быстро, но всё же окупается, — п. 10.
        // Расселение уже получило своё выше, и дальше колония вкладывается в себя, а не
        // ждёт, пока кончатся свободные планеты во всей галактике.
        String worthwhile = skill.getBuild() == AiSkill.BuildChoice.PAYBACK
                ? worthwhile(context, colony, available, PAYBACK_TURNS) : null;
        if (worthwhile != null) {
            return worthwhile;
        }

        String building = first(development(context, colony, skill), available);
        if (building != null) {
            return building;
        }

        // ДОМА — п. 4.1.1 (журнал, п. 3.102), вторая половина расселения по-человечески.
        //
        // `HOUSING` не встречался в этой службе НИ РАЗУ: колония ИИ росла только сама собой.
        // А дома в MOO II и есть тот способ, каким производство обращается в жителей, и
        // нужны они там, где расти есть куда: прирост наибольший у полупустой колонии, а у
        // забитой он нулевой — той нужен рейс отсюда, а не новые жители.
        //
        // <b>Стоят они В САМОМ НИЗУ, и это не вкусовщина, а дважды выученный урок.</b>
        // Во-первых, дома — стройка БЕСКОНЕЧНАЯ, колония с ними не освобождается никогда:
        // поставленные выше завода, они на первом же ходу забрали все восемь родных миров и
        // продержали их триста ходов без единой постройки (ноль грузовиков, казна вдесятеро
        // против обычной — деньги копились, потому что их некуда было девать). Во-вторых,
        // поставленные хотя бы выше списка развития, они снова похоронили бы двадцать пять
        // зданий из двадцати семи — ту самую беду, которую чинил п. 3.94: у растущей империи
        // «есть куда расти» почти у каждой колонии почти всегда.
        // Отсюда место: сперва основание, расселение и ВСЁ, что окупается, — а дома
        // достаются тому, у кого дел получше не осталось вовсе. Это ровно бедная планета, и
        // её работа в империи как раз такая: растить людей для хороших миров.
        // Переделка планеты (п. 4.1.2.1, 13.10.2026, перенос MOO II) — выше домов: она тоже
        // растит колонию, но навсегда — больше места и еды с фермера. Гея прежде
        // терраформирования: у земной планеты терраформировать нечего. Искусственная планета —
        // новая планета системы под колониальную базу, тем же путём, что свободная.
        for (String reshape : List.of(ColonyProject.GAIA, ColonyProject.TERRAFORM, ColonyProject.ARTIFICIAL_PLANET)) {
            if (available.containsKey(reshape)) {
                return reshape;
            }
        }

        // Андроиды (п. 4.1, перенос MOO II) — выше домов: место в колонии они занимают сразу, а не
        // ростом.
        String android = android(context, colony, available);
        if (android != null) {
            return android;
        }

        if (available.containsKey(ColonyProject.HOUSING)
                && Boolean.TRUE.equals(roomToGrow(context, colony))) {
            return ColonyProject.HOUSING;
        }

        // Провинции берутся за агентов, только когда строить им больше нечего.
        if (available.containsKey(ColonyProject.SPY)
                && !galaxy.knownRivals(empire.getId()).isEmpty()
                && galaxy.spiesOf(empire.getId()).size() < SPIES_AT_ONCE) {
            return ColonyProject.SPY;
        }

        // Строить больше нечего — значит, пора думать об обороне (п. 8). Товары остаются
        // ответом только тогда, когда и корабля не поднять: колония, годами делающая
        // товары при пустом небе, — это не мирная империя, а беззащитная.
        // Поход на Wardenhold (backlog-promo, пункт 3) копит флот по военной норме: Стража
        // гарнизоном мирного времени не взять, а чужое удержание надо чем-то сбивать.
        String garrison = garrison(context, galaxy, empire, available,
                Boolean.TRUE.equals(atWar) || Boolean.TRUE.equals(wardenCampaign(context, galaxy, empire)));
        return garrison == null ? ColonyProject.TRADE_GOODS : garrison;
    }

    /**
     * Оборонительный флот — п. 8.
     * <p>
     * В мире по кораблю на колонию: этого хватает, чтобы встретить чужой флот и не отдать
     * колонию первому же десанту. На войне вдвое больше — не ради запаса, а чтобы было чем
     * идти в поход: гарнизон из колонии не уходит никуда, и норма мирного времени
     * оставляла империю без единого свободного корабля. Обе нормы укладываются в командные
     * очки империи (колония даёт два, фрегат занимает одно — {@link CommandRules}), поэтому
     * казну флот не проедает.
     */
    private String garrison(TurnContext context, Galaxy galaxy, PlayerEntity empire,
                            Map<String, ColonyProjectDto> available, Boolean atWar) {
        Integer warships = warshipsAndYards(context, galaxy, empire);
        Integer colonies = galaxy.coloniesOf(empire.getId());
        Integer quota = Boolean.TRUE.equals(atWar)
                ? WARSHIPS_PER_COLONY_AT_WAR
                : WARSHIPS_PER_COLONY_IN_PEACE;
        if (warships >= colonies * quota) {
            return null;
        }
        return warship(context, galaxy, empire, available);
    }

    /**
     * Десант под настоящую цель — п. 12: транспорты строятся, когда есть кого брать.
     * <p>
     * Целью считается колония врага, до которой империя дотягивается и которую её десант
     * способен взять с перевесом (п. 12). <b>Беззащитную берут и без прикрытия:</b> если в
     * системе цели нет чужого боевого флота, транспорту нечего бояться, и ждать
     * {@link #WARSHIPS_BEFORE_TRANSPORTS} кораблей незачем — в MOO II гражданский корабль
     * гибнет от первого нападения, но нападать там некому. Защищённую цель без флота не
     * берут: транспорт до неё не долетит.
     *
     * @return проект транспорта или {@code null} — цели нет, десанта уже хватает или
     *         строить транспорт нечем
     */
    private String assault(TurnContext context, Galaxy galaxy, PlayerEntity empire,
                           Map<String, ColonyProjectDto> available) {
        if (!available.containsKey(ColonyProject.TRANSPORT)) {
            return null;
        }
        Integer transports = galaxy.owned(empire.getId(), ShipRole.TRANSPORT);
        if (transports >= TRANSPORTS_AT_ONCE) {
            return null;
        }

        PlanetEntity target = invasionChance(context, galaxy, empire);
        if (target == null) {
            return null;
        }
        if (Boolean.TRUE.equals(guarded(context, galaxy, empire, target))
                && warshipsAndYards(context, galaxy, empire) < WARSHIPS_BEFORE_TRANSPORTS) {
            return warship(context, galaxy, empire, available);
        }

        Integer needed = troopsFor(context, galaxy, empire, target);
        return transports * ColonyProject.TRANSPORT_TROOPS < needed
                ? ColonyProject.TRANSPORT
                : null;
    }

    /**
     * Самая слабая чужая колония, которую империя и правда может взять, — п. 12.
     * <p>
     * «Может» это три условия разом: до неё дотягивается флот, с её хозяином идёт война и
     * договор не связывает руки, и её население по силам тому десанту, который империя
     * вообще способна собрать ({@link #TRANSPORTS_AT_ONCE} транспортов). Колония, которую
     * не взять и полным трюмом, целью не считается — копить под неё транспорты значит
     * стоять без стройки.
     */
    private PlanetEntity invasionChance(TurnContext context, Galaxy galaxy, PlayerEntity empire) {
        return invasionChance(context, galaxy, empire,
                TRANSPORTS_AT_ONCE * ColonyProject.TRANSPORT_TROOPS);
    }

    /** Телепатична ли раса империи — п. 7: от этого зависит, нужен ли ей десант вовсе. */
    private Boolean telepathic(Galaxy galaxy, PlayerEntity empire) {
        RaceEffects race = galaxy.races().get(empire.getId());
        return race != null && Boolean.TRUE.equals(race.telepathic());
    }

    /**
     * Та же цель, но с заданным запасом десанта.
     * <p>
     * Телепату запас не нужен вовсе ({@link Integer#MAX_VALUE}): он берёт колонию
     * подчинением, а не боем, и упираться в число транспортов ему незачем — п. 7.
     */
    private PlanetEntity invasionChance(TurnContext context, Galaxy galaxy, PlayerEntity empire,
                                        Integer mostTroops) {
        Set<UUID> reachable = reachable(context, empire);
        Set<UUID> committed = committedSystems(galaxy, empire);
        // Только колонии, которые империя ВИДИТ или помнит (п. 15, туман войны): хозяин и
        // население — глазами, без них — какими их застали в последний раз.
        return galaxy.sightings(empire.getId()).stream()
                .filter(seen -> seen.known().population() > 0)
                .filter(seen -> reachable.contains(seen.system().getId()))
                .filter(seen -> galaxy.stanceOf(empire.getId(), seen.known().ownerId())
                        == DiplomacyStance.WAR)
                .filter(seen -> !Boolean.TRUE.equals(
                        galaxy.attackForbidden(empire.getId(), seen.known().ownerId())))
                .filter(seen -> mostTroops == Integer.MAX_VALUE
                        || troopsFor(context, galaxy, empire, seen.planet()) <= mostTroops)
                // Колония, которой враг держит Wardenhold, — первая цель (backlog-promo,
                // пункт 3): её захват обрывает его счёт к победе. Дальше — колонии СЛАБЕЙШЕГО
                // врага (15.10.2026, журнал, пункт 32), а среди них — малолюднейшая. Прежде
                // выбиралась малолюднейшая колония любого врага, то есть только что отбитая у
                // соседа-гиганта: колонии ходили туда-обратно, а до крепости умирающего не
                // доходил никто, и за 500 ходов не добивали ни одной империи. Мощь врага видна на
                // графике «Инфо» (EmpireMightRules) — как и человеку.
                .min(Comparator.comparing((Sighting seen) ->
                                Boolean.TRUE.equals(heldWardenAgainst(context, empire, seen.planet())) ? 0 : 1)
                        // ЦЕЛЬ НЕ СКАЧЕТ (17.10.2026, журнал, пункт 38): где свой боевой флот уже стоит или куда уже
                        // летит, там война и продолжается. Прежде цель выбиралась заново каждый ход по мощи врага, а
                        // мощь двух соседей близка и гуляет: в следе флот через ход летал Bellatrix — Vega и обратно.
                        .thenComparing(seen -> committed.contains(seen.system().getId()) ? 0 : 1)
                        .thenComparing(seen -> galaxy.might().getOrDefault(seen.known().ownerId(), 0))
                        .thenComparing(seen -> seen.known().population())
                        .thenComparing(seen -> seen.planet().getName()))
                .map(Sighting::planet)
                .orElse(null);
    }

    /**
     * Сколько ходов колония считается свежевзятой — пункт 40. <i>Реконструкция</i> по следу партии: прежний хозяин
     * отбивал колонию за 2–15 ходов; двадцать — с запасом, и дальше флот свободен.
     */
    static final int HOLD_TURNS = 20;

    /**
     * Системы свежевзятых колоний, которые надо держать флотом, — пункт 40: колония захвачена не раньше {@link #HOLD_TURNS}
     * ходов назад (ход захвата помнит сама планета), и у врага, с которым идёт война, видимый боевой флот или транспорты
     * ближе {@link #THREAT_PARSECS} парсеков или летят прямо к ней. Нет угрозы — флот свободен идти дальше.
     */
    private Set<UUID> heldConquests(TurnContext context, Galaxy galaxy, PlayerEntity empire) {
        Set<UUID> fresh = new HashSet<>();
        for (PlanetEntity colony : context.coloniesOf(empire.getId())) {
            if (colony.getCapturedTurn() != null && context.turn() - colony.getCapturedTurn() <= HOLD_TURNS) {
                fresh.add(context.systemOf(colony));
            }
        }
        if (fresh.isEmpty()) {
            return Set.of();
        }
        double limit = (double) THREAT_PARSECS * THREAT_PARSECS;
        Set<UUID> held = new HashSet<>();
        for (FleetEntity fleet : galaxy.fleets()) {
            if (fleet.getOwnerPlayerId().equals(empire.getId()) || fleet.getShips() <= 0
                    || galaxy.stanceOf(empire.getId(), fleet.getOwnerPlayerId()) != DiplomacyStance.WAR
                    || (galaxy.count(fleet, ShipRole.WARSHIP) <= 0 && galaxy.count(fleet, ShipRole.TRANSPORT) <= 0)
                    || !Boolean.TRUE.equals(galaxy.sees(empire.getId(), fleet))) {
                continue;
            }
            StarSystemEntity at = Boolean.TRUE.equals(fleet.isInFlight())
                    ? null : galaxy.systemById().get(fleet.getStarSystemId());
            for (UUID seatId : fresh) {
                StarSystemEntity seat = galaxy.systemById().get(seatId);
                if (seatId.equals(fleet.getTargetSystemId())
                        || (seat != null && at != null && distanceSquared(seat, at) <= limit)) {
                    held.add(seatId);
                }
            }
        }
        return held;
    }

    /**
     * Системы, где свой боевой флот стоит или куда он летит, — фронт, на который империя уже потратилась (пункт 38).
     */
    private Set<UUID> committedSystems(Galaxy galaxy, PlayerEntity empire) {
        Set<UUID> systems = new java.util.HashSet<>();
        for (FleetEntity fleet : galaxy.fleets()) {
            if (fleet.getOwnerPlayerId().equals(empire.getId()) && fleet.getShips() > 0
                    && galaxy.count(fleet, ShipRole.WARSHIP) > 0) {
                systems.add(Boolean.TRUE.equals(fleet.isInFlight()) ? fleet.getTargetSystemId() : fleet.getStarSystemId());
            }
        }
        return systems;
    }

    /** Бомбардировщиков рядом с десантом не больше одного на столько боевых кораблей — реконструкция. */
    private static final int BOMBER_SHARE = 4;

    /**
     * Куда лететь бомбардировщикам, пока десант берёт свою цель, — пункт 25 (04.10.2026).
     * <p>
     * Колония врага в ДРУГОЙ системе, чем цель десанта ({@code except}): там, куда идёт
     * десант, жечь незачем — её захватят. И только та, у которой оборона не видна
     * ({@link Galaxy#landable}): встреча «бомбить» бывает лишь у беззащитной колонии, а с
     * платформами бомбардировщик, у которого пушек нет, проиграл бы бой за орбиту. Среди
     * таких первой идёт та, которую десантом не взять вовсе, затем самая населённая —
     * бомбёжка ей стоит дороже всего.
     */
    private PlanetEntity bombTarget(TurnContext context, Galaxy galaxy, PlayerEntity empire, UUID except) {
        Set<UUID> reachable = reachable(context, empire);
        int mostTroops = TRANSPORTS_AT_ONCE * ColonyProject.TRANSPORT_TROOPS;
        return galaxy.sightings(empire.getId()).stream()
                .filter(seen -> seen.known().population() > 0)
                .filter(seen -> reachable.contains(seen.system().getId()))
                .filter(seen -> !seen.system().getId().equals(except))
                .filter(seen -> galaxy.stanceOf(empire.getId(), seen.known().ownerId())
                        == DiplomacyStance.WAR)
                .filter(seen -> !Boolean.TRUE.equals(
                        galaxy.attackForbidden(empire.getId(), seen.known().ownerId())))
                .filter(seen -> Boolean.TRUE.equals(galaxy.landable(empire.getId(), seen.planet())))
                .min(Comparator.comparing((Sighting seen) ->
                                troopsFor(context, galaxy, empire, seen.planet()) > mostTroops ? 0 : 1)
                        .thenComparing(seen -> -seen.known().population())
                        .thenComparing(seen -> seen.planet().getName()))
                .map(Sighting::planet)
                .orElse(null);
    }

    /**
     * Стоит ли в системе цели чужой боевой флот: от этого зависит, нужно ли прикрытие.
     * <p>
     * <b>Не видно — значит прикрыто</b> (backlog-promo, пункт 8): без своих глаз в системе
     * ИИ не знает, есть ли там флот, и строит прикрытие заранее, как поступил бы
     * осторожный человек. Прежде он читал состав чужих флотов по всей галактике и слал
     * транспорты без прикрытия ровно туда, где флота не было.
     */
    private Boolean guarded(TurnContext context, Galaxy galaxy, PlayerEntity empire,
                            PlanetEntity target) {
        UUID system = context.systemOf(target);
        if (!Boolean.TRUE.equals(galaxy.hasEyes(empire.getId(), system))) {
            return Boolean.TRUE;
        }
        return galaxy.fleets().stream()
                .filter(fleet -> !fleet.getOwnerPlayerId().equals(empire.getId()))
                .filter(fleet -> !Boolean.TRUE.equals(fleet.isInFlight()))
                .filter(fleet -> system.equals(fleet.getStarSystemId()))
                // Скрытный флот разведке не виден: система кажется пустой, и ИИ пойдёт
                // туда без прикрытия — в этом и состоит сторона расы (п. 7).
                .filter(fleet -> Boolean.TRUE.equals(galaxy.sees(empire.getId(), fleet)))
                .anyMatch(fleet -> galaxy.count(fleet, ShipRole.WARSHIP) > 0);
    }

    /**
     * Чего империи не хватает для её же замысла — п. 15: по этому списку ИИ и выбирает,
     * что изучать ({@code ResearchService.autoChoose}).
     * <p>
     * Порядок нужд — порядок замысла. Сперва расселение: без колониального корабля империя
     * не выйдет за родную звезду вовсе, а прогоны показали, что вкус правителя доводит до
     * Power только двоих устремлений из шести — остальные сидели на одной колонии всю
     * партию. Дальше застава (она раздвигает дальность там, где селиться некуда) и
     * транспорт — но транспорт только тогда, когда война уже идёт: изучать десант в мирной
     * галактике незачем.
     * <p>
     * Считается по тому, что уже загружено ходом: изученное лежит в контексте колоний, а
     * воюет ли империя, спрашивает фаза исследований одной выборкой на партию — запрос
     * «на игрока» внутри посчитанного хода стоит дороже, чем кажется.
     *
     * @param known изученные империей технологии
     * @param atWar идёт ли у неё хоть одна война
     */
    /** Средство абордажа, которое ИИ изучает на войне нарочно, — штурмовые шаттлы (п. 8). */
    static final String BOARDING_TECH = "assault-shuttles";

    /**
     * Лестница оружия ИИ на войне — п. 8 (14.10.2026). <i>Реконструкция</i> по удару на 10 клеток места
     * (`ship-components.json`): ядерная ракета 8 → нейтронный бластер 12 (1350 ОИ) → фазеры 20 (6000) →
     * плазменная пушка (9500, обволакивает) → дисраптор (25 на 10 клеток, без ослабления) → Дробитель (40) → Копьё
     * новы (35000). Дисраптор и Дробитель встали в лестницу 15.10.2026, когда им дали свои свойства (журнал, пункт 31).
     * Промежуточное (меркулит 9, ионная пушка 5, гравитон 10) прибавляет меньше, чем стоит, и ступенью не считается.
     */
    static final List<String> WEAPON_LADDER =
            List.of("neutron-blaster", "phasors", "plasma-cannon", "disruptor-cannon", "mauler-device", "stellar-converter");

    /** Андроиды-рабочие — Biology (перенос MOO II, п. 4.1): место жителя, +3 производства. */
    static final String ANDROID_TECH = "android-workers";

    /**
     * Андроиды-фермеры — тот же уровень дерева, что и рабочие: обычная раса берёт ОДНУ технологию уровня, поэтому
     * фермеры — выбор вместо рабочих, а не довесок (п. 7, 14.10.2026).
     */
    static final String ANDROID_FARMER_TECH = "android-farmers";

    /**
     * С какой доли колоний империи, упёршихся в потолок или живущих на неласковом климате, ИИ ищет андроидов и
     * терраформирование — п. 4.1 (14.10.2026). <i>Реконструкция</i> по замеру партии ИИ (большая галактика, семь
     * империй): к сотому ходу у потолка 12 колоний из 16, к трёхсотому — 42 из 95, на неласковом климате 74 из 95;
     * при этом технологии андроидов к 300-му ходу изучали 0–2 империи, терраформирование — 0–1. Половина — шаг
     * «вдвое или пополам» от правила «хоть одна».
     */
    static final int COLONY_NEED_PERCENT = 50;

    /**
     * Технологии, которых просит хозяйство колоний, — п. 4.1: андроиды-рабочие, когда половина колоний упёрлась
     * в потолок населения (расти им больше некуда, а андроид — рабочий без места жителя в очереди роста),
     * терраформирование — когда половина колоний живёт не на земном климате и не на Гее. Идут в нужды науки
     * ПОСЛЕ основных (`ResearchPhase`): правило стройки у ИИ для них есть давно (`android`, переделка планет), а
     * технологии без нужды он не изучал.
     */
    public List<String> colonyTechnologies(TurnContext context, PlayerEntity empire, Set<String> known) {
        List<PlanetEntity> colonies = context.coloniesOf(empire.getId()).stream()
                .filter(colony -> colony.getPopulation() > 0)
                .toList();
        if (colonies.isEmpty()) {
            return List.of();
        }
        long crowded = colonies.stream()
                .filter(colony -> colony.getPopulation() >= colonyService.maxPopulation(colony,
                        context.colonyContext().effects(colony), context.colonyContext().race(colony)))
                .count();
        long harsh = colonies.stream()
                .filter(colony -> colony.getClimate() != com.sddnw.server.domain.enums.PlanetClimate.TERRAN
                        && colony.getClimate() != com.sddnw.server.domain.enums.PlanetClimate.GAIA)
                .count();
        // Колонии, где климат еды не даёт, — бесплодные, токсичные, облучённые: им андроид-фермер даёт то, чего не
        // дадут жители. Таких половина — империя берёт фермеров вместо рабочих (одна технология уровня, см. выше).
        long foodless = colonies.stream()
                .filter(colony -> !colonyService.canFarm(colony, context.colonyContext()))
                .count();
        List<String> wanted = new ArrayList<>(2);
        if (!known.contains(ANDROID_TECH) && !known.contains(ANDROID_FARMER_TECH)
                && crowded * 100 >= (long) colonies.size() * COLONY_NEED_PERCENT) {
            wanted.add(foodless * 100 >= (long) colonies.size() * COLONY_NEED_PERCENT
                    ? ANDROID_FARMER_TECH : ANDROID_TECH);
        }
        if (!known.contains(TerraformRules.TERRAFORMING_TECH)
                && harsh * 100 >= (long) colonies.size() * COLONY_NEED_PERCENT) {
            wanted.add(TerraformRules.TERRAFORMING_TECH);
        }
        return wanted;
    }

    /** Гаусс — ствол, который сам сбивает ракеты и истребители (16.10.2026, журнал, пункт 31). */
    static final String GAUSS_TECH = "gauss-cannon";

    /**
     * Плазменные торпеды — сильнейший удар на клетку места в игре (240 на 60 клеток), и тяжёлый одиночный выстрел
     * щит срезает меньше всего (класс щита вычитается с каждого выстрела, п. 8). Младшие торпеды на клетку слабее
     * плазменной пушки и ступенью против щитов не считаются.
     */
    static final String TORPEDO_TECH = "plasma-torpedo";

    /** С какого щита врага ИИ идёт к торпедам: класс V и выше (щит срезает с выстрела не меньше пяти). */
    static final Set<String> HEAVY_SHIELDS = Set.of("class-v-shields", "class-vii-shield", "class-x-shield");

    /**
     * ОТВЕТ НА ОРУЖИЕ ВРАГА — наука войны по увиденному (16.10.2026, журнал, пункт 31). Лестница оружия ведёт ИИ
     * к удару вообще, а гаусс и торпеды — ответы на то, ЧЕМ воюет враг, и без своей дороги их не изучал никто
     * (`tools/ai_unused.py`). Враг замечен с ракетами или истребителями — гаусс: он сбивает их сам, без
     * модификации ближней обороны, и на клетку бьёт сильнее фазеров. Замечены тяжёлые щиты — плазменные торпеды.
     * Видит ИИ только увиденное (п. 15): бой и сканеры флота, как и для эскорта.
     *
     * @param enemiesSeen увиденные технологии каждого врага, с которым идёт война
     */
    public List<String> counterTechnologies(Set<String> known, java.util.Collection<Set<String>> enemiesSeen) {
        List<String> wanted = new ArrayList<>(2);
        boolean missiles = false;
        boolean shields = false;
        for (Set<String> seen : enemiesSeen) {
            for (ShipComponent part : shipCatalog.components(ShipComponentSlot.WEAPON)) {
                if (part.weaponKind() == WeaponKind.MISSILE && part.requiredTechCode() != null
                        && seen.contains(part.requiredTechCode())) {
                    missiles = true;
                }
            }
            for (ShipComponent part : shipCatalog.components(ShipComponentSlot.SPECIAL)) {
                if (part.amount(com.sddnw.server.domain.enums.ShipEffectType.FIGHTER_BAY) > 0
                        && part.requiredTechCode() != null && seen.contains(part.requiredTechCode())) {
                    missiles = true;
                }
            }
            shields |= seen.stream().anyMatch(HEAVY_SHIELDS::contains);
        }
        if (missiles && !known.contains(GAUSS_TECH)) {
            wanted.add(GAUSS_TECH);
        }
        if (shields && !known.contains(TORPEDO_TECH)) {
            wanted.add(TORPEDO_TECH);
        }
        return wanted;
    }

    /** Увиденные технологии в партии — одной выборкой на ход (п. 15): зритель → чужая империя → коды. */
    public Map<UUID, Map<UUID, Set<String>>> observedInGame(UUID gameId) {
        return techSight.observedInGame(gameId);
    }

    /** Космическая академия — здание с действием {@code SPACE_ACADEMY} (п. 8). */
    static final String SPACE_ACADEMY = "space-academy";

    /**
     * Главная ли это верфь империи без академии — п. 8: колония с наибольшим производством (ничья — названием
     * планеты, партия обязана повторяться), и ни одна колония империи академии ещё не имеет.
     */
    private Boolean academyYard(TurnContext context, PlayerEntity empire, PlanetEntity colony) {
        List<PlanetEntity> mine = context.coloniesOf(empire.getId());
        boolean built = mine.stream().anyMatch(one -> SPACE_ACADEMY.equals(one.getProjectCode())
                || context.colonyContext().buildings(one).stream()
                        .anyMatch(building -> SPACE_ACADEMY.equals(building.code())));
        if (built) {
            return Boolean.FALSE;
        }
        PlanetEntity yard = mine.stream()
                .max(Comparator.comparing((PlanetEntity one) -> colonyService.production(one, context.colonyContext()))
                        .thenComparing(PlanetEntity::getName, Comparator.reverseOrder()))
                .orElse(null);
        return yard != null && yard.getId().equals(colony.getId());
    }

    /** Отсеки истребителей — Physics, перенос MOO II (п. 8). */
    static final String FIGHTER_BAY_TECH = "fighter-bays";

    /** Слабейший и самый дешёвый ствол истребителя — лазер (п. 8, {@code TacticalBattleService.fighterBeam}). */
    static final String FIGHTER_BEAM_TECH = "laser-cannon";

    public List<String> wantedTechnologies(Set<String> known, Boolean atWar) {
        return wantedTechnologies(known, atWar, Boolean.FALSE);
    }

    /**
     * Те же нужды, но с походом за Wardenhold — backlog-promo, пункт 3.
     *
     * @param wardenhold в партии побеждает удержание особой звезды: тогда после расселения
     *                   идёт ДАЛЬНОСТЬ — дейтериевые и иридиевые элементы и дополнительные
     *                   баки. Звезда стоит в центре галактики, и замер показал её
     *                   недосягаемой у всех империй сто пятьдесят ходов: базового топлива
     *                   хватает на соседей, но не на центр.
     */
    public List<String> wantedTechnologies(Set<String> known, Boolean atWar, Boolean wardenhold) {
        return wantedTechnologies(known, atWar, wardenhold, atWar);
    }

    /**
     * Характеры, которые держат оружие в нуждах и в мирное время (п. 8, 14.10.2026): беспощадный и агрессивный
     * нападают с малым поводом или когда выгодно, и копят для этого флот заранее. Прочие идут к следующей
     * ступени оружия только на войне — замер партии на 250 ходов показал, что без войны ИИ до 200-го хода
     * стоял на ракетах.
     */
    static final Set<com.sddnw.server.domain.enums.AiPersonality> ARMED_IN_PEACE = Set.of(
            com.sddnw.server.domain.enums.AiPersonality.RUTHLESS, com.sddnw.server.domain.enums.AiPersonality.AGGRESSIVE);

    /** Держит ли правитель оружие в нуждах науки сейчас — на войне или по характеру ({@link #ARMED_IN_PEACE}). */
    public Boolean armsRace(com.sddnw.server.domain.enums.AiPersonality personality, Boolean atWar) {
        return Boolean.TRUE.equals(atWar) || (personality != null && ARMED_IN_PEACE.contains(personality));
    }

    /**
     * Нужды науки с гонкой вооружений отдельно от войны: {@code armsRace} добавляет следующую ступень оружия
     * ({@link #WEAPON_LADDER}), {@code atWar} — десант и средство абордажа.
     */
    public List<String> wantedTechnologies(Set<String> known, Boolean atWar, Boolean wardenhold, Boolean armsRace) {
        List<String> wanted = new ArrayList<>(8);
        /*
          Основа кораблестроения — ПЕРВОЙ: двигатель (Power) и топливо (Chemistry). Без обоих
          колония не поднимет ни одного корабля, и изученный колониальный корабль так и
          останется строкой дерева. Пока их выдавали на старте, нужды в них не было; с
          01.10.2026 стартовых технологий нет, и прогон партии ИИ показал ровно эту беду:
          Power изучали все (там колониальный корабль), а топливо — ни одна империя до 130-го
          хода, и расселение встало на базах родной системы — 24 колонии на восьмерых
          против 57 с выдачей.
         */
        for (String technology : List.of(ShipDesignRules.DRIVE_TECH, ShipDesignRules.FUEL_TECH)) {
            if (!known.contains(technology)) {
                wanted.add(technology);
            }
        }
        if (!known.contains(ColonyProject.COLONY_SHIP_TECH)) {
            wanted.add(ColonyProject.COLONY_SHIP_TECH);
        }
        if (!known.contains(ColonyProject.OUTPOST_SHIP_TECH)) {
            wanted.add(ColonyProject.OUTPOST_SHIP_TECH);
        }
        if (Boolean.TRUE.equals(atWar) && !known.contains(ColonyProject.TRANSPORT_TECH)) {
            wanted.add(ColonyProject.TRANSPORT_TECH);
        }
        /*
          Дальность — сразу за кораблями расселения, у ВСЕХ (19.10.2026). Окрестность родного мира
          теперь одна на всех (galaxy.HomeNeighbourhood): стартовое топливо достаёт до одной соседней
          звезды, а с её колонии до следующей уже пять с лишним парсеков. Без баков и дейтерия ИИ
          застревал на четырёх колониях: замер на огромной галактике — половина империй с четырьмя
          колониями к 150-му ходу и ни одного знакомства. Иридий — по-прежнему только ради Тессара.
         */
        for (String technology : List.of(FuelTech.EXTENDED_TANKS_CODE, FuelTech.DEUTERIUM_FUEL_CELLS.getCode())) {
            if (!known.contains(technology)) {
                wanted.add(technology);
            }
        }
        if (Boolean.TRUE.equals(wardenhold) && !known.contains(FuelTech.IRIDIUM_FUEL_CELLS.getCode())) {
            wanted.add(FuelTech.IRIDIUM_FUEL_CELLS.getCode());
        }
        // Ствол для истребителей (п. 8, 14.10.2026): звено бьёт лучом или снарядом империи с ближней
        // обороной, и изученный отсек без такого ствола ИИ не ставил ни разу — партия на 250 ходов,
        // восемь империй: отсек у пяти, лазер у трёх, носителей ноль. Лазер стоит 50 ОИ — он идёт
        // ДО хозяйства: после суперкомпьютера и робошахт до него не доходили и к 150-му ходу.
        if (known.contains(FIGHTER_BAY_TECH) && !known.contains(FIGHTER_BEAM_TECH)) {
            wanted.add(FIGHTER_BEAM_TECH);
        }
        // Хозяйство идёт ПОСЛЕ расселения, но раньше вкуса: колониальный корабль стоит 500
        // единиц, и строить его без завода значит строить втрое дольше. Зато и откладывать
        // расселение ради завода нельзя — пока империя сидит на родной звезде, ей не с кем
        // ни воевать, ни меняться (см. ECONOMY_TECHNOLOGIES).
        for (String technology : ECONOMY_TECHNOLOGIES) {
            if (!known.contains(technology)) {
                wanted.add(technology);
            }
        }
        // Средство абордажа — на войне и ПОСЛЕ хозяйства (п. 8): трофеи быстрого боя берёт
        // только флот, которому есть чем брать, а все три средства в дереве поздние (шаттлы
        // 900, тяговый луч 1150, транспортёры 2750). Без нужды ИИ доходил до них случайно, к
        // концу партии, и за две партии взял один трофей на полторы сотни выигранных боёв
        // (замер 03.10.2026). Шаттлы — дешевле прочих и берут корабль без условий.
        if (Boolean.TRUE.equals(atWar) && !known.contains(BOARDING_TECH)
                && !known.contains("transporters") && !known.contains("tractor-beam")) {
            wanted.add(BOARDING_TECH);
        }
        // Следующая ступень оружия — на войне и после хозяйства (п. 8, 14.10.2026). Без нужды ИИ до оружия
        // не доходил: три партии по 250 ходов, восемь империй — ни нейтронного бластера, ни фазеров ни у
        // кого, флот всю партию воевал ядерными и меркулитовыми ракетами. Ступень — первая неизученная
        // в WEAPON_LADDER: каждая заметно сильнее прежней по удару на клетку.
        if (Boolean.TRUE.equals(armsRace)) {
            WEAPON_LADDER.stream().filter(code -> !known.contains(code)).findFirst().ifPresent(wanted::add);
        }
        return wanted;
    }

    /**
     * Что строит воюющая империя — п. 8 и п. 12.
     * <p>
     * Сперва корабли прикрытия, потом транспорты: десант без флота гибнет, не долетев, —
     * гражданский корабль в MOO II уничтожается первым же нападением. Как транспортов
     * набралось на высадку, стройка снова уходит в боевые корабли.
     */
    private String military(TurnContext context, Galaxy galaxy, PlayerEntity empire,
                            Map<String, ColonyProjectDto> available) {
        Integer transports = galaxy.owned(empire.getId(), ShipRole.TRANSPORT);
        Integer warships = warshipsAndYards(context, galaxy, empire);

        if (warships < WARSHIPS_BEFORE_TRANSPORTS) {
            return warship(context, galaxy, empire, available);
        }
        Integer needed = troopsNeeded(context, galaxy, empire);
        if (available.containsKey(ColonyProject.TRANSPORT)
                && transports < TRANSPORTS_AT_ONCE
                && transports * ColonyProject.TRANSPORT_TROOPS < needed) {
            return ColonyProject.TRANSPORT;
        }
        return warship(context, galaxy, empire, available);
    }

    /**
     * Боевые корабли империи вместе с заложенными на стапелях — для военных правил стройки (п. 8, 14.10.2026).
     * Колонии решают по очереди внутри одного хода, а флот галактики снят до решений: пока у воюющей империи меньше
     * двух кораблей ({@link #WARSHIPS_BEFORE_TRANSPORTS}), каждая освободившаяся колония видела одно и то же «меньше
     * двух» и закладывала корабль — на позднем ходу, где флот тает в бою, так стояли почти все колонии. Заложенный
     * проект колонии ставится тут же ({@code setProjectCode} в цикле), поэтому следующая колония его уже видит.
     */
    private Integer warshipsAndYards(TurnContext context, Galaxy galaxy, PlayerEntity empire) {
        long building = context.coloniesOf(empire.getId()).stream()
                .filter(colony -> ColonyProject.SHIP.equals(colony.getProjectCode()))
                .count();
        return galaxy.owned(empire.getId(), ShipRole.WARSHIP) + (int) building;
    }

    /**
     * Доля колоний, которые на войне строят флот раньше хозяйства, — п. 8, п. 15 (14.10.2026). <i>Реконструкция</i>:
     * прежде военная стройка стояла выше хозяйства у КАЖДОЙ колонии воюющей империи, и, пока шла война (к позднему
     * ходу она идёт всегда), всякая освободившаяся колония брала корабль: к 500-му ходу так стояли 85 % колоний ИИ,
     * а биржа, роботизированный завод, космопорт и астроуниверситет не строились, хотя доход и казна позволяли
     * (замер tools/ai_unused.py с временным журналом выбора). Норма флота числом кораблей тут не помогала: на войне
     * корабли гибнут так же быстро, как строятся. Половина — шаг «вдвое или пополам».
     */
    static final int WAR_YARD_PERCENT = 50;

    /**
     * Строит ли эта колония флот на войне раньше хозяйства: она в производительной половине империи
     * ({@link #WAR_YARD_PERCENT}) — у неё и корабль выйдет быстрее. Прочие колонии воюющей империи растят хозяйство,
     * а корабль строят, только когда больше нечего (гарнизон в конце выбора). Ничья — по названию колонии.
     */
    private Boolean warYard(TurnContext context, PlayerEntity empire, PlanetEntity colony) {
        List<PlanetEntity> colonies = context.coloniesOf(empire.getId()).stream()
                .filter(one -> one.getPopulation() > 0)
                .sorted(Comparator.comparing((PlanetEntity one) ->
                                -colonyService.production(one, context.colonyContext()))
                        .thenComparing(PlanetEntity::getName))
                .toList();
        int yards = Math.max(1, (colonies.size() * WAR_YARD_PERCENT + 99) / 100);
        return colonies.stream().limit(yards).anyMatch(one -> one.getId().equals(colony.getId()));
    }

    /**
     * Сколько бойцов нужно, чтобы взять хоть одну колонию врага, — п. 12.
     * <p>
     * Считается по самой слабой колонии, до которой империя дотягивается: копить десант
     * под самую сильную незачем — война начинается с окраин.
     */
    private Integer troopsNeeded(TurnContext context, Galaxy galaxy, PlayerEntity empire) {
        Set<UUID> reachable = reachable(context, empire);
        // Идти войной можно только на колонию, которую видел или помнит (п. 15).
        Integer weakest = galaxy.sightings(empire.getId()).stream()
                .filter(seen -> reachable.contains(seen.system().getId()))
                .filter(seen -> galaxy.stanceOf(empire.getId(), seen.known().ownerId())
                        == DiplomacyStance.WAR)
                .filter(seen -> seen.known().population() > 0)
                .map(seen -> troopsFor(context, galaxy, empire, seen.planet()))
                .min(Comparator.naturalOrder())
                .orElse(0);
        return weakest;
    }

    /**
     * Какой боевой корабль колония поднимает — п. 8, п. 15: проект ТОЙ ЗАДАЧИ, которая сейчас
     * нужна империи ({@link #wantedMission}), а среди них — самый сильный (дорогой). Нет
     * проекта нужной задачи — линейный, нет и его — любой самый дорогой, как прежде.
     * <p>
     * Прежде правило было одно — «самый дорогой», — и флот ИИ был одинаковым против любого
     * врага (03.10.2026, просьба хозяина проекта: корабли под разные задачи).
     */
    private String warship(TurnContext context, Galaxy galaxy, PlayerEntity empire,
                           Map<String, ColonyProjectDto> available) {
        Map<UUID, ShipMission> missions = missionsOf(context, empire.getId());
        List<ColonyProjectDto> ships = available.values().stream()
                .filter(project -> ColonyProject.isShip(project.code()))
                .sorted(Comparator.comparing(ColonyProjectDto::code))
                .toList();
        if (ships.isEmpty()) {
            return null;
        }
        Comparator<ColonyProjectDto> byCost =
                Comparator.comparing(project -> project.cost() == null ? 0 : project.cost());
        ShipMission wanted = wantedMission(context, galaxy, empire, missions);
        log.debug("ИИ {}: задача стройки {}", empire.getName(), wanted);
        return ships.stream()
                .filter(project -> missionOf(project, missions) == wanted)
                .max(byCost)
                .or(() -> ships.stream()
                        .filter(project -> missionOf(project, missions) == ShipMission.LINE)
                        .max(byCost))
                .or(() -> ships.stream().max(byCost))
                .map(ColonyProjectDto::code)
                .orElse(null);
    }

    /**
     * Разведчик — САМЫЙ ДЕШЁВЫЙ боевой проект (19.10.2026): его дело долететь и посмотреть, а не драться.
     * Обычный выбор ({@link #warship}) берёт самый дорогой проект задачи, и первый корабль родного мира
     * строился по тридцать ходов — замер: 319 единиц на стапеле к 60-му ходу, а соседняя звезда не разведана.
     */
    private String scout(Map<String, ColonyProjectDto> available) {
        return available.values().stream()
                .filter(project -> ColonyProject.isShip(project.code()))
                .min(Comparator.comparing((ColonyProjectDto project) -> project.cost() == null ? 0 : project.cost())
                        .thenComparing(ColonyProjectDto::code))
                .map(ColonyProjectDto::code)
                .orElse(null);
    }

    /** Задача проекта из кода стройки {@code SHIP:<проект>}; проект игрока считается линейным. */
    private ShipMission missionOf(ColonyProjectDto project, Map<UUID, ShipMission> missions) {
        UUID design = ColonyProject.shipDesign(project.code());
        return design == null ? ShipMission.LINE : missions.getOrDefault(design, ShipMission.LINE);
    }

    /** Задачи действующих проектов империи — из контекста хода, без своей выборки. */
    private Map<UUID, ShipMission> missionsOf(TurnContext context, UUID empireId) {
        Map<UUID, ShipMission> missions = new HashMap<>();
        for (ShipDesignService.ShipBuildOption option
                : context.colonyContext().shipDesignsByOwner().getOrDefault(empireId, List.of())) {
            missions.put(option.designId(), option.mission() == null ? ShipMission.LINE : option.mission());
        }
        return missions;
    }

    /** Эскортов в строю не больше одного на столько боевых кораблей — реконструкция. */
    private static final int SHIPS_PER_ESCORT = 3;

    /** Штурмовиков в строю не больше одного на столько боевых кораблей — реконструкция. */
    private static final int SHIPS_PER_ASSAULT = 2;

    /** С какой доли ракет в залпе врага ИИ считает его ракетчиком, в процентах. */
    private static final int MISSILE_FOE_PERCENT = 50;

    /**
     * Какая задача нужна флоту сейчас — п. 8, п. 15 (03.10.2026).
     * <p>
     * <b>Штурмовик</b> — когда цель войны ({@link #invasionChance}) прикрыта обороной: пока
     * цела хоть одна платформа, десант не садится ({@code GroundCombatService.landable}), и
     * ломать её выгоднее тяжёлым одиночным выстрелом. <b>Эскорт</b> — когда враг, с которым
     * идёт война, воюет ракетами: его проекты в среднем больше чем наполовину ракетные.
     * Проекты врага ИИ знает так же, как игрок узнаёт их осмотром в бою, — это не разведка
     * сверх меры, а то, с чем он уже сталкивался. Обе задачи — долей строя, а не целиком:
     * штурмовиков не больше половины, эскортов не больше трети, иначе флот перестал бы быть
     * флотом. Во всех остальных случаях — линейный корабль.
     */
    private ShipMission wantedMission(TurnContext context, Galaxy galaxy, PlayerEntity empire,
                                      Map<UUID, ShipMission> missions) {
        int warships = galaxy.owned(empire.getId(), ShipRole.WARSHIP);
        PlanetEntity target = invasionChance(context, galaxy, empire);
        if (target != null
                && !Boolean.TRUE.equals(galaxy.landable(empire.getId(), target))
                && ownedOf(galaxy, empire, missions, ShipMission.ASSAULT) * SHIPS_PER_ASSAULT <= warships) {
            return ShipMission.ASSAULT;
        }
        // Крепость слабейшего врага не по силам десанту (16.10.2026, журнал, пункт 32) — её жгут, пока жителей
        // не станет столько, сколько десант возьмёт: бомбардировщики идут долей строя.
        if (fortress(context, galaxy, empire) != null && warships >= BOMBER_SHARE
                && ownedOf(galaxy, empire, missions, ShipMission.BOMBER) * BOMBER_SHARE <= warships) {
            return ShipMission.BOMBER;
        }
        // Бомбардировщик — пункт 25: война идёт, а взять десантом нечего (invasionChance
        // пуст) — колонии врага остаётся только жечь. Не больше трети строя.
        if (target == null && Boolean.TRUE.equals(atWar(galaxy, empire))
                && ownedOf(galaxy, empire, missions, ShipMission.BOMBER) * 3 <= warships) {
            return ShipMission.BOMBER;
        }
        // Бомбардировщик и РЯДОМ с десантом — долей строя (04.10.2026): прежде он строился,
        // только когда десантом взять нечего, а с тех пор, как ИИ научился вскрывать оборону
        // и брать колонии, цель десанта есть почти всегда — две партии дали один заказ
        // бомбардировщика на 308 боевых и ни одной бомбёжки. Вторая колония врага, открытая
        // и не та, куда идёт десант ({@link #bombTarget}), горит, пока первую берут.
        if (target != null && warships >= BOMBER_SHARE
                && ownedOf(galaxy, empire, missions, ShipMission.BOMBER) * BOMBER_SHARE <= warships
                && bombTarget(context, galaxy, empire, context.systemOf(target)) != null) {
            return ShipMission.BOMBER;
        }
        // Проекты врага — только у знакомых (п. 15): с незнакомым ИИ не встречался ни в бою,
        // ни в переговорах, и чем тот вооружён, знать ему неоткуда.
        List<UUID> acquainted = galaxy.knownRivals(empire.getId());
        boolean missileFoe = galaxy.slots().keySet().stream()
                .filter(other -> !other.equals(empire.getId()))
                .filter(acquainted::contains)
                .filter(other -> galaxy.stanceOf(empire.getId(), other) == DiplomacyStance.WAR)
                // Чем враг воюет, ИИ знает только по УВИДЕННОМУ (п. 15, туман войны): по
                // стволам, которые разглядел в бою или сканерами флота. Прежде он читал все
                // проекты врага, хотя мог ни разу их не встретить.
                .anyMatch(other -> missileFoe(galaxy.observed()
                        .getOrDefault(empire.getId(), Map.of()).getOrDefault(other, Set.of())));
        if (missileFoe && ownedOf(galaxy, empire, missions, ShipMission.ESCORT) * SHIPS_PER_ESCORT <= warships) {
            return ShipMission.ESCORT;
        }
        return ShipMission.LINE;
    }

    /**
     * Воюет ли враг ракетами — по увиденным его стволам (п. 15): ракетных технологий оружия
     * не меньше, чем прочих. Ничего не видели — не знаем, и эскорт строить не с чего.
     */
    private boolean missileFoe(Set<String> observed) {
        int missiles = 0;
        int others = 0;
        for (ShipComponent weapon : shipCatalog.components(ShipComponentSlot.WEAPON)) {
            if (weapon.requiredTechCode() == null || !observed.contains(weapon.requiredTechCode())
                    || weapon.weaponKind() == WeaponKind.BOMB) {
                continue;
            }
            if (weapon.weaponKind() == WeaponKind.MISSILE) {
                missiles++;
            } else {
                others++;
            }
        }
        return missiles > 0 && missiles >= others;
    }

    /** Сколько у империи в строю кораблей проектов этой задачи. */
    private int ownedOf(Galaxy galaxy, PlayerEntity empire, Map<UUID, ShipMission> missions, ShipMission mission) {
        return galaxy.fleets().stream()
                .filter(fleet -> fleet.getOwnerPlayerId().equals(empire.getId()))
                .flatMap(fleet -> galaxy.composition().getOrDefault(fleet.getId(), List.of()).stream())
                .filter(row -> mission == Optional.ofNullable(galaxy.designs().get(row.getDesignId()))
                        .map(ShipDesignEntity::getMission).orElse(null))
                .mapToInt(FleetShipEntity::getShips)
                .sum();
    }

    /** Первый доступный код из списка предпочтений; ничего из списка нет — {@code null}. */
    /**
     * Список развития этой колонии — пункт 9: у новичка он перетасован жребием, то есть здание
     * берётся почти наугад. Жребий — от зерна партии, хода и названия колонии: партия обязана
     * повторяться (этап 0), а название планеты выводится из зерна.
     */
    private List<String> development(TurnContext context, PlanetEntity colony, AiSkill skill) {
        if (skill.getBuild() != AiSkill.BuildChoice.SHUFFLED) {
            return DEVELOPMENT;
        }
        List<String> shuffled = new ArrayList<>(DEVELOPMENT);
        java.util.Collections.shuffle(shuffled, new java.util.Random(
                context.game().getSeed() * 53L + context.turn() * 59L + colony.getName().hashCode()));
        return shuffled;
    }

    /**
     * Следующая постройка дебюта своей расы — пункт 9, только сложный уровень и только родной мир.
     * Дебют меряется ПОРЯДКОМ, а не ходами: первые здания ИИ ставит после сороковых ходов, когда
     * изучено, из чего строить, — и книга действует, пока в ней есть непостроенное. Берётся первое из книги, что колония
     * может построить сейчас (список стройки уже без построенного и без того, что не по карману);
     * остальное книга ждёт: неизученное станет доступным позже, и тогда дойдёт и до него.
     */
    private String fromBook(TurnContext context, PlayerEntity empire, PlanetEntity colony,
                            Map<String, ColonyProjectDto> available, AiSkill skill) {
        if (!Boolean.TRUE.equals(skill.getOpeningBook()) || openingBook == null
                || !Boolean.TRUE.equals(colony.getHomeworld())) {
            return null;
        }
        AiOpeningBook.Opening opening = openingBook.of(empire.getRaceCode());
        if (opening == null || opening.buildings() == null) {
            return null;
        }
        return first(opening.buildings(), available);
    }

    private String first(List<String> preferred, Map<String, ColonyProjectDto> available) {
        return preferred.stream().filter(available::containsKey).findFirst().orElse(null);
    }

    /**
     * За сколько ходов здание вернёт колонии свою цену; {@code null} — не вернёт вовсе.
     * <p>
     * Считается по тем же парам «тип эффекта — количество», какими здание описано в
     * справочнике (п. 10): постоянная прибавка плюс прибавка с каждого работника или
     * учёного, которые на этой колонии УЖЕ есть. В этом весь смысл правила — здание
     * оценивается не вообще, а на той колонии, где его собираются ставить: суперкомпьютер
     * при трёх учёных окупается за девять ходов, а при нуле не окупается никогда.
     * <p>
     * Считаются только выработка и наука: это две величины, которые здание возвращает в той
     * же единице, в какой стоит, — в единицах производства. Деньги (космопорт, биржа) идут
     * процентом к доходу, еда — прибавкой к фермеру, и общего курса с производством у них
     * нет; такие здания остаются в общем списке развития и ждут своей очереди. Содержание в
     * расчёт тоже не идёт: оно платится кредитами, а цена стоит в производстве.
     * <p>
     * Метод СТАТИЧЕСКИЙ и открытый нарочно: это числовое правило, и проверяется оно
     * юнит-тестом без базы и без сервера ({@code AiPaybackTest}).
     */
    public static Integer paybackTurns(Building building, PopulationJobs jobs) {
        return paybackTurns(building, jobs, 0);
    }

    /**
     * Окупаемость с тем, что здание СНИМЕТ на этой колонии, — {@code relief} единиц производства за ход
     * ({@code ColonyService.reliefGain}: уборка грязи, штраф тяжести, налог). Правило одно на ИИ, автострой и
     * советника; статическая формула выше её не видит, потому что колонии не знает.
     */
    public static Integer paybackTurns(Building building, PopulationJobs jobs, Integer relief) {
        if (building == null || building.cost() == null || building.cost() <= 0) {
            return null;
        }
        PopulationJobs at = jobs == null ? PopulationJobs.NONE : jobs;
        int gain = amount(building, BuildingEffectType.PRODUCTION_FLAT)
                + amount(building, BuildingEffectType.RESEARCH_FLAT)
                + amount(building, BuildingEffectType.PRODUCTION_PER_WORKER) * at.workers()
                // С каждого жителя, а не с рабочего (переработчик, 15.10.2026): прежде эта прибавка в окупаемость
                // не входила вовсе, и переработчик не окупался для ИИ никогда.
                + amount(building, BuildingEffectType.PRODUCTION_PER_COLONIST)
                        * (at.farmers() + at.workers() + at.scientists())
                + amount(building, BuildingEffectType.RESEARCH_PER_SCIENTIST) * at.scientists()
                // Мораль — процент к выработке рабочих и учёных (п. 10.1); их выработка здесь
                // берётся базовой, по три единицы: правило статическое и колонии не знает.
                + amount(building, BuildingEffectType.MORALE_PERCENT)
                        * MORALE_BASE_OUTPUT * (at.workers() + at.scientists()) / 100
                // Роботизированный завод даёт по недрам (п. 10), а правило недр не знает:
                // берётся обычная планета — десять единиц.
                + amount(building, BuildingEffectType.ROBOTIC_FACTORY) * ROBOTIC_FACTORY_ESTIMATE
                // Поправка колонии может быть и отрицательной: мораль там считается по настоящей выработке
                // вместо оценки выше, а строю без морали досуг не даёт ничего (ColonyService.reliefGain).
                + (relief == null ? 0 : relief);
        if (gain <= 0) {
            return null;
        }
        return Math.max(1, building.cost() / gain);
    }

    /**
     * Крупнейшая колония империи — п. 10.1: там ИИ отстраивает столицу. Ничья решается
     * названием планеты: партия обязана повторяться до последнего числа.
     */
    private PlanetEntity largestColony(TurnContext context, PlayerEntity empire) {
        return context.colonies().stream()
                .filter(colony -> empire.getId().equals(colony.getOwnerPlayerId()))
                .max(Comparator.comparing(PlanetEntity::getPopulation)
                        .thenComparing(PlanetEntity::getName, Comparator.reverseOrder()))
                .orElse(null);
    }

    /** Производство роботизированного завода на обычной планете — оценка для окупаемости (п. 10). */
    private static final int ROBOTIC_FACTORY_ESTIMATE = 10;

    /** Выработка рабочего и учёного без зданий — база, от которой окупаемость считает мораль. */
    static final int MORALE_BASE_OUTPUT = 3;

    private static Integer amount(Building building, BuildingEffectType type) {
        Integer value = building.effects().get(type);
        return value == null ? 0 : value;
    }

    /**
     * Хозяйственное здание, которое окупится быстрее расселения, — п. 10, п. 15.
     * <p>
     * Из всего, что колония может построить, берётся самое быстроокупаемое, и только если
     * оно укладывается в {@link #PAYBACK_TURNS}. Это и есть сравнение, которого у ИИ не
     * было: прежде порядок задавался неизменным списком, и колония бралась за расселение,
     * даже когда рядом лежал завод, окупающийся за шесть ходов.
     * <p>
     * При равной окупаемости берётся ДЕШЁВОЕ: оно освободит стапель раньше, а колония тем
     * временем вырастет и оценит следующее здание уже по-новому. Ничья решается кодом
     * здания — партия обязана повторяться до последнего числа (этап 0).
     */
    /**
     * Потянет ли империя содержание этого здания — п. 10 (журнал, п. 3.96).
     * <p>
     * Два условия сразу: доход покрывает содержание, и в казне есть запас на
     * {@link #UPKEEP_RESERVE_TURNS} ходов этого содержания. Первое бережёт от медленного
     * сползания в долг, второе — от рывка: доход бывает и сегодняшним, а содержание платится
     * всегда. Бесплатному зданию не мешает ничто.
     */
    private Boolean affordable(TurnContext context, PlayerEntity empire, Building building) {
        Integer upkeep = building.upkeep() == null ? 0 : building.upkeep();
        if (upkeep <= 0) {
            return Boolean.TRUE;
        }
        Integer income = 0;
        for (PlanetEntity colony : context.coloniesOf(empire.getId())) {
            income += colonyService.income(colony, context.colonyContext());
        }
        return income >= upkeep && empire.getCredits() >= upkeep * UPKEEP_RESERVE_TURNS;
    }

    /**
     * Хозяйственное здание, которое окупится быстрее расселения, — п. 10, п. 15.
     * <p>
     * Само правило живёт в {@link AutoBuildRules}: по нему же выбирает колония человека с
     * включённым автостроем (кнопка {@code AUTO BUILD}), и двух ответов на один вопрос в
     * игре быть не должно. Здесь остаётся только то, что знает ИИ: справочник зданий и
     * занятия ЭТОЙ колонии.
     */
    private String worthwhile(TurnContext context, PlanetEntity colony, Map<String, ColonyProjectDto> available,
                              Integer horizon) {
        return AutoBuildRules.worthwhile(buildingCatalog.byCode(), colony.getJobs(),
                available.values(), horizon,
                building -> colonyService.reliefGain(colony, context.colonyContext(), building));
    }

    /**
     * Стоит ли на границе с опасным соседом — п. 15 (журнал, п. 3.94).
     * <p>
     * <b>Чего не было.</b> Оборону запускало единственное условие — объявленная война. Ни
     * чужого флота над колонией, ни сильного соседа под боком ИИ не замечал вовсе: замер
     * живой партии показал за 200 ходов ДВЕ ракетные базы на восемь империй, и те из общего
     * списка развития. Сторона расы, живущая обороной, в таком замере молчит.
     * <p>
     * Опасным сосед считается по двум приметам сразу: он не слабее нас
     * ({@link #THREAT_MIGHT_PERCENT}) и его колония стоит ближе {@link #THREAT_PARSECS}
     * парсеков. Знакомство при этом не требуется — чужая колония под боком видна и без
     * переговоров, — а вот РАЗВЕДКА требуется: о системе, которой империя не видела, она
     * не знает ничего (п. 15).
     * <p>
     * Считается ОДИН РАЗ НА ИМПЕРИЮ, набором систем: колоний у неё десятки, соседских
     * столько же, и перебор «каждая с каждой» на каждую колонию обошёлся бы дороже самой
     * фазы.
     */
    /**
     * Свои системы, над которыми УЖЕ стоит опасный чужой флот, — п. 8, п. 15.
     * <p>
     * Это не «потенциальная угроза», а тревога: гость либо воюет с нами, либо привёз
     * десант. Мимо идущий разведчик соседа, с которым мы в мире, тревогой не считается —
     * иначе колония бросала бы расселение всякий раз, когда над ней кто-то пролетел, и
     * оборона строилась бы вместо игры. Ровно по этой причине ветка тревоги — единственная
     * оборонительная, что стоит ВЫШЕ расселения: враг здесь, и звёзды подождут.
     * <p>
     * Видимость обязательна ({@code sees}): о скрытных кораблях (п. 7) империя не знает и
     * реагировать на них не может — в этом и смысл стороны расы.
     */
    private Set<UUID> alarmSystems(TurnContext context, Galaxy galaxy, PlayerEntity empire) {
        Set<UUID> mine = context.coloniesOf(empire.getId()).stream()
                .map(context::systemOf)
                .collect(Collectors.toSet());
        if (mine.isEmpty()) {
            return Set.of();
        }
        Set<UUID> alarm = new HashSet<>();
        for (FleetEntity fleet : galaxy.fleets()) {
            if (fleet.getOwnerPlayerId().equals(empire.getId())
                    || Boolean.TRUE.equals(fleet.isInFlight())
                    || fleet.getStarSystemId() == null
                    || !mine.contains(fleet.getStarSystemId())
                    || !Boolean.TRUE.equals(galaxy.sees(empire.getId(), fleet))) {
                continue;
            }
            boolean war = galaxy.stanceOf(empire.getId(), fleet.getOwnerPlayerId())
                    == DiplomacyStance.WAR;
            boolean landing = galaxy.count(fleet, ShipRole.TRANSPORT) > 0
                    && !Boolean.TRUE.equals(
                            galaxy.attackForbidden(empire.getId(), fleet.getOwnerPlayerId()));
            if (war || landing) {
                alarm.add(fleet.getStarSystemId());
            }
        }
        return alarm;
    }

    private Set<UUID> borderSystems(TurnContext context, Galaxy galaxy, PlayerEntity empire) {
        Integer mine = galaxy.might().getOrDefault(empire.getId(), 0);
        // Мощь соседа ИИ знает только у знакомых — как игрок видит её в «Инфо» лишь у них
        // (п. 15). Незнакомый сосед границей не считается: о его силе сказать нечего.
        Set<UUID> known = new HashSet<>(galaxy.knownRivals(empire.getId()));
        // Чужие колонии — глазами или памятью (п. 15, туман войны), а не живой картой.
        List<StarSystemEntity> dangerous = galaxy.sightings(empire.getId()).stream()
                .filter(seen -> known.contains(seen.known().ownerId()))
                .filter(seen -> galaxy.might().getOrDefault(seen.known().ownerId(), 0) * 100
                        >= mine * THREAT_MIGHT_PERCENT)
                .map(Sighting::system)
                .distinct()
                .toList();
        // Своя колония у Wardenhold — всегда граница (backlog-promo, пункт 3): двадцать
        // ходов удержания к ней потянутся все соседи, и строить оборону там надо заранее.
        StarSystemEntity warden = wardenhold(context);
        Set<UUID> border = new HashSet<>();
        if (warden != null && warden.getPlanets().stream()
                .anyMatch(planet -> empire.getId().equals(planet.getOwnerPlayerId()))) {
            border.add(warden.getId());
        }
        if (dangerous.isEmpty()) {
            return border;
        }
        long limit = (long) THREAT_PARSECS * THREAT_PARSECS;
        for (PlanetEntity colony : context.coloniesOf(empire.getId())) {
            StarSystemEntity home = galaxy.systemById().get(context.systemOf(colony));
            if (home == null) {
                continue;
            }
            for (StarSystemEntity other : dangerous) {
                if (distanceSquared(home, other) <= limit) {
                    border.add(home.getId());
                    break;
                }
            }
        }
        return border;
    }

    /**
     * Приказы флотам — п. 8.
     * <p>
     * Колониальный корабль уходит к свободной планете, транспорты — к колонии врага, а
     * боевой флот СВЕРХ ГАРНИЗОНА идёт туда же, куда и десант.
     *
     * <p><b>Почему боевой флот теперь ходит.</b> Раньше он не ходил никогда: «в MOO II он и
     * есть оборона системы, а гонять его по галактике без цели незачем». Цена этому вышла
     * такая: за 150 ходов восьми империй — <b>ноль боёв</b> и одна высадка на партию (в иных
     * партиях ни одной). Флоты не встречались, потому что двигались только транспорты, а
     * защищённую цель без прикрытия не берут вовсе — {@link #assault} требует боевых
     * кораблей, которые сидят дома. Механика десанта и корабельного боя для замеров была
     * мертва: прибор балансировки мерил нулём не слабые стороны, а неработающую игру.
     *
     * <p>Гарнизон при этом остаётся: дома всегда стоит по
     * {@link #WARSHIPS_PER_COLONY_IN_PEACE} кораблю на колонию, и в поход уходит только
     * излишек. Пустой дом — это приглашение соседу, и менять одну беду на другую незачем.
     */
    private void orders(TurnContext context, Galaxy galaxy, PlayerEntity empire, Set<UUID> outmatched) {
        Set<UUID> reachable = reachable(context, empire);
        if (reachable.isEmpty()) {
            return;
        }
        // ШТОРМ (23.10.2026, журнал, пункт 45): пока гиперпространство бурлит, прыжок ждёт его конца, и приказ, отданный
        // сейчас, держал бы флот в пути лишние ходы. Новых вылетов ИИ не отдаёт — решает заново, когда шторм стихнет.
        if (galacticEffects.fluxDelay(context.game().getId(), context.turn()) > 0) {
            return;
        }
        // БЕДЫ НА ПОДЛЁТЕ (23.10.2026, журнал, пункт 45): комета и чудище налёта объявляются за несколько ходов, и
        // ответ на них — флот в системе колонии. Прежде ИИ событий не видел вовсе, и угроза, у которой у человека было
        // время на ответ, била ИИ всегда.
        Map<UUID, Integer> perils = perils(context, galaxy, empire);
        Map<UUID, Integer> perilPowers = perils.isEmpty()
                ? Map.of()
                : fleetService.powers(empire, galaxy.standing(empire.getId()), galaxy.composition());

        // Куда идёт война этой империи: та же цель, что выбрана под десант, — прикрытие и
        // транспорты обязаны сходиться в одной системе, иначе прикрытие бесполезно.
        PlanetEntity prize = Boolean.TRUE.equals(atWar(galaxy, empire))
                ? invasionChance(context, galaxy, empire)
                : null;
        // Телепату цель нужна СВОЯ — п. 7. Подчинение не требует ни транспортов, ни
        // десанта: крупный корабль на орбите, и колония меняет хозяина. Но боевой флот
        // ходил только прикрывать высадку, то есть лишь тогда, когда у империи есть
        // транспорты и цель для них, — и телепату идти было некуда. Замер живой партии:
        // НОЛЬ подчинений за 150 ходов у восьми империй, то есть сторона расы «телепаты»
        // мерилась нулём не потому, что слаба, а потому, что игра её не трогала.
        if (prize == null && Boolean.TRUE.equals(telepathic(galaxy, empire))) {
            prize = invasionChance(context, galaxy, empire, Integer.MAX_VALUE);
        }
        // Бомбардировщикам цель нужна тоже СВОЯ — пункт 25. Строятся они ровно тогда, когда
        // десантом взять нечего (wantedMission), то есть когда цели десанта нет, — и без этой
        // ветки стояли дома: за три партии ИИ собрал бомбардировщиков 78 раз и не сбросил
        // ни одной бомбы. Цель — ближайшая досягаемая колония врага, без оглядки на десант.
        if (prize == null && Boolean.TRUE.equals(atWar(galaxy, empire))
                && ownedOf(galaxy, empire, missionsOf(context, empire.getId()), ShipMission.BOMBER) > 0) {
            prize = invasionChance(context, galaxy, empire, Integer.MAX_VALUE);
        }
        UUID front = prize == null ? null : context.systemOf(prize);
        // ПОХОД НА КРЕПОСТЬ (15.10.2026, журнал, пункт 32): защищённая цель берётся не по частям, а
        // собранным флотом с перевесом. След партии покорения показал, почему: излишек уходил к цели
        // по кораблю, гиб на платформах, и к 300-му ходу у империи в 31 колонию было 9 кораблей.
        // Крепость слабейшего врага (16.10.2026): не по силам десанту — поход идёт на неё, чтобы снять оборону для
        // бомбардировщиков; взять её можно будет, когда бомбы убавят жителей.
        PlanetEntity fortress = Boolean.TRUE.equals(atWar(galaxy, empire)) ? fortress(context, galaxy, empire) : null;
        UUID fortressSystem = fortress == null ? null : context.systemOf(fortress);
        Siege siege = siege(context, galaxy, empire, fortressSystem != null ? fortressSystem : front);
        Map<UUID, Integer> ownPowers = siege == null
                ? Map.of()
                : fleetService.powers(empire, galaxy.standing(empire.getId()), galaxy.composition());
        // Бомбардировщики при живой цели десанта идут СВОИМ фронтом (04.10.2026): флоты в
        // системе сливаются, и прежде бомбардировщики летели с прикрытием к цели десанта, где
        // жечь незачем. Уходят они отдельной частью флота, как транспорты, — по флоту за ход.
        Map<UUID, ShipMission> missions = missionsOf(context, empire.getId());
        PlanetEntity bombPrize = fortress != null && ownedOf(galaxy, empire, missions, ShipMission.BOMBER) > 0
                && Boolean.TRUE.equals(galaxy.landable(empire.getId(), fortress))
                ? fortress
                : front != null && ownedOf(galaxy, empire, missions, ShipMission.BOMBER) > 0
                ? bombTarget(context, galaxy, empire, front)
                : null;
        StarSystemEntity bombFront = bombPrize == null ? null : galaxy.systemById().get(context.systemOf(bombPrize));
        boolean bombersSent = false;
        // Излишек боевых кораблей сверх гарнизона: столько и можно увести.
        int spare = galaxy.owned(empire.getId(), ShipRole.WARSHIP)
                - context.coloniesOf(empire.getId()).size() * WARSHIPS_PER_COLONY_IN_PEACE;

        // Ближайшая НЕразведанная система в пределах топлива — цель разведки. Дальность
        // считается по своим опорам и разведанности не требует: лететь в неизвестное
        // можно, на то и разведка, — а вот селиться и воевать вслепую нельзя.
        // Своя колония под чужим флотом — самое важное на этот ход: дом важнее звёзд.
        StarSystemEntity defend = threatened(context, galaxy, empire);
        boolean defenceSent = false;

        // WARDENHOLD — backlog-promo, пункт 3: в партии, где удержание звезды побеждает, ИИ
        // идёт к ней нарочно — бьёт Стража, селится у звезды и сбивает чужое удержание.
        StarSystemEntity warden = wardenhold(context);
        FleetEntity striker = wardenStriker(context, galaxy, empire, reachable);
        StarSystemEntity wardenSettle = wardenSettle(context, galaxy, empire, reachable);
        StarSystemEntity wardenBreak = wardenBreak(context, galaxy, empire, reachable);
        PlanetEntity forge = wardenForge(context, galaxy, empire);
        UUID forgeSystem = forge == null ? null : context.systemOf(forge);

        StarSystemEntity scoutTarget = null;
        // Один поход телепата за ход: подчинение берёт колонию целиком, и гнать за одной
        // добычей весь флот незачем.
        boolean mindControlSent = false;
        // Разведчиков у империи считанное число: пока они в пути, новых не шлют. Без
        // всякой оговорки разведка съедала весь флот — приказ уходил каждый ход, корабли
        // расползались и домой не возвращались.
        //
        // Сперва разведчик был ОДИН, и это оказалось слишком робко: замер показал, что в
        // партии восьми империй знакомы всего ШЕСТЬ ПАР ИЗ ДВАДЦАТИ ВОСЬМИ. Империи не
        // встречались вовсе — а значит, не воевали, не высаживались и не отнимали колоний:
        // наземное мерило балансировки умирало не от миролюбия, а от одиночества.
        // Летящие разведчики считаются ПО ТОМУ ЖЕ СПИСКУ целей, а не по признаку «летит в
        // неразведанное». Пока цель была одна (белое пятно), признаки совпадали; как
        // только целью стал и знакомый сосед, они разошлись — и полёты к соседям
        // перестали считаться разведкой вовсе. ИИ слал корабль КАЖДЫЙ ХОД без счёта, флот
        // расползался, а расселение и знакомства просели вдвое. Список один — и счёт по
        // нему один.
        List<StarSystemEntity> scoutable = unexplored(context, galaxy, empire, reachable);
        Set<UUID> wanted = scoutable.stream()
                .map(StarSystemEntity::getId)
                .collect(Collectors.toSet());
        long scouts = galaxy.fleets().stream()
                .filter(fleet -> fleet.getOwnerPlayerId().equals(empire.getId()))
                .filter(FleetEntity::isInFlight)
                .filter(fleet -> fleet.getTargetSystemId() != null
                        && wanted.contains(fleet.getTargetSystemId()))
                .count();
        boolean scouted = scouts >= SCOUTS_AT_ONCE;
        Set<UUID> heldConquests = heldConquests(context, galaxy, empire);

        for (FleetEntity fleet : galaxy.standing(empire.getId())) {
            StarSystemEntity origin = galaxy.systemById().get(fleet.getStarSystemId());
            if (origin != null && scoutTarget == null) {
                scoutTarget = nearest(origin, scoutable);
            }
            if (origin == null) {
                continue;
            }
            // ОТВЕТ НА БЕДУ (журнал, пункт 45): флот, которому угроза по силам, идёт к колонии под ударом — ближайший
            // первым, одна угроза — один флот. Стоящий там уже флот угрозу и закрыл (perils её не числит).
            if (!perils.isEmpty() && galaxy.count(fleet, ShipRole.WARSHIP) > 0 && !perils.containsKey(origin.getId())) {
                int power = perilPowers.getOrDefault(fleet.getId(), 0);
                StarSystemEntity peril = perils.entrySet().stream()
                        .filter(entry -> power > entry.getValue())
                        .map(entry -> galaxy.systemById().get(entry.getKey()))
                        .filter(java.util.Objects::nonNull)
                        .min(Comparator.comparing(system -> distanceSquared(origin, system)))
                        .orElse(null);
                if (peril != null) {
                    perils.remove(peril.getId());
                    fleetService.dispatch(context.game(), fleet, origin, peril, galaxy.speed(fleet),
                            context.colonyContext().technologiesByOwner().getOrDefault(empire.getId(), Set.of()),
                            interdictorRadius(context, peril, empire.getId()));
                    log.info("ИИ {} шлёт флот {} → {} навстречу беде", empire.getName(), origin.getName(), peril.getName());
                    continue;
                }
            }
            // ОТСТУПЛЕНИЕ (22.10.2026, журнал, пункт 46): флот, которому на встрече не хватило сил напасть, уходит к
            // ближайшей своей колонии — под её оборону. У своей колонии он остаётся: там его прикрывают платформы.
            if (outmatched.contains(fleet.getId())) {
                Set<UUID> own = context.coloniesOf(empire.getId()).stream()
                        .map(context::systemOf)
                        .collect(Collectors.toSet());
                if (!own.contains(origin.getId())) {
                    StarSystemEntity refuge = nearest(origin, own.stream()
                            .map(id -> galaxy.systemById().get(id))
                            .filter(java.util.Objects::nonNull)
                            .toList());
                    if (refuge != null) {
                        fleetService.dispatch(context.game(), fleet, origin, refuge, galaxy.speed(fleet),
                                context.colonyContext().technologiesByOwner().getOrDefault(empire.getId(), Set.of()),
                                interdictorRadius(context, refuge, empire.getId()));
                        log.info("ИИ {} отступил {} → {}: сил на встрече не хватило", empire.getName(),
                                origin.getName(), refuge.getName());
                        continue;
                    }
                }
            }
            StarSystemEntity target = null;
            // Флот кузницы копится у своей звезды и никуда не уходит, пока не станет
            // сильнее Стража: разосланный разведкой и прикрытием, он не собрался бы никогда.
            // Оборона дома — исключение: она важнее любого похода.
            boolean forging = forgeSystem != null && forgeSystem.equals(origin.getId())
                    && fleet != striker && galaxy.count(fleet, ShipRole.WARSHIP) > 0
                    && (defend == null || defenceSent);
            if (forging) {
                continue;
            }
            if (bombFront != null && !bombersSent && !bombFront.getId().equals(origin.getId())) {
                Map<UUID, Integer> bombers = new LinkedHashMap<>();
                for (FleetShipEntity row : galaxy.composition().getOrDefault(fleet.getId(), List.of())) {
                    if (row.getShips() > 0 && missions.get(row.getDesignId()) == ShipMission.BOMBER) {
                        bombers.merge(row.getDesignId(), row.getShips(), Integer::sum);
                    }
                }
                if (!bombers.isEmpty()) {
                    bombersSent = true;
                    if (fleetService.dispatchPart(context.game(), empire, fleet, bombFront, bombers) != null) {
                        log.info("ИИ {} отправил бомбардировщики {} → {}",
                                empire.getName(), origin.getName(), bombFront.getName());
                    }
                    // Состав флота изменился под ногами: прочие приказы ему — следующим ходом.
                    continue;
                }
            }
            // ВЗЯТОЕ ДЕРЖАТ (18.10.2026, журнал, пункт 40): боевой флот в системе свежевзятой колонии остаётся на её
            // орбите, пока у прежнего хозяина рядом флот или транспорты. След партии: половину захватов прежний хозяин
            // отбивал за 2–15 ходов — оборону снимают за ход, жителей мало, а флот захватчика уже ушёл к следующей цели.
            // Оборона дома в другой системе важнее: под тревогой флот уходит туда.
            if (heldConquests.contains(origin.getId()) && galaxy.count(fleet, ShipRole.WARSHIP) > 0
                    && (defend == null || defenceSent || defend.getId().equals(origin.getId()))) {
                continue;
            }
            // ПОХОД ИЗ СМЕШАННОГО ФЛОТА (16.10.2026, журнал, пункт 32): в системе сбора флоты сливаются, и к
            // боевым кораблям прибиваются колонист, застава и транспорты. Ветки гражданских стоят выше похода,
            // и флот считался колониальным: поселенцу лететь было некуда, и весь флот стоял. След партии: сбор
            // силой 516 тысяч при нужных 43 тысячах не выходил двадцать ходов подряд. Боевые уходят своей частью.
            if (siege != null && siege.rally().getId().equals(origin.getId())
                    && galaxy.count(fleet, ShipRole.WARSHIP) > 0
                    && (defend == null || defenceSent)
                    && ownPowers.getOrDefault(fleet.getId(), 0) > siege.needed()) {
                Map<UUID, Integer> warships = new LinkedHashMap<>();
                boolean civilians = false;
                for (FleetShipEntity row : galaxy.composition().getOrDefault(fleet.getId(), List.of())) {
                    if (row.getShips() <= 0) {
                        continue;
                    }
                    if (galaxy.role(row) == ShipRole.WARSHIP) {
                        warships.merge(row.getDesignId(), row.getShips(), Integer::sum);
                    } else {
                        civilians = true;
                    }
                }
                if (civilians && !warships.isEmpty()) {
                    if (fleetService.dispatchPart(context.game(), empire, fleet, siege.front(), warships) != null) {
                        log.info("ИИ {}: поход на крепость {} — сила {} при нужных {}, гражданские остались",
                                empire.getName(), siege.front().getName(), ownPowers.get(fleet.getId()), siege.needed());
                    }
                    continue;
                }
            }
            // ГРАЖДАНСКИЙ БЕЗ ЦЕЛИ НЕ ДЕРЖИТ ФЛОТ (16.10.2026, журнал, пункт 32): флоты в системе сливаются, и
            // колонист, которому селиться некуда, стоял в одном флоте с транспортами и боевыми кораблями. Его ветка
            // шла первой и при пустой цели кончала разговор — весь флот стоял. След партии: четыре транспорта при
            // нужных двух бойцах и снятой обороне не взлетели за пятьдесят ходов. Теперь ветка берёт флот, только
            // когда цель у гражданского есть; нет — флот решают ветки ниже.
            StarSystemEntity settle = galaxy.count(fleet, ShipRole.COLONY) > 0
                    // Свободная планета у Wardenhold — первая цель колониального корабля: это
                    // путь к победе, а прочие планеты подождут.
                    ? (wardenSettle != null
                            ? wardenSettle
                            : nearest(origin, settleTargets(context, galaxy, empire, reachable)))
                    : null;
            StarSystemEntity outpostAt = galaxy.count(fleet, ShipRole.OUTPOST) > 0 && settle == null
                    // Чужое удержание Wardenhold сбивается заставой: любая чужая планета у
                    // звезды обрывает счёт (WardenholdRules). Иначе застава ставится на дальней
                    // окраине: тем и раздвигает пузырь дальности.
                    ? (wardenBreak != null
                        ? wardenBreak
                        : warden != null && Boolean.TRUE.equals(wardenCampaign(context, galaxy, empire))
                                && !reachable.contains(warden.getId())
                        // Пока Wardenhold недосягаем, застава ставится как можно ближе к
                        // нему: звезда стоит в центре галактики, а «дальняя окраина»
                        // растягивала досягаемость куда угодно, только не к центру, — замер
                        // показал её недосягаемой у всех империй сто пятьдесят ходов.
                        ? nearest(warden, outpostTargets(context, galaxy, empire, reachable))
                        : farthest(origin, outpostTargets(context, galaxy, empire, reachable)))
                    : null;
            boolean byTroops = false;
            if (settle != null) {
                target = settle;
            } else if (outpostAt != null) {
                target = outpostAt;
            } else if (galaxy.troops(fleet) > 0) {
                byTroops = true;
                List<StarSystemEntity> landable = warTargets(context, galaxy, empire, reachable, galaxy.troops(fleet));
                // Транспорты идут туда же, куда прикрытие (front), если на ту цель можно сесть:
                // прежде они шли к ближайшей, а флот — к слабейшей, и это бывали разные системы.
                target = landable.stream()
                        .filter(system -> system.getId().equals(front))
                        .findFirst()
                        .orElse(nearest(origin, landable));
                if (target == null) {
                    // Десанта на цель не хватает — транспорты сходятся в кулак. Порознь они
                    // бесполезны: наземный бой считается силами сторон (п. 12), и один
                    // транспорт гибнет, не взяв ничего. Колонии строят их поодиночке, и
                    // без сбора у каждой оставалось по одному — за девять сотен ходов
                    // высадок случилось десять на девяносто пять построенных транспортов.
                    target = staging(context, galaxy, empire, reachable, origin);
                }
            } else if (defend != null && !defenceSent
                    && galaxy.count(fleet, ShipRole.WARSHIP) > 0
                    && !defend.getId().equals(origin.getId())) {
                // ОБОРОНА ДОМА идёт прежде разведки и походов: над колонией стоит чужой
                // боевой флот, и звёзды подождут. Гарнизонная норма здесь не помеха —
                // норма и есть то, что защищает дом, а его как раз и жгут.
                defenceSent = true;
                target = defend;
            } else if (fleet == striker && warden != null) {
                // ПОХОД НА СТРАЖА — backlog-promo, пункт 3: флот, которому Страж по силам,
                // идёт к Wardenhold сам. Гарнизонная норма его не держит: ради этого похода
                // норма и поднята до военной.
                target = warden;
            } else if (siege != null && galaxy.count(fleet, ShipRole.WARSHIP) > 0
                    && siege.rally().getId().equals(origin.getId())) {
                // Флот сбора стоит, пока не станет сильнее защитников с перевесом, и идёт ЦЕЛИКОМ —
                // вместе с гарнизоном своей колонии: ради похода он и собирался. Разведка и прочие
                // походы его не трогают — иначе он не собрался бы никогда (та же грабля, что у кузницы).
                if (ownPowers.getOrDefault(fleet.getId(), 0) > siege.needed()) {
                    target = siege.front();
                    log.info("ИИ {}: поход на крепость {} — сила {} при нужных {}", empire.getName(),
                            siege.front().getName(), ownPowers.get(fleet.getId()), siege.needed());
                }
            } else if (scoutTarget != null && galaxy.count(fleet, ShipRole.WARSHIP) > 0
                    && !scouted) {
                // РАЗВЕДКА — п. 15. Первый же боевой корабль уходит смотреть галактику, и
                // гарнизонная норма ему не помеха: пока империя не видела соседних звёзд,
                // ей нечего ни колонизировать, ни защищать. Так играет и человек — первым
                // делом шлёт корабль к ближайшей незнакомой звезде.
                //
                // Один флот за ход на империю: разведка не должна оголять дом целиком, а
                // звёзды всё равно открываются по одной.
                scouted = true;
                target = scoutTarget;
            } else if (front != null && !mindControlSent
                    && Boolean.TRUE.equals(telepathic(galaxy, empire))
                    && Boolean.TRUE.equals(bigShip(galaxy, fleet))) {
                // ТЕЛЕПАТ ИДЁТ САМ — п. 7. Крейсер на орбите чужой колонии, и она меняет
                // хозяина без единого выстрела: десант телепату не нужен вовсе. Поэтому
                // гарнизонная норма его и не держит — для него этот корабль не прикрытие
                // высадки, а само орудие захвата, как транспорт для прочих.
                //
                // Пока ветки не было, телепаты не подчинили НИ ОДНОЙ колонии: боевой флот
                // уходил только излишком сверх гарнизона, а излишка у молодой империи нет.
                // Сторона расы за три очка не делала ровно ничего — проверено на восьми
                // телепатических империях, ноль подчинений за 150 ходов.
                StarSystemEntity seat = galaxy.systemById().get(front);
                if (seat != null && !seat.getId().equals(origin.getId())) {
                    mindControlSent = true;
                    target = seat;
                }
            } else if ((front != null || siege != null) && galaxy.count(fleet, ShipRole.WARSHIP) > 0
                    && spare > 0) {
                // Боевой флот идёт к цели десанта — прикрывать высадку и драться с тем, кто
                // её стережёт. Уходит только излишек сверх гарнизона. К защищённой цели — не
                // прямо, а в систему сбора похода: там он сольётся с остальными.
                StarSystemEntity war = siege != null ? siege.rally() : galaxy.systemById().get(front);
                // Дошедший до цели флот ДЕРЖИТ ОРБИТУ (16.10.2026, журнал, пункт 32): прежде он, сняв оборону, на
                // следующем ходу уходил обратно к сбору — поход пересчитывался, и флот у цели ничем не отличался от
                // флота дома. Колония тут же выкупала оборону заново, и десанту сесть было некуда.
                boolean atFront = origin.getId().equals(front)
                        || (siege != null && origin.getId().equals(siege.front().getId()));
                if (war != null && !war.getId().equals(origin.getId()) && !atFront) {
                    int warships = galaxy.count(fleet, ShipRole.WARSHIP);
                    if (spare < warships) {
                        // ИЗЛИШЕК — ЧАСТЬЮ ФЛОТА (22.10.2026, решение хозяина проекта: «объявление войны без нападения
                        // лишено смысла»). Флоты в системе сливаются, и весь гарнизон с излишком стоит одним флотом:
                        // прежнее «уходит, только если весь флот — излишек» не пропускало его никогда, и ИИ, объявив
                        // войну, не слал к врагу ни корабля. Теперь уходит ровно излишек, гарнизон остаётся.
                        Map<UUID, Integer> part = warshipsUpTo(galaxy, fleet, spare);
                        if (fleetService.dispatchPart(context.game(), empire, fleet, war, part) != null) {
                            spare -= part.values().stream().mapToInt(Integer::intValue).sum();
                            log.info("ИИ {} отправил излишек флота {} → {}, гарнизон остался",
                                    empire.getName(), origin.getName(), war.getName());
                        }
                        continue;
                    }
                    spare -= warships;
                    target = war;
                }
            }
            if (target == null || target.getId().equals(origin.getId())) {
                continue;
            }
            // Транспорты, стоящие в одном флоте с гарнизоном, уходят ОТДЕЛЬНО: новый транспорт
            // встаёт в стоящий флот системы, и прежде с ним улетал весь гарнизон.
            // Транспорты уходят отдельно и от гражданских: колонисту, оставшемуся без цели, на войне делать нечего.
            if (galaxy.troops(fleet) > 0 && (galaxy.count(fleet, ShipRole.WARSHIP) > 0
                    || (byTroops && (galaxy.count(fleet, ShipRole.COLONY) > 0 || galaxy.count(fleet, ShipRole.OUTPOST) > 0)))) {
                Map<UUID, Integer> transports = new LinkedHashMap<>();
                for (FleetShipEntity row : galaxy.composition().getOrDefault(fleet.getId(), List.of())) {
                    if (galaxy.role(row) == ShipRole.TRANSPORT && row.getShips() > 0) {
                        transports.merge(row.getDesignId(), row.getShips(), Integer::sum);
                    }
                }
                if (!transports.isEmpty()) {
                    // Транспорты могли высадиться этим же ходом — тогда отделять нечего, и
                    // гарнизон остаётся: цель выбиралась ради них, а не ради него.
                    if (fleetService.dispatchPart(context.game(), empire, fleet, target, transports) != null) {
                        log.info("ИИ {} отправил транспорты {} → {}, гарнизон остался",
                                empire.getName(), origin.getName(), target.getName());
                    }
                    continue;
                }
            }
            fleetService.dispatch(context.game(), fleet, origin, target, galaxy.speed(fleet),
                    context.colonyContext().technologiesByOwner().getOrDefault(empire.getId(), Set.of()),
                    interdictorRadius(context, target, empire.getId()));
            log.info("ИИ {} отправил флот {} → {}", empire.getName(), origin.getName(), target.getName());
        }
    }



    /**
     * Своя колония, над которой стоит чужой боевой флот, — п. 8, п. 15.
     * <p>
     * <b>Зачем ИИ оборонительная реакция.</b> До неё империя ИИ не смотрела на чужие флоты
     * ВООБЩЕ: гарнизон стоял по норме на колонию и не двигался, что бы ни происходило над
     * головой. Из-за этого сторона расы «скрытные корабли» не стоила ничего даже после
     * того, как её научили прятаться от планов ИИ, — прятаться было не от чего: ИИ и так
     * не реагировал на видимый флот. Механика, на которую никто не отвечает, неотличима от
     * выключенной.
     * <p>
     * <b>Здесь и работает скрытность.</b> Флот ищется через {@link Galaxy#sees}: скрытную
     * эскадру империя не увидит и подкрепления не пошлёт — чужой десант застанет колонию
     * такой, какой её оставили. Это и есть цена шести очков.
     * <p>
     * Летящие флоты в счёт не идут: в пути их не видит никто, даже сканеры игрока.
     */
    private StarSystemEntity threatened(TurnContext context, Galaxy galaxy, PlayerEntity empire) {
        Set<UUID> mine = context.coloniesOf(empire.getId()).stream()
                .map(context::systemOf)
                .collect(Collectors.toSet());
        if (mine.isEmpty()) {
            return null;
        }
        return galaxy.fleets().stream()
                .filter(fleet -> !fleet.getOwnerPlayerId().equals(empire.getId()))
                .filter(fleet -> !Boolean.TRUE.equals(fleet.isInFlight()))
                .filter(fleet -> fleet.getStarSystemId() != null
                        && mine.contains(fleet.getStarSystemId()))
                .filter(fleet -> galaxy.count(fleet, ShipRole.WARSHIP) > 0
                        || galaxy.count(fleet, ShipRole.TRANSPORT) > 0)
                .filter(fleet -> Boolean.TRUE.equals(galaxy.sees(empire.getId(), fleet)))
                .map(fleet -> galaxy.systemById().get(fleet.getStarSystemId()))
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    /**
     * Куда лететь смотреть — п. 15: белые пятна, то есть системы в пределах топлива, которых
     * империя не знает. Без них не найти ни места под колонию, ни соседа. До появления этого
     * списка ИИ не разведывал вовсе — флоты рассылались только под колонизацию, заставу,
     * десант и прикрытие.
     * <p>
     * <b>Второй цели — «незнакомые соседи» — больше нет</b> (backlog-promo, пункт 5): разведка
     * знакомила с хозяином колонии, но в MOO II контакт возникает только по дальности, и этот
     * путь убран. Всевидящей расе, ради которой цель заводилась, знакомства теперь даёт то же,
     * что и всем, — колонии и заставы рядом с соседом; цену стороны перемерит прибор.
     */
    private List<StarSystemEntity> unexplored(TurnContext context, Galaxy galaxy,
                                              PlayerEntity empire, Set<UUID> reachable) {
        // Wardenhold под Стражем разведкой не берут (backlog-promo, пункт 3): в партии, где
        // её удержание побеждает, звезда — объявленная цель, и что её сторожит, знают все.
        // Без этой оговорки система оставалась «белым пятном» навсегда — разведчик гибнет
        // на подлёте, не успев её открыть, — и ИИ слал туда корабль за кораблём: замер
        // показал десятки погибших поодиночке флотов за двести ходов.
        StarSystemEntity guarded = wardenhold(context);
        UUID skip = guarded != null && galaxy.wardenGuard(empire.getId(), guarded) != null
                ? guarded.getId()
                : null;
        return context.systems().stream()
                .filter(system -> reachable.contains(system.getId()))
                .filter(system -> !system.getId().equals(skip))
                .filter(system -> !Boolean.TRUE.equals(galaxy.knows(empire.getId(), system.getId())))
                .toList();
    }

    /**
     * Радиус чужого варп-перехватчика в системе цели (п. 8) — по постройкам, уже загруженным ходом:
     * та же мера, что у приказа игрока ({@code FleetService.interdictor}).
     */
    private Integer interdictorRadius(TurnContext context, StarSystemEntity target, UUID empireId) {
        int radius = 0;
        for (PlanetEntity planet : target.getPlanets()) {
            if (planet.getOwnerPlayerId() == null || empireId.equals(planet.getOwnerPlayerId())) {
                continue;
            }
            for (Building building : context.colonyContext().buildings(planet)) {
                radius = Math.max(radius, building.amount(com.sddnw.server.domain.enums.BuildingEffectType.WARP_INTERDICTOR));
            }
        }
        return radius;
    }

    /**
     * Системы, до которых империя дотягивается топливом, — п. 8: правило то же, что у игрока.
     * <p>
     * Дополнительные баки — модуль корабля, и ИИ считает досягаемость С НИМИ: свои проекты
     * он не собирает руками, их собирает игра, а она ставит баки в каждый, как только они
     * изучены ({@code ShipDesignService.autoRangePercent}).
     */
    private Set<UUID> reachable(TurnContext context, PlayerEntity empire) {
        Set<String> technologies = context.colonyContext().technologiesByOwner()
                .getOrDefault(empire.getId(), Set.of());
        double range = flightRules.rangeParsecs(technologies,
                shipDesignService.autoRangePercent(technologies));
        double squared = range * range;

        List<StarSystemEntity> bases = context.systems().stream()
                .filter(system -> system.getId().equals(empire.getHomeSystemId())
                        || system.getPlanets().stream()
                        .anyMatch(planet -> empire.getId().equals(planet.getOwnerPlayerId())))
                .toList();
        if (bases.isEmpty()) {
            return Set.of();
        }

        Set<UUID> reachable = new HashSet<>();
        for (StarSystemEntity system : context.systems()) {
            for (StarSystemEntity base : bases) {
                if (distanceSquared(base, system) <= squared) {
                    reachable.add(system.getId());
                    break;
                }
            }
        }
        return reachable;
    }

    /**
     * Особая звезда, если в партии побеждает её удержание, — backlog-promo, пункт 3;
     * {@code null} — условие выключено, и ИИ живёт как прежде.
     */
    private StarSystemEntity wardenhold(TurnContext context) {
        if (!Boolean.TRUE.equals(context.game().getWardenholdVictory())) {
            return null;
        }
        return context.systems().stream()
                .filter(system -> Boolean.TRUE.equals(system.getSpecial()))
                .findFirst()
                .orElse(null);
    }

    /**
     * Идёт ли у империи поход за Wardenhold: звезду сторожит Страж или её держит соперник.
     * Пока идёт — флот копится по военной норме. Дальности здесь не спрашивают нарочно: это
     * проверка на каждую колонию, а флот копится загодя, пока до звезды ещё не дотянулись.
     */
    private Boolean wardenCampaign(TurnContext context, Galaxy galaxy, PlayerEntity empire) {
        StarSystemEntity warden = wardenhold(context);
        if (warden == null) {
            return Boolean.FALSE;
        }
        UUID holder = context.game().getWardenholdHolderPlayerId();
        // Жив ли Страж — по тому, что империя знает (п. 15), а не по правде карты.
        return galaxy.wardenGuard(empire.getId(), warden) != null
                || (holder != null && !holder.equals(empire.getId()));
    }

    /**
     * Крепость слабейшего врага — 16.10.2026, решение хозяина проекта (журнал, пункт 32): самая населённая видимая
     * колония врага с наименьшей мощью, если ни одна его колония не по силам десанту ({@link #TRANSPORTS_AT_ONCE}
     * транспортов). След партии покорения показал, что именно так живёт умирающая империя: столица с казармами и
     * бронеказармами требует бойцов больше, чем влезает в предел транспортов, и целью десанта не становится никогда.
     * Её жгут бомбами, пока жителей не станет по силам. {@code null} — у слабейшего есть что брать десантом, или
     * воевать не с кем.
     */
    private PlanetEntity fortress(TurnContext context, Galaxy galaxy, PlayerEntity empire) {
        Set<UUID> reachable = reachable(context, empire);
        int mostTroops = TRANSPORTS_AT_ONCE * ColonyProject.TRANSPORT_TROOPS;
        List<Sighting> enemies = galaxy.sightings(empire.getId()).stream()
                .filter(seen -> seen.known().population() > 0)
                .filter(seen -> reachable.contains(seen.system().getId()))
                .filter(seen -> galaxy.stanceOf(empire.getId(), seen.known().ownerId()) == DiplomacyStance.WAR)
                .filter(seen -> !Boolean.TRUE.equals(galaxy.attackForbidden(empire.getId(), seen.known().ownerId())))
                .toList();
        // Враг, у чьей колонии свой флот уже стоит или куда летит, — первый (пункт 38): крепость не скачет между врагами.
        Set<UUID> committed = committedSystems(galaxy, empire);
        Set<UUID> engaged = enemies.stream()
                .filter(seen -> committed.contains(seen.system().getId()))
                .map(seen -> seen.known().ownerId())
                .collect(Collectors.toSet());
        UUID weakest = enemies.stream()
                .map(seen -> seen.known().ownerId())
                .distinct()
                .min(Comparator.comparing((UUID owner) -> engaged.contains(owner) ? 0 : 1)
                        .thenComparing(owner -> galaxy.might().getOrDefault(owner, 0))
                        .thenComparing(owner -> galaxy.slots().getOrDefault(owner, 0)))
                .orElse(null);
        if (weakest == null) {
            return null;
        }
        List<Sighting> theirs = enemies.stream().filter(seen -> seen.known().ownerId().equals(weakest)).toList();
        if (theirs.stream().anyMatch(seen -> troopsFor(context, galaxy, empire, seen.planet()) <= mostTroops)) {
            return null;
        }
        return theirs.stream()
                .max(Comparator.comparing((Sighting seen) -> seen.known().population())
                        .thenComparing(seen -> seen.planet().getName()))
                .map(Sighting::planet)
                .orElse(null);
    }

    /**
     * Поход на крепость — 15.10.2026, журнал, пункт 32: {@code null}, если цель войны не прикрыта
     * ничем видимым (тогда флот идёт к ней, как прежде) или собираться негде.
     * <p>
     * Сила защитников — то, что империя ВИДИТ (п. 15): платформы видимых построек обороны, посчитанные
     * своими проектами ({@link EncounterService#estimatedDefencePower}), и чужие боевые флоты, стоящие в
     * системе под её глазами. Флот без глаз не виден — и не считается: так же ошибся бы и человек.
     * Сбор — своя колония, ближайшая к цели (равные — по имени системы: партия обязана повторяться).
     */
    private Siege siege(TurnContext context, Galaxy galaxy, PlayerEntity empire, UUID front) {
        StarSystemEntity target = front == null ? null : galaxy.systemById().get(front);
        if (target == null) {
            return null;
        }
        long defence = 0;
        for (PlanetEntity planet : target.getPlanets().stream()
                .sorted(Comparator.comparing(PlanetEntity::getName))
                .toList()) {
            IntelService.Known known = galaxy.seen(empire.getId(), planet);
            if (known != null && !known.ownerId().equals(empire.getId()) && known.population() > 0
                    && galaxy.stanceOf(empire.getId(), known.ownerId()) == DiplomacyStance.WAR) {
                defence += encounterService.estimatedDefencePower(empire, known.defences());
            }
        }
        Map<UUID, List<FleetEntity>> enemyFleets = new HashMap<>();
        for (FleetEntity fleet : galaxy.fleets()) {
            if (!fleet.getOwnerPlayerId().equals(empire.getId())
                    && !Boolean.TRUE.equals(fleet.isInFlight())
                    && front.equals(fleet.getStarSystemId())
                    && galaxy.count(fleet, ShipRole.WARSHIP) > 0
                    && galaxy.stanceOf(empire.getId(), fleet.getOwnerPlayerId()) == DiplomacyStance.WAR
                    && Boolean.TRUE.equals(galaxy.sees(empire.getId(), fleet))) {
                enemyFleets.computeIfAbsent(fleet.getOwnerPlayerId(), key -> new ArrayList<>()).add(fleet);
            }
        }
        for (PlayerEntity owner : context.players()) {
            List<FleetEntity> theirs = enemyFleets.get(owner.getId());
            if (theirs != null) {
                defence += fleetService.powers(owner, theirs, galaxy.composition()).values().stream()
                        .mapToLong(Integer::longValue).sum();
            }
        }
        if (defence <= 0) {
            return null;
        }
        StarSystemEntity rally = context.coloniesOf(empire.getId()).stream()
                .map(colony -> galaxy.systemById().get(context.systemOf(colony)))
                .filter(java.util.Objects::nonNull)
                .filter(system -> !system.getId().equals(front))
                .distinct()
                .min(Comparator.comparing((StarSystemEntity system) -> distanceSquared(system, target))
                        .thenComparing(StarSystemEntity::getName))
                .orElse(null);
        return rally == null ? null : new Siege(rally, target, defence * SIEGE_STRIKE_PERCENT / 100);
    }

    /**
     * Флот, который идёт на Стража Wardenhold, — backlog-promo, пункт 3; {@code null} —
     * идти некем, Стража уже нет или к звезде уже летит свой флот.
     * <p>
     * Если Страж кому-то по силам, берётся СЛАБЕЙШИЙ из достаточно сильных: остальные
     * остаются дома. Если никому — идёт измор лишним флотом (см. ниже). Сила считается той
     * же мерой, что и бой с чудищем на подлёте ({@code FleetService.power}), и с запасом
     * {@link #WARDEN_STRIKE_PERCENT}.
     */
    private FleetEntity wardenStriker(TurnContext context, Galaxy galaxy, PlayerEntity empire,
                                      Set<UUID> reachable) {
        StarSystemEntity warden = wardenhold(context);
        // Разведки поход не ждёт: в такой партии звезда — объявленная цель, и о Страже
        // знают все. Ждать разведки значило бы ждать вечно — разведчик у Стража гибнет, не
        // открыв системы.
        IntelService.SeenMonster guard = warden == null ? null : galaxy.wardenGuard(empire.getId(), warden);
        if (guard == null) {
            return null;
        }
        if (!reachable.contains(warden.getId())) {
            log.debug("ИИ {}: поход на Стража — Wardenhold вне досягаемости", empire.getName());
            return null;
        }
        boolean underway = galaxy.fleets().stream()
                .anyMatch(fleet -> fleet.getOwnerPlayerId().equals(empire.getId())
                        && Boolean.TRUE.equals(fleet.isInFlight())
                        && warden.getId().equals(fleet.getTargetSystemId()));
        if (underway) {
            return null;
        }
        List<FleetEntity> warfleets = galaxy.standing(empire.getId()).stream()
                .filter(fleet -> galaxy.count(fleet, ShipRole.WARSHIP) > 0)
                .filter(fleet -> !warden.getId().equals(fleet.getStarSystemId()))
                .toList();
        if (warfleets.isEmpty()) {
            log.debug("ИИ {}: поход на Стража — нет стоящих боевых флотов", empire.getName());
            return null;
        }
        // Сила Стража — какой империя его видела (п. 15): прежде ИИ читал её с карты, видя,
        // как слабеет сторож от чужих походов, хотя сам там не бывал.
        long needed = (long) guard.strength() * WARDEN_STRIKE_PERCENT / 100;
        Map<UUID, Integer> powers = fleetService.powers(empire, warfleets, galaxy.composition());
        if (log.isDebugEnabled()) {
            log.debug("ИИ {}: поход на Стража — нужно {}, сильнейший флот {}, всего {}, кораблей {} при излишке {}",
                    empire.getName(), needed,
                    powers.values().stream().max(Integer::compare).orElse(0),
                    powers.values().stream().mapToInt(Integer::intValue).sum(),
                    warfleets.stream().map(fleet -> galaxy.count(fleet, ShipRole.WARSHIP)).toList(),
                    galaxy.owned(empire.getId(), ShipRole.WARSHIP)
                            - context.coloniesOf(empire.getId()).size() * WARSHIPS_PER_COLONY_IN_PEACE);
        }
        FleetEntity strike = warfleets.stream()
                .filter(fleet -> powers.getOrDefault(fleet.getId(), 0) > needed)
                .min(Comparator.comparing((FleetEntity fleet) -> powers.getOrDefault(fleet.getId(), 0)))
                .orElse(null);
        if (strike != null) {
            return strike;
        }
        // ИЗМОР. Удар одним флотом ИИ не по силам: замер показал сильнейший флот в 365 при
        // нужных 2400 к сто пятидесятому ходу. Но проигравший чудищу флот не пропадает даром
        // — сторож слабеет на его силу, и это остаётся (FleetService.monster). Поэтому, пока
        // убить нечем, к звезде уходит ЛИШНИЙ флот — тот, чьи корабли сверх мирной нормы
        // гарнизона: дом не оголяется, а поход копит флот по военной норме
        // (wardenCampaign). Берётся сильнейший из лишних: каждый налёт должен ранить
        // заметно, иначе флот гибнет почти зря.
        int spare = galaxy.owned(empire.getId(), ShipRole.WARSHIP)
                - context.coloniesOf(empire.getId()).size() * WARSHIPS_PER_COLONY_IN_PEACE;
        return warfleets.stream()
                .filter(fleet -> galaxy.count(fleet, ShipRole.WARSHIP) <= spare)
                .max(Comparator.comparing((FleetEntity fleet) -> powers.getOrDefault(fleet.getId(), 0)))
                .orElse(null);
    }

    /**
     * Wardenhold как цель колониального корабля — backlog-promo, пункт 3: Стража нет, у
     * звезды есть свободная планета для своей расы, а чужих планет там нет (их сперва надо
     * убрать — колония рядом с чужой счёта не начнёт). {@code null} — селиться там не время.
     */
    private StarSystemEntity wardenSettle(TurnContext context, Galaxy galaxy, PlayerEntity empire,
                                          Set<UUID> reachable) {
        StarSystemEntity warden = wardenhold(context);
        if (warden == null) {
            return null;
        }
        return settleTargets(context, galaxy, empire, reachable).stream()
                .filter(system -> system.getId().equals(warden.getId()))
                .findFirst()
                .orElse(null);
    }

    /**
     * Wardenhold как цель заставы — backlog-promo, пункт 3: звезду держит СОПЕРНИК, и любая
     * наша планета у неё оборвёт его счёт ({@code WardenholdRules}). Застава — самый дешёвый
     * способ: она стоит сотню, а не флот, и войны не требует. {@code null} — звезду никто
     * чужой не держит, Страж жив или свободных планет нет.
     */
    private StarSystemEntity wardenBreak(TurnContext context, Galaxy galaxy, PlayerEntity empire,
                                         Set<UUID> reachable) {
        StarSystemEntity warden = wardenhold(context);
        UUID holder = context.game().getWardenholdHolderPlayerId();
        if (warden == null || holder == null || holder.equals(empire.getId())
                || galaxy.wardenGuard(empire.getId(), warden) != null
                || !reachable.contains(warden.getId())
                || !Boolean.TRUE.equals(galaxy.knows(empire.getId(), warden.getId()))) {
            return null;
        }
        boolean free = warden.getPlanets().stream()
                .anyMatch(planet -> planet.getOwnerPlayerId() == null);
        return free ? warden : null;
    }

    /**
     * КУЗНИЦА похода на Стража — backlog-promo, пункт 3: своя колония, ближайшая к
     * Wardenhold, которая строит боевые корабли, пока флот у её звезды не станет сильнее
     * Стража с запасом. {@code null} — Стража нет, условие выключено или флот уже готов.
     * <p>
     * <b>Зачем.</b> Замер показал: флот ИИ строится, только когда строить больше нечего, и
     * к сто пятидесятому ходу у империи бывает ОДИН боевой корабль силы 391 при нужных 2400 —
     * ни удар, ни измор с таким флотом невозможны. Корабли кузницы сливаются в один флот у
     * её звезды (флот у игрока один на систему), и его сила растёт в одном месте. Кузница
     * одна на империю: развитие остальных колоний поход не трогает.
     */
    private PlanetEntity wardenForge(TurnContext context, Galaxy galaxy, PlayerEntity empire) {
        StarSystemEntity warden = wardenhold(context);
        IntelService.SeenMonster guard = warden == null ? null : galaxy.wardenGuard(empire.getId(), warden);
        if (guard == null) {
            return null;
        }
        PlanetEntity forge = context.coloniesOf(empire.getId()).stream()
                .filter(colony -> colony.getPopulation() > 0)
                .min(Comparator.comparing((PlanetEntity colony) -> {
                            StarSystemEntity system = galaxy.systemById().get(context.systemOf(colony));
                            return system == null ? Double.MAX_VALUE : distanceSquared(system, warden);
                        })
                        .thenComparing(PlanetEntity::getName))
                .orElse(null);
        if (forge == null) {
            return null;
        }
        UUID system = context.systemOf(forge);
        List<FleetEntity> here = galaxy.standing(empire.getId()).stream()
                .filter(fleet -> system.equals(fleet.getStarSystemId()))
                .toList();
        long needed = (long) guard.strength() * WARDEN_STRIKE_PERCENT / 100;
        int power = fleetService.powers(empire, here, galaxy.composition()).values().stream()
                .mapToInt(Integer::intValue).sum();
        return power > needed ? null : forge;
    }

    /** Этой колонией враг держит Wardenhold — её захват обрывает его счёт к победе. */
    private Boolean heldWardenAgainst(TurnContext context, PlayerEntity empire, PlanetEntity colony) {
        UUID holder = context.game().getWardenholdHolderPlayerId();
        StarSystemEntity warden = wardenhold(context);
        return warden != null && holder != null && !holder.equals(empire.getId())
                && holder.equals(colony.getOwnerPlayerId())
                && warden.getId().equals(context.systemOf(colony));
    }

    /**
     * Системы, где ещё никого нет: туда и уходит корабль-застава — п. 8.
     * <p>
     * Годится любая планета, даже негодная для жизни: застава нужна ради дальности, а не
     * ради жителей. Система, где уже есть чья-то планета, не годится — там и без нас есть
     * от чего мерить топливо, а хозяину это соседство ни к чему.
     */
    private List<StarSystemEntity> outpostTargets(TurnContext context, Galaxy galaxy,
                                                  PlayerEntity empire, Set<UUID> reachable) {
        return context.systems().stream()
                .filter(system -> reachable.contains(system.getId()))
                // Ставить заставу в системе, которой не видел, нельзя: там может не быть
                // ни одной планеты. Человек это узнаёт, слетав, — теперь и ИИ тоже.
                .filter(system -> Boolean.TRUE.equals(galaxy.knows(empire.getId(), system.getId())))
                // Систему под сторожем обходим — п. 11.1: селиться там нельзя, пока
                // чудище живо, и колониальный корабль ушёл бы впустую. ВИДИТ сторожа
                // разведавший систему — или всевидящая раса, которой он виден всюду
                // (п. 7): в этом её преимущество, она обходит чудищ с первого хода, а
                // прочие узнают о них, потеряв корабль.
                .filter(system -> galaxy.monster(empire.getId(), system) == null)
                .filter(system -> system.getPlanets().stream()
                        .allMatch(planet -> planet.getOwnerPlayerId() == null))
                .filter(system -> !system.getPlanets().isEmpty())
                .toList();
    }

    /** Системы со свободной планетой: туда и уходит колониальный корабль — п. 4.1. */
    private List<StarSystemEntity> settleTargets(TurnContext context, Galaxy galaxy,
                                                 PlayerEntity empire, Set<UUID> reachable) {
        // Раса снимается ОДИН РАЗ на империю, а не в фильтре: фильтр проходит по всем
        // системам галактики, и собирать по ней эффекты на каждую значило бы пересобирать
        // их сотню раз за ход.
        RaceEffects race = raceService.effects(empire);
        return context.systems().stream()
                .filter(system -> reachable.contains(system.getId()))
                // Селиться вслепую нельзя — п. 15: пока система не разведана, о её планетах
                // империя не знает ничего, и колониальный корабль ушёл бы наугад.
                .filter(system -> Boolean.TRUE.equals(galaxy.knows(empire.getId(), system.getId())))
                // Систему под сторожем обходим — п. 11.1: селиться там нельзя, пока
                // чудище живо, и колониальный корабль ушёл бы впустую. ВИДИТ сторожа
                // разведавший систему — или всевидящая раса, которой он виден всюду
                // (п. 7): в этом её преимущество, она обходит чудищ с первого хода, а
                // прочие узнают о них, потеряв корабль.
                .filter(system -> galaxy.monster(empire.getId(), system) == null)
                .filter(system -> bestFreePlanet(system, race).isPresent())
                // Чужая система по дороге — не место для колонии: её хозяин и так рядом.
                .filter(system -> system.getPlanets().stream()
                        .noneMatch(planet -> planet.getOwnerPlayerId() != null
                                && !planet.getOwnerPlayerId().equals(empire.getId())))
                .toList();
    }

    /**
     * Куда стягивать десант — п. 12: своя колония, что ближе всех к воюющему соседу.
     * <p>
     * Своя, а не любая: транспорт беззащитен, и ждать пополнения ему стоит там, где стоит
     * своя система, а не в чистом поле. {@code null} — стягиваться некуда или флот уже на
     * месте.
     */
    private StarSystemEntity staging(TurnContext context, Galaxy galaxy, PlayerEntity empire,
                                     Set<UUID> reachable, StarSystemEntity origin) {
        // Только РАЗВЕДАННЫЕ колонии врага (backlog-promo, пункт 8): о колонии, которой ИИ не
        // видел, он знать не может, — прежде сбор десанта тянулся к ней через всю карту.
        List<StarSystemEntity> enemy = context.systems().stream()
                .filter(system -> Boolean.TRUE.equals(galaxy.knows(empire.getId(), system.getId())))
                .filter(system -> system.getPlanets().stream().anyMatch(planet -> {
                    IntelService.Known known = galaxy.seen(empire.getId(), planet);
                    return known != null
                            && !known.ownerId().equals(empire.getId())
                            && known.population() > 0
                            && galaxy.stanceOf(empire.getId(), known.ownerId()) == DiplomacyStance.WAR;
                }))
                .toList();
        if (enemy.isEmpty()) {
            return null;
        }

        StarSystemEntity front = context.systems().stream()
                .filter(system -> reachable.contains(system.getId()))
                .filter(system -> system.getPlanets().stream().anyMatch(planet ->
                        empire.getId().equals(planet.getOwnerPlayerId())
                                && planet.getPopulation() > 0))
                .min(Comparator.comparing(system -> enemy.stream()
                        .mapToDouble(target -> distanceSquared(system, target))
                        .min()
                        .orElse(Double.MAX_VALUE)))
                .orElse(null);
        return front == null || front.getId().equals(origin.getId()) ? null : front;
    }

    /**
     * Системы, где стоит колония врага по силам десанту, — п. 12.
     * <p>
     * Только колонии, на которые МОЖНО сесть сейчас ({@code GroundCombatService.landable}):
     * пока цела оборона, транспорты ждут у своих, а к колонии идёт боевой флот
     * ({@code invasionChance}). Прежде транспорт летел к колонии под щитом или базой, не
     * садился и уходил обратно — и так по кругу, пока его не сбивали. Порядок — по названию
     * звезды: обход карты систем шёл бы по случайному UUID, и при равных расстояниях
     * «ближайшая» цель в двух прогонах одной партии была бы разной.
     */
    private List<StarSystemEntity> warTargets(TurnContext context, Galaxy galaxy, PlayerEntity empire,
                                              Set<UUID> reachable, Integer troops) {
        return galaxy.systemById().values().stream()
                .sorted(Comparator.comparing(StarSystemEntity::getName))
                .filter(system -> reachable.contains(system.getId()))
                // Транспорт летит только туда, где ИИ бывал (backlog-promo, пункт 8): та же
                // оговорка, что у цели войны (invasionChance). Без неё десант уходил к
                // неразведанной колонии врага, словно карта открыта.
                .filter(system -> Boolean.TRUE.equals(galaxy.knows(empire.getId(), system.getId())))
                // Хозяин, население и оборона — глазами или памятью (п. 15, туман войны).
                .filter(system -> system.getPlanets().stream().anyMatch(planet -> {
                    IntelService.Known known = galaxy.seen(empire.getId(), planet);
                    return known != null
                            && !known.ownerId().equals(empire.getId())
                            && known.population() > 0
                            && galaxy.stanceOf(empire.getId(), known.ownerId()) == DiplomacyStance.WAR
                            && !Boolean.TRUE.equals(galaxy.attackForbidden(empire.getId(), known.ownerId()))
                            && troops >= troopsFor(context, galaxy, empire, planet)
                            && Boolean.TRUE.equals(galaxy.landable(empire.getId(), planet));
                }))
                .toList();
    }

    /** Самая дальняя система из списка: застава на окраине раздвигает пузырь дальше всех. */
    private StarSystemEntity farthest(StarSystemEntity origin, List<StarSystemEntity> candidates) {
        return candidates.stream()
                .filter(system -> !system.getId().equals(origin.getId()))
                .max(Comparator.comparing(system -> distanceSquared(origin, system)))
                .orElse(null);
    }

    /** Ближайшая система из списка: лететь дальше, чем нужно, незачем. */
    private StarSystemEntity nearest(StarSystemEntity origin, List<StarSystemEntity> candidates) {
        return candidates.stream()
                .filter(system -> !system.getId().equals(origin.getId()))
                .min(Comparator.comparing(system -> distanceSquared(origin, system)))
                .orElse(null);
    }

    /**
     * Лучшая свободная планета системы — п. 4.1: та, что прокормит больше жителей.
     * Пояса астероидов и газовые гиганты в MOO II колонизировать нельзя.
     * <p>
     * <b>Вместимость считается ДЛЯ СВОЕЙ РАСЫ</b> — п. 7 (журнал, п. 3.102). В самой
     * планете записана вместимость средней расы, а «хорошая планета» у каждой своя:
     * неприхотливым любой мир земной, водным мокрые миры лучше, подземные копают вглубь
     * тем больше, чем крупнее планета. Выбирая по записанному числу, империя таких рас
     * садилась мимо своих лучших миров — и очки, за эти стороны плаченные, пропадали.
     * <p>
     * При равной вместимости берётся первая по имени: название планеты выводится из зерна
     * партии и уникально, а партия обязана повторяться.
     */
    private Optional<PlanetEntity> bestFreePlanet(StarSystemEntity system, RaceEffects race) {
        return system.getPlanets().stream()
                .filter(planet -> planet.getOwnerPlayerId() == null)
                .filter(planet -> planet.getPopulation() <= 0)
                .filter(planet -> Boolean.TRUE.equals(planet.getClimate().getColonizable()))
                .max(Comparator.<PlanetEntity, Integer>comparing(planet -> worthFor(planet, race))
                        .thenComparing(Comparator.comparing(PlanetEntity::getName).reversed()));
    }

    /**
     * Чего планета стоит империи — вместимость плюс находка (п. 4.1).
     * <p>
     * Находка меряется В МЕСТАХ, потому что сравнивать её не с чем: у планеты одно число,
     * и золотая жила должна перевесить пару лишних жителей у соседки. Три — реконструкция
     * и умышленно скромная: пять кредитов за ход это примерно столько же, сколько даст
     * тройка жителей налогом и товарами, а туземцы тремя местами и расплачиваются.
     * <p>
     * <b>Систему это не меняет.</b> Колониальный корабль по-прежнему летит в БЛИЖАЙШУЮ
     * годную ({@code nearest}), а находка решает, какую планету в ней занять. Точка
     * расширения: тянуться за самоцветами в дальний угол — это выбор игрока-человека, и
     * прежде чем учить тому же ИИ, стоит померить, не бросит ли он ближние миры.
     */
    private Integer worthFor(PlanetEntity planet, RaceEffects race) {
        return capacityFor(planet, race) + (planet.getFind() == null ? 0 : FIND_WORTH);
    }

    /** Вместимость планеты для этой расы: записанная плюс расовая прибавка — п. 7. */
    private Integer capacityFor(PlanetEntity planet, RaceEffects race) {
        return planet.getMaxPopulation() + populationCalculator.raceCapacityBonus(
                planet.getPlanetSize(), planet.getClimate(), race);
    }

    /** Воюет ли империя хоть с кем-нибудь: от этого зависит, строить ли флот. */
    private Boolean atWar(Galaxy galaxy, PlayerEntity empire) {
        return galaxy.stance().getOrDefault(empire.getId(), Map.of()).values().stream()
                .anyMatch(relation -> relation.getStance() == DiplomacyStance.WAR);
    }

    private PlayerEntity player(TurnContext context, UUID playerId) {
        return context.players().stream()
                .filter(player -> player.getId().equals(playerId))
                .findFirst()
                .orElse(null);
    }

    /** Квадрат расстояния между системами в парсеках: корень для сравнения не нужен. */
    private double distanceSquared(StarSystemEntity first, StarSystemEntity second) {
        double dx = first.getXParsec() - second.getXParsec();
        double dy = first.getYParsec() - second.getYParsec();
        return dx * dx + dy * dy;
    }
}
