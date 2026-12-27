package com.sddnw.server.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sddnw.server.config.GameProperties;
import com.sddnw.server.dto.ResearchCategoryDto;
import com.sddnw.server.dto.ResearchLevelDto;
import com.sddnw.server.dto.ResearchOptionDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Дерево технологий картой «код — место» — п. 15.
 * <p>
 * Карта заведена ради обмена технологиями у ИИ: он перебирает за разговор десятки кодов, и
 * поиск проходом по дереву на каждый код стоил тысяч проходов за ход. Но у карты есть
 * опасность, которой не было у прохода: <b>повторяющийся код молча теряется</b> — проход
 * возвращал первое совпадение, а карта оставляет последнее. Поэтому здесь проверяется не
 * «карта работает», а ровно то, что могло бы разъехаться: число записей и совпадение
 * ответов карты с ответами {@link ResearchCatalog#place}.
 */
class ResearchCatalogPlacesTest {

    private static GameProperties properties() {
        return new GameProperties(8, 4, 1.5, "star-names.txt",
                "../resources/Technologies/tech.json",
                "../resources/Buildings/buildings.json",
                "../resources/Races/race-traits.json",
                "../resources/Ships/ship-components.json",
                "../resources/Leaders/leaders.json");
    }

    private final ResearchCatalog catalog = new ResearchCatalog(properties(), new ObjectMapper());

    @Test
    @DisplayName("В карте столько записей, сколько технологий в дереве: кодов-двойников нет")
    void everyTechnologyHasItsOwnCode() {
        long technologies = catalog.tree().categories().stream()
                .flatMap(category -> category.levels().stream())
                .flatMap(level -> level.options().stream())
                .count();
        assertThat(catalog.places()).hasSize((int) technologies);
    }

    @Test
    @DisplayName("Карта отвечает то же, что поиск по одному коду, — и место, и цену уровня")
    void mapAgreesWithSingleLookup() {
        Map<String, ResearchCatalog.TechnologyPlace> places = catalog.places();
        for (ResearchCategoryDto category : catalog.tree().categories()) {
            for (ResearchLevelDto level : category.levels()) {
                for (ResearchOptionDto option : level.options()) {
                    ResearchCatalog.TechnologyPlace place = places.get(option.code());
                    assertThat(place)
                            .as("технология %s есть в карте", option.code())
                            .isNotNull();
                    assertThat(place).isEqualTo(catalog.place(option.code()));
                    assertThat(place.categoryCode()).isEqualTo(category.code());
                    assertThat(place.levelOrder()).isEqualTo(level.order());
                    assertThat(place.levelCost()).isEqualTo(level.cost());
                }
            }
        }
    }

    @Test
    @DisplayName("Завод и лаборатория лежат на уровнях с выбором — на этом стоит цена неизобретательности")
    void economyTechnologiesShareTheirLevelWithOthers() {
        for (String code : new String[]{"automated-factory", "research-laboratory"}) {
            ResearchCatalog.TechnologyPlace place = catalog.place(code);
            long neighbours = catalog.tree().categories().stream()
                    .filter(category -> category.code().equals(place.categoryCode()))
                    .flatMap(category -> category.levels().stream())
                    .filter(level -> level.order().equals(place.levelOrder()))
                    .flatMap(level -> level.options().stream())
                    .count();
            assertThat(neighbours)
                    .as("уровень технологии %s даёт выбор, и неизобретательная раса бросает"
                            + " на нём жребий", code)
                    .isGreaterThan(1);
        }
    }

    @Test
    @DisplayName("Апгрейды «Развитого правления» помечены строями, и строй каждый — настоящий")
    void governmentUpgradesNameRealGovernments() {
        // Строй, который апгрейд заменяет, — мерило «свой—чужой» (27.12.2026): чужие
        // апгрейды не показываются и не изучаются. Ссылка в дереве обязана звать
        // настоящую особенность конструктора — иначе уровень остался бы без своего
        // апгрейда у кого-нибудь молча.
        Map<String, String> expected = Map.of(
                "confederation", "gov-feudal",
                "imperium", "gov-dictatorship",
                "federation", "gov-democracy",
                "galactic-unification", "gov-unification");
        for (ResearchOptionDto option : catalog.level("sociology", 5).options()) {
            if (expected.containsKey(option.code())) {
                assertThat(option.replaces())
                        .as("апгрейд %s заменяет свой строй", option.code())
                        .isEqualTo(expected.get(option.code()));
            } else {
                assertThat(option.replaces())
                        .as("технология %s — не апгрейд строя", option.code())
                        .isNull();
            }
        }
    }

    @Test
    @DisplayName("Лестница накопления в дереве сходится: вся сразу — 230%, потолок режет до 200%")
    void storageLadderOfTheTree() {
        // Базовые 30% и прибавки технологий: Improved Storage 20, Military Storage 10,
        // Improved Marketplaces 20, Ultimate Storage Logistics 50, Galactic Logistics 100.
        int bonus = catalog.effectsOf(java.util.List.of(
                "improved-storage", "military-storage", "improved-marketplaces",
                "ultimate-storage-logistics", "galactic-logistics"))
                .amount(com.sddnw.server.domain.enums.BuildingEffectType.STORAGE_KEEP_PERCENT);
        assertThat(bonus).isEqualTo(200);
        assertThat(com.sddnw.server.service.ProductionSwitchRules
                .keepPercent("STORAGE", "automated-factory", bonus, false))
                .isEqualTo(200);
        assertThat(com.sddnw.server.service.ProductionSwitchRules.storageSatisfied(bonus)).isTrue();
    }
}
