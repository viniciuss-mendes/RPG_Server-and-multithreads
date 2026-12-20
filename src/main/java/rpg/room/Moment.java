package rpg.room;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import rpg.game.BattleView;
import rpg.game.Event;
import rpg.game.HeroView;

/**
 * What everyone sees after a move. Immutable, so any thread can read it.
 *
 * @param number 1 for the first move of a battle, then one more each time. 0 before any move
 * @param at milliseconds since the battle started
 */
public record Moment(int number, long at, BattleView view, List<Event> events) {

    public String json() {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("number", number);
        json.put("at", at);
        json.put("phase", view.phase());
        json.put("bossLife", view.bossLife());
        json.put("bossMaxLife", view.bossMaxLife());
        json.put("heroes", view.heroes().stream().map(Moment::describe).toList());
        json.put("events", events.stream().map(Moment::describe).toList());
        return Json.write(json);
    }

    private static Map<String, Object> describe(HeroView hero) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("id", hero.id());
        json.put("name", hero.name());
        json.put("class", hero.heroClass().name());
        json.put("ally", hero.ally());
        json.put("life", hero.life());
        json.put("mana", hero.mana());
        json.put("weapon", hero.weapon().name());
        json.put("legendary", hero.legendaryReady());
        return json;
    }

    private static Map<String, Object> describe(Event event) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("type", event.type().name());
        json.put("hero", event.heroId());
        json.put("with", event.with());
        json.put("amount", event.amount());
        json.put("critical", event.critical());
        json.put("text", event.text());
        return json;
    }
}
