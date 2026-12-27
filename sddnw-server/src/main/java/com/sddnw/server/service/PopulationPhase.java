package com.sddnw.server.service;

import com.sddnw.server.domain.entity.PlanetEntity;
import com.sddnw.server.service.stub.TurnPhase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Фаза роста населения в конце хода — п. 4.1.1.
 * <p>
 * Идёт первой, как и в MOO II: там ход начинается с изменения населения, и только потом
 * считается выработка. Поэтому житель, родившийся в этот ход, работает уже в нём.
 * <p>
 * Население считается тысячами: колония прирастает каждый ход, а нового работника
 * получает, накопив целую тысячу. Новый работник встаёт на работу сам — сначала в фермеры,
 * пока колония не кормит себя, потом в рабочие; расстановку игрока это не сбивает.
 * <p>
 * Прирост считается по состоянию колонии на начало хода — по тому, что игрок видел, когда
 * ход заканчивал: и дома в стройке, и центр клонирования, и биосферы уже учтены.
 */
@Service
public class PopulationPhase implements TurnPhase {

    private static final Logger log = LoggerFactory.getLogger(PopulationPhase.class);

    /**
     * Ниже одного жителя колония не опускается: гибель колонии и вывоз жителей игра пока
     * не считает, а без них голодная колония вымирала бы безвозвратно.
     */
    private static final int MIN_POPULATION_K = PlanetEntity.POPULATION_UNIT;

    private final ColonyService colonyService;

    private final GalacticEffects galacticEvents;

    public PopulationPhase(ColonyService colonyService, GalacticEffects galacticEvents) {
        this.colonyService = colonyService;
        this.galacticEvents = galacticEvents;
    }

    @Override
    public Integer order() {
        return 5;
    }

    @Override
    public String name() {
        return "Рост населения";
    }

    @Override
    public void apply(TurnContext context) {
        ColonyService.ColonyContext colonies = context.colonyContext();

        java.util.Map<java.util.UUID, com.sddnw.server.domain.enums.GalacticEvent> lasting = new java.util.HashMap<>();
        for (var effect : galacticEvents.active(context)) {
            if (effect.getPlanetId() != null && (effect.getKind() == com.sddnw.server.domain.enums.GalacticEvent.PLAGUE
                    || effect.getKind() == com.sddnw.server.domain.enums.GalacticEvent.POPULATION_BOOM)) {
                lasting.put(effect.getPlanetId(), effect.getKind());
            }
        }
        for (PlanetEntity planet : context.colonies()) {
            Integer before = planet.getPopulation();
            Integer growthK = colonyService.growthK(planet, colonies);
            // Демографический бум удваивает рост, чума его останавливает (п. 11.1, события MOO II, 22.10.2026).
            var event = lasting.get(planet.getId());
            if (event == com.sddnw.server.domain.enums.GalacticEvent.POPULATION_BOOM && growthK > 0) {
                growthK = growthK * 2;
            } else if (event == com.sddnw.server.domain.enums.GalacticEvent.PLAGUE) {
                growthK = Math.min(growthK, 0);
            }
            if (growthK == 0) {
                continue;
            }

            // ПОТОЛОК СЧИТАЕТСЯ С РАСОЙ — п. 7. Прирост его уже так и считает
            // (ColonyService.growthK), а обрезка стояла по потолку БЕЗ расы, и расовая
            // прибавка к вместимости обнулялась целиком: неприхотливые, водные и подземные
            // не получали от своей стороны ровно ничего. Хуже того, сторона выходила
            // ВРЕДНОЙ — империя ИИ считает свободное место с расой, видела его вечно и
            // держала такие колонии на бесконечной стройке домов. Замер круга 7:
            // неприхотливые −13,1 очка при цене 12, подземные −9,9 при цене 3.
            Integer capacity = colonyService.maxPopulation(
                    planet, colonies.effects(planet), colonies.race(planet));
            planet.setPopulationK(clamp(planet.getPopulationK() + growthK, capacity));
            // Занятия расставлены игроком, поэтому не пересобираются, а подправляются под
            // новое население: этим и занимается ColonyService.jobs.
            planet.setJobs(colonyService.jobs(planet));

            // Изменившимся колонию помечаем всегда: тысячи растут каждый ход, даже когда
            // целый житель ещё не набрался, и клиенту это видно в приросте.
            context.report().changed(planet.getOwnerPlayerId(), context.systemOf(planet), planet.getId());
            /*
              Убыль отмечаем словом и ПРИЧИНОЙ (п. 6, 21.12.2026, жалоба с хостинга): в итогах
              хода минус прироста выглядел необъяснимым — на экране колонии после хода прирост
              уже положительный, потому что счёт голода (грузовики под рейсом, блокада) был верен
              только на миг расчёта. Минус в приросте даёт один лишь голод — штраф за каждую
              недостающую единицу еды, — и его размер сейчас называют самой строкой: игрок
              видит причину там же, где видит убыток.
            */
            if (!before.equals(planet.getPopulation())) {
                if (growthK < 0) {
                    context.report().add(planet.getOwnerPlayerId(), "POPULATION",
                            new MessageKey("turn.population.changedLosing",
                                    planet.getName(), before, planet.getPopulation(),
                                    colonyService.foodLack(planet, colonies)),
                            context.systemOf(planet), planet.getId());
                } else {
                    context.report().add(planet.getOwnerPlayerId(), "POPULATION",
                            new MessageKey("turn.population.changed",
                                    planet.getName(), before, planet.getPopulation()),
                            context.systemOf(planet), planet.getId());
                }
                log.debug("Колония {}: жителей {} → {}", planet.getName(), before, planet.getPopulation());
            } else if (growthK < 0) {
                /*
                  Прирост отрицательный, но целого жителя колония ещё не потеряла: убыль
                  копится тысячами. Сказать об этом нужно сейчас, а не через несколько
                  ходов, когда житель пропадёт, — голод лечится до потерь, а не после.
                */
                context.report().add(planet.getOwnerPlayerId(), "POPULATION",
                        new MessageKey("turn.population.losing",
                                planet.getName(), growthK, colonyService.foodLack(planet, colonies)),
                        context.systemOf(planet), planet.getId());
            }
        }
        autoJobs(context);
    }

    /**
     * «Жители сами» — field-backlog, пункт 91: после роста колонии с этим признаком переставляют
     * жителей по правилу ({@link ColonyService#applyAutoJobs}). Каждый ход, а не только при росте:
     * еду меняют и постройки, и мораль, и смена хозяина подданных.
     */
    private void autoJobs(TurnContext context) {
        for (PlanetEntity planet : context.colonies()) {
            if (Boolean.TRUE.equals(planet.getAutoJobs()) && planet.getPopulation() > 0) {
                colonyService.applyAutoJobs(planet, context.colonyContext());
            }
        }
    }

    /** Больше вместимости колония не растёт, ниже одного жителя не падает. */
    private Integer clamp(Integer populationK, Integer maxPopulation) {
        int capacityK = maxPopulation * PlanetEntity.POPULATION_UNIT;
        return Math.max(MIN_POPULATION_K, Math.min(populationK, capacityK));
    }
}
