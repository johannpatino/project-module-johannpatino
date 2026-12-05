package io.everyonecodes.deliciousnessness.service;

import io.everyonecodes.deliciousnessness.dto.PlannerWeekDto;
import io.everyonecodes.deliciousnessness.model.*;
import io.everyonecodes.deliciousnessness.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

// The servings of a recipe in one place show as one card.
@SpringBootTest
@ActiveProfiles("test")
class PlannerStackIT {

    @Autowired private RecipeRepository recipes;
    @Autowired private PlannerWeekRepository weeks;
    @Autowired private PlannerService planner;

    @Test
    void servingsStackAndMoveOneAtATime() {
        Long soup = recipe("Soup", 3);
        Long cake = recipe("Cake", 1);
        Long weekId = weeks.save(new PlannerWeek(LocalDate.of(2300, 1, 1).plusWeeks(System.nanoTime() % 100_000))).getId();
        planner.addEntries(List.of(weekId), List.of(soup));
        planner.addEntries(List.of(weekId), List.of(cake));

        PlannerWeekDto week = week(weekId);
        assertEquals(List.of(3, 1), week.unplaced().stream().map(card -> card.count()).toList());

        List<Long> soups = week.unplaced().get(0).ids();
        planner.moveEntry(soups.get(0), weekId, DayOfWeek.MONDAY, PlannerPerson.ELA, 0);
        planner.moveEntry(week.unplaced().get(1).lastId(), weekId, DayOfWeek.MONDAY, PlannerPerson.ELA, 1);
        // Dropped after the cake, but it joins the soup already there.
        planner.moveEntry(soups.get(1), weekId, DayOfWeek.MONDAY, PlannerPerson.ELA, 2);

        week = week(weekId);
        assertEquals(1, week.unplaced().get(0).count());
        var monday = week.days().get(0).ela();
        assertEquals(List.of("Soup", "Cake"), monday.stream().map(card -> card.recipeName()).toList());
        assertEquals(List.of(soups.get(0), soups.get(1)), monday.get(0).ids());
    }

    private Long recipe(String name, int servings) {
        Recipe recipe = new Recipe();
        recipe.setRecipeName(name);
        recipe.setServings(servings);
        recipe.setCookTimeMinutes(5);
        recipe.setInstructions("Cook.");
        return recipes.save(recipe).getId();
    }

    private PlannerWeekDto week(Long id) {
        return planner.findWeeks().stream().filter(week -> week.id().equals(id)).findFirst().orElseThrow();
    }
}
