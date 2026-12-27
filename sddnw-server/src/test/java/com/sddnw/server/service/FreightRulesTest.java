package com.sddnw.server.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Подвоз еды грузовым флотом — п. 4.1.1.
 * <p>
 * От этих чисел зависит, выживет ли голодающая колония, поэтому они проверены: ошибка
 * здесь стоила бы игроку жителей, и заметить её в игре было бы тяжело.
 */
class FreightRulesTest {

    private final PopulationCalculator calculator = new PopulationCalculator();

    @Test
    @DisplayName("Каждый грузовик увозит одну единицу еды за ход — правило MOO II")
    void capacityPerFreighter() {
        assertEquals(0, calculator.freightCapacity(0));
        assertEquals(1, calculator.freightCapacity(1));
        assertEquals(3, calculator.freightCapacity(3));
    }

    @Test
    @DisplayName("Перевозка жителя занимает пять грузовиков — правило MOO II")
    void freightersPerPopulation() {
        assertEquals(0, calculator.freightersForTransfer(0));
        assertEquals(5, calculator.freightersForTransfer(1));
        assertEquals(35, calculator.freightersForTransfer(7),
                "житель — заказ грузового флота целиком");
    }

    @Test
    @DisplayName("Занятый грузовик стоит полкредита в ход, сумма вниз — правило MOO II")
    void upkeepOfBusyFreighters() {
        assertEquals(0, calculator.freighterUpkeep(0));
        assertEquals(0, calculator.freighterUpkeep(1), "один грузовик — полкредита, вниз до нуля");
        assertEquals(2, calculator.freighterUpkeep(5));
        assertEquals(5, calculator.freighterUpkeep(10));
    }

    @Test
    @DisplayName("Репликаторы: единица еды за два производства, не больше, чем оплатит производство — классика MOO II")
    void replicatorsByClassicRule() {
        assertEquals(4, calculator.replicatedFood(4, 9), "производства хватает на всю нехватку");
        assertEquals(4, calculator.replicatedFood(6, 9), "девять производства оплачивают четыре еды");
        assertEquals(0, calculator.replicatedFood(3, 1), "одной единицы мало даже на одну еду");
        assertEquals(0, calculator.replicatedFood(0, 20), "сытой колонии репликаторы ничего не делают");
        assertEquals(0, calculator.replicatedFood(5, -3), "отрицательного производства репликаторы не дают");
    }

    @Test
    @DisplayName("Без грузовиков подвоза нет")
    void nothingWithoutFleet() {
        assertEquals(List.of(0, 0), calculator.deliverFood(0, List.of(3, 4)));
    }

    @Test
    @DisplayName("Хватает на всех — кормят всех досыта")
    void feedsEveryone() {
        assertEquals(List.of(3, 4), calculator.deliverFood(10, List.of(3, 4)));
    }

    @Test
    @DisplayName("Не хватает — сперва кормят тех, кому не хватает меньше")
    void smallestDeficitsFirst() {
        // Пять единиц на колонии, которым не хватает 5 и 2: младшая спасена целиком,
        // остаток уходит старшей. Так спасённых колоний выходит больше.
        assertEquals(List.of(3, 2), calculator.deliverFood(5, List.of(5, 2)));
    }

    @Test
    @DisplayName("Излишек не выдумывается: больше пула не развезут")
    void neverMoreThanPool() {
        List<Integer> delivered = calculator.deliverFood(4, List.of(10, 10));
        assertEquals(4, delivered.stream().mapToInt(Integer::intValue).sum());
    }

    @Test
    @DisplayName("Сытым колониям подвоз не идёт")
    void wellFedGetNothing() {
        assertEquals(List.of(0, 3), calculator.deliverFood(9, List.of(0, 3)));
    }
}
