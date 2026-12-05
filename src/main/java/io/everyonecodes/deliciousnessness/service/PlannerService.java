package io.everyonecodes.deliciousnessness.service;

import io.everyonecodes.deliciousnessness.dto.PastRecipeDto;
import io.everyonecodes.deliciousnessness.dto.PlannerDayDto;
import io.everyonecodes.deliciousnessness.dto.PlannerEntryDto;
import io.everyonecodes.deliciousnessness.dto.PlannerRecipeDto;
import io.everyonecodes.deliciousnessness.dto.PlannerWeekDto;
import io.everyonecodes.deliciousnessness.model.Nutrient;
import io.everyonecodes.deliciousnessness.model.PlannerEntry;
import io.everyonecodes.deliciousnessness.model.PlannerExtra;
import io.everyonecodes.deliciousnessness.model.PlannerPerson;
import io.everyonecodes.deliciousnessness.model.PlannerWeek;
import io.everyonecodes.deliciousnessness.model.Recipe;
import io.everyonecodes.deliciousnessness.repository.IngredientRepository;
import io.everyonecodes.deliciousnessness.repository.PlannerEntryRepository;
import io.everyonecodes.deliciousnessness.repository.PlannerExtraRepository;
import io.everyonecodes.deliciousnessness.repository.PlannerWeekRepository;
import io.everyonecodes.deliciousnessness.repository.RecipeRepository;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class PlannerService {

    // A column's order: the position the cook gave each card, then the order the cards were added in.
    private static final Comparator<PlannerEntry> BY_POSITION = Comparator
            .comparing(PlannerEntry::getSortOrder, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(PlannerEntry::getId);

    private final PlannerEntryRepository plannerEntryRepository;
    private final PlannerWeekRepository plannerWeekRepository;
    private final RecipeRepository recipeRepository;
    private final PlannerExtraRepository plannerExtraRepository;
    private final IngredientRepository ingredientRepository;

    public PlannerService(PlannerEntryRepository plannerEntryRepository,
                          PlannerWeekRepository plannerWeekRepository,
                          RecipeRepository recipeRepository,
                          PlannerExtraRepository plannerExtraRepository,
                          IngredientRepository ingredientRepository) {
        this.plannerExtraRepository = plannerExtraRepository;
        this.ingredientRepository = ingredientRepository;
        this.plannerEntryRepository = plannerEntryRepository;
        this.plannerWeekRepository = plannerWeekRepository;
        this.recipeRepository = recipeRepository;
    }

    // Saves something a person ate on a day besides the planned dishes. kind is "dish" (recipeId + amount =
    // servings), "ingredient" (ingredientId + amount + unit) or "snack" (name + nutrients as eaten).
    // Returns the week id. Anything missing or out of range is a 400, so nothing half-filled is saved.
    @Transactional
    public Long addExtra(Long weekId, DayOfWeek day, PlannerPerson person, String kind, Long recipeId,
                         Long ingredientId, Double amount, String unit, String name, Map<Nutrient, Double> nutrients) {
        PlannerWeek week = plannerWeekRepository.findById(weekId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Week not found"));
        if (day == null || person == null) throw badExtra();
        PlannerExtra extra = new PlannerExtra(week, day, person);
        switch (kind == null ? "" : kind) {
            case "dish" -> {
                if (!isAmount(amount)) throw badExtra();
                extra.setRecipe(recipeRepository.findById(recipeId == null ? -1 : recipeId).orElseThrow(PlannerService::badExtra));
                extra.setAmount(amount);
            }
            case "ingredient" -> {
                if (!isAmount(amount)) throw badExtra();
                extra.setIngredient(ingredientRepository.findById(ingredientId == null ? -1 : ingredientId)
                        .orElseThrow(PlannerService::badExtra));
                extra.setAmount(amount);
                extra.setUnit(Units.normalize(unit));
            }
            case "snack" -> {
                String clean = name == null ? "" : name.strip();
                if (clean.isEmpty() || clean.length() > 128) throw badExtra();
                extra.setName(clean);
                nutrients.forEach((nutrient, value) -> {
                    if (value == null || value < 0 || !Double.isFinite(value)) throw badExtra();
                });
                extra.getNutrients().putAll(nutrients);
            }
            default -> throw badExtra();
        }
        plannerExtraRepository.save(extra);
        return weekId;
    }

    // Removes an extra. Returns its week and day, so the day's nutrition can be shown again.
    @Transactional
    public Optional<Map.Entry<Long, DayOfWeek>> removeExtra(Long extraId) {
        return plannerExtraRepository.findById(extraId).map(extra -> {
            plannerExtraRepository.delete(extra);
            return Map.entry(extra.getWeek().getId(), extra.getDayOfWeek());
        });
    }

    private static boolean isAmount(Double amount) {
        return amount != null && amount > 0 && amount <= 10_000;
    }

    private static ResponseStatusException badExtra() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Fill in who ate it, what it was and how much");
    }

    // The Monday of the current week. Weeks that start before this are past.
    public static LocalDate currentWeekStart() {
        return LocalDate.now().with(DayOfWeek.MONDAY);
    }

    // A recipe gets one card per serving, and at least one.
    public static int servingsOf(Recipe recipe) {
        Integer servings = recipe.getServings();
        return servings == null || servings < 1 ? 1 : servings;
    }

    // Upcoming weeks (this week and later), oldest first.
    @Transactional(readOnly = true)
    public List<PlannerWeekDto> findWeeks() {
        return plannerWeekRepository.findAllByStartDateGreaterThanEqualOrderByStartDateAsc(currentWeekStart()).stream()
                .map(this::weekDto)
                .toList();
    }

    // Upcoming weeks without their cards, for the week picker in the popups.
    @Transactional(readOnly = true)
    public List<PlannerWeekDto> findWeekOptions() {
        return plannerWeekRepository.findAllByStartDateGreaterThanEqualOrderByStartDateAsc(currentWeekStart()).stream()
                .map(week -> new PlannerWeekDto(week.getId(), week.getStartDate(), List.of(), List.of()))
                .toList();
    }

    // Past weeks, newest first.
    @Transactional(readOnly = true)
    public List<PlannerWeekDto> findPastWeeks() {
        return plannerWeekRepository.findAllByStartDateBeforeOrderByStartDateDesc(currentWeekStart()).stream()
                .map(this::weekDto)
                .toList();
    }

    // Every recipe placed on a day in a past week, with the most recent date it was on.
    @Transactional(readOnly = true)
    public List<PastRecipeDto> findLastPlanned() {
        Map<Long, PastRecipeDto> lastByRecipe = new HashMap<>();
        for (PlannerEntry card : plannerEntryRepository.findAllByWeekStartDateBefore(currentWeekStart())) {
            if (card.getDayOfWeek() == null) continue; // never placed on a day
            LocalDate date = card.getWeek().getStartDate().plusDays(card.getDayOfWeek().ordinal());
            Recipe recipe = card.getRecipe();
            lastByRecipe.merge(recipe.getId(),
                    new PastRecipeDto(recipe.getId(), recipe.getRecipeName(), date),
                    (current, candidate) -> candidate.lastPlanned().isAfter(current.lastPlanned()) ? candidate : current);
        }
        return lastByRecipe.values().stream()
                .sorted(Comparator.comparing(PastRecipeDto::lastPlanned).reversed()
                        .thenComparing(PastRecipeDto::recipeName))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PlannerRecipeDto> findRecipeOptions() {
        return recipeRepository.findAll(Sort.by("recipeName")).stream()
                .map(recipe -> new PlannerRecipeDto(
                        recipe.getId(),
                        recipe.getRecipeName(),
                        recipe.getImageUrl(),
                        recipe.getCategories().stream().map(category -> category.getId()).toList(),
                        List.copyOf(recipe.getSeasons())))
                .toList();
    }

    // Adds one unplaced card per serving of each recipe, to each upcoming week.
    @Transactional
    public void addEntries(Collection<Long> weekIds, Collection<Long> recipeIds) {
        if (weekIds == null || recipeIds == null) return;
        List<PlannerWeek> weeks = plannerWeekRepository.findAllById(weekIds).stream()
                .filter(PlannerService::isUpcoming)
                .toList();
        List<Recipe> recipes = recipeRepository.findAllById(recipeIds);
        for (PlannerWeek week : weeks) {
            for (Recipe recipe : recipes) {
                for (int serving = 0; serving < servingsOf(recipe); serving++) {
                    plannerEntryRepository.save(new PlannerEntry(week, null, null, recipe));
                }
            }
        }
    }

    // Drag and drop. Puts a card on a day in one person's column at the position it was dropped
    // (the end when there is no position), or among the unplaced cards when day and person are empty.
    // weekId moves the card to another upcoming week. Only upcoming weeks can change.
    @Transactional
    public void moveEntry(Long entryId, Long weekId, DayOfWeek day, PlannerPerson person, Integer position) {
        if (day != null && person == null) return;
        PlannerWeek targetWeek = weekId == null
                ? null
                : plannerWeekRepository.findById(weekId).filter(PlannerService::isUpcoming).orElse(null);
        if (weekId != null && targetWeek == null) return;
        plannerEntryRepository.findById(entryId)
                .filter(card -> card.getWeek() != null && isUpcoming(card.getWeek()))
                .ifPresent(card -> {
                    PlannerWeek fromWeek = card.getWeek();
                    DayOfWeek fromDay = card.getDayOfWeek();
                    PlannerPerson fromPerson = card.getPerson();

                    if (targetWeek != null) card.setWeek(targetWeek);
                    card.setDayOfWeek(day);
                    card.setPerson(day == null ? null : person);

                    boolean sameColumn = fromWeek.getId().equals(card.getWeek().getId())
                            && fromDay == day && fromPerson == card.getPerson();
                    if (day != null) placeInColumn(card, position);
                    if (fromDay != null && !sameColumn) renumber(columnOf(fromWeek, fromDay, fromPerson));
                });
    }

    // Puts the card into its column at the position given, then numbers the whole column top to bottom.
    // A serving of a recipe already in the column joins that stack, wherever it was dropped.
    private void placeInColumn(PlannerEntry card, Integer position) {
        List<PlannerEntry> column = columnOf(card.getWeek(), card.getDayOfWeek(), card.getPerson()).stream()
                .filter(other -> !other.getId().equals(card.getId()))
                .collect(Collectors.toCollection(ArrayList::new));
        int index = position == null ? column.size() : Math.max(0, Math.min(position, column.size()));
        for (int i = 0; i < column.size(); i++) {
            if (column.get(i).getRecipe().getId().equals(card.getRecipe().getId())) index = i + 1;
        }
        column.add(index, card);
        renumber(column);
    }

    private List<PlannerEntry> columnOf(PlannerWeek week, DayOfWeek day, PlannerPerson person) {
        return stacks(plannerEntryRepository.findAllByWeekIdOrderByIdAsc(week.getId()).stream()
                .filter(card -> card.getDayOfWeek() == day && card.getPerson() == person)
                .sorted(BY_POSITION)
                .toList())
                .stream()
                .flatMap(List::stream)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    // The servings of each recipe together, in the order the recipes first appear.
    private static Collection<List<PlannerEntry>> stacks(List<PlannerEntry> cards) {
        return cards.stream()
                .collect(Collectors.groupingBy(card -> card.getRecipe().getId(), LinkedHashMap::new, Collectors.toList()))
                .values();
    }

    private static void renumber(List<PlannerEntry> column) {
        for (int i = 0; i < column.size(); i++) {
            column.get(i).setSortOrder(i);
        }
    }

    // ifPresent, so a double-click on × doesn't error on the second press. Past cards stay.
    @Transactional
    public void removeEntry(Long entryId) {
        plannerEntryRepository.findById(entryId)
                .filter(card -> card.getWeek() != null && isUpcoming(card.getWeek()))
                .ifPresent(plannerEntryRepository::delete);
    }

    @Transactional
    public void clearWeek(Long weekId) {
        plannerWeekRepository.findById(weekId)
                .filter(PlannerService::isUpcoming)
                .ifPresent(week -> plannerEntryRepository.deleteByWeekId(weekId));
    }

    // The new week starts seven days after the latest one, but never in the past.
    @Transactional
    public void addWeek() {
        LocalDate fromLatest = plannerWeekRepository.findFirstByOrderByStartDateDesc()
                .map(latest -> latest.getStartDate().plusWeeks(1))
                .orElse(currentWeekStart());
        LocalDate start = fromLatest.isBefore(currentWeekStart()) ? currentWeekStart() : fromLatest;
        plannerWeekRepository.save(new PlannerWeek(start));
    }

    // Keeps at least one upcoming week. Past weeks can't be removed.
    @Transactional
    public void removeWeek(Long weekId) {
        if (plannerWeekRepository.findAllByStartDateGreaterThanEqualOrderByStartDateAsc(currentWeekStart()).size() <= 1) {
            return;
        }
        plannerWeekRepository.findById(weekId)
                .filter(PlannerService::isUpcoming)
                .ifPresent(plannerWeekRepository::delete);
    }

    // At startup: make sure there is an upcoming week, move cards from before weeks existed into
    // the first week, and turn cards from before the two columns into unplaced cards.
    @Transactional
    public void ensureDefaultWeek() {
        boolean noUpcomingWeek = plannerWeekRepository
                .findAllByStartDateGreaterThanEqualOrderByStartDateAsc(currentWeekStart()).isEmpty();
        if (noUpcomingWeek) {
            plannerWeekRepository.save(new PlannerWeek(currentWeekStart()));
        }
        PlannerWeek first = plannerWeekRepository.findFirstByOrderByStartDateAsc().orElseThrow();
        for (PlannerEntry card : plannerEntryRepository.findAllByWeekIsNull()) {
            card.setWeek(first);
        }
        // Before the two columns, one entry meant one whole recipe on a day. Make it unplaced, plus
        // one more card per extra serving, so the week keeps the same amount of food.
        for (PlannerEntry old : plannerEntryRepository.findAllByDayOfWeekIsNotNullAndPersonIsNull()) {
            old.setDayOfWeek(null);
            for (int serving = 1; serving < servingsOf(old.getRecipe()); serving++) {
                plannerEntryRepository.save(new PlannerEntry(old.getWeek(), null, null, old.getRecipe()));
            }
        }
    }

    private PlannerWeekDto weekDto(PlannerWeek week) {
        List<PlannerEntry> cards = plannerEntryRepository.findAllByWeekIdOrderByIdAsc(week.getId());
        List<PlannerDayDto> days = Arrays.stream(DayOfWeek.values())
                .map(day -> new PlannerDayDto(day,
                        cardsOf(cards, day, PlannerPerson.ELA),
                        cardsOf(cards, day, PlannerPerson.JOHANN)))
                .toList();
        List<PlannerEntryDto> unplaced = stackedCards(cards.stream()
                .filter(card -> card.getDayOfWeek() == null)
                .toList());
        return new PlannerWeekDto(week.getId(), week.getStartDate(), days, unplaced);
    }

    private List<PlannerEntryDto> cardsOf(List<PlannerEntry> cards, DayOfWeek day, PlannerPerson person) {
        return stackedCards(cards.stream()
                .filter(card -> card.getDayOfWeek() == day && card.getPerson() == person)
                .sorted(BY_POSITION)
                .toList());
    }

    private List<PlannerEntryDto> stackedCards(List<PlannerEntry> cards) {
        return stacks(cards).stream().map(this::cardOf).toList();
    }

    private PlannerEntryDto cardOf(List<PlannerEntry> stack) {
        Recipe recipe = stack.get(0).getRecipe();
        return new PlannerEntryDto(stack.stream().map(PlannerEntry::getId).toList(),
                recipe.getId(), recipe.getRecipeName(), recipe.getImageUrl());
    }

    private static boolean isUpcoming(PlannerWeek week) {
        return !week.getStartDate().isBefore(currentWeekStart());
    }
}
