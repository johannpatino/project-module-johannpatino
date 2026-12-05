package io.everyonecodes.deliciousnessness.service;

import io.everyonecodes.deliciousnessness.dto.RecipeSummaryDto;
import io.everyonecodes.deliciousnessness.model.Recipe;
import io.everyonecodes.deliciousnessness.model.Season;
import io.everyonecodes.deliciousnessness.repository.RecipeRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

// Ticking two seasons shows the recipes of either one.
@SpringBootTest
@ActiveProfiles("test")
class SeasonFilterIT {

    @Autowired private RecipeRepository recipes;
    @Autowired private RecipeService service;

    @Test
    void twoSeasonsShowRecipesFromEither() {
        String tag = "season-" + System.nanoTime();
        save(tag + " a", Season.SUMMER);
        save(tag + " b", Season.FALL);
        save(tag + " c", Season.SUMMER, Season.FALL);
        save(tag + " d", Season.WINTER);

        List<String> found = service.search(tag, null, null, List.of(Season.SUMMER, Season.FALL)).stream()
                .map(RecipeSummaryDto::recipeName).sorted().toList();

        assertEquals(List.of(tag + " a", tag + " b", tag + " c"), found);
    }

    private void save(String name, Season... seasons) {
        Recipe recipe = new Recipe();
        recipe.setRecipeName(name);
        recipe.setServings(1);
        recipe.setCookTimeMinutes(5);
        recipe.setInstructions("Cook.");
        recipe.getSeasons().addAll(List.of(seasons));
        recipes.save(recipe);
    }
}
