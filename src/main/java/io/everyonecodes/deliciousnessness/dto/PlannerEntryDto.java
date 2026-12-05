package io.everyonecodes.deliciousnessness.dto;

import java.util.List;

// One card on the planner: all the servings of one recipe in one place. ids = one planner entry per serving.
public record PlannerEntryDto(List<Long> ids, Long recipeId, String recipeName, String imageUrl) {

    public int count() {
        return ids.size();
    }

    // The serving that × removes and a drag takes first.
    public Long lastId() {
        return ids.get(ids.size() - 1);
    }
}
