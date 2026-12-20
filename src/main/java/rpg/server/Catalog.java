package rpg.server;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import rpg.game.HeroClass;

/** The classes, weapons and spells, in the way that the page reads them. */
public final class Catalog {

    private Catalog() {}

    public static List<Map<String, Object>> classes() {
        return Arrays.stream(HeroClass.values()).map(Catalog::describe).toList();
    }

    private static Map<String, Object> describe(HeroClass c) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("id", c.name());
        entry.put("label", c.label());
        entry.put("life", c.life());
        entry.put("mana", c.mana());
        entry.put("strength", c.strength());
        entry.put("magic", c.magic());
        entry.put("armor", c.armor());
        entry.put("resistance", c.resistance());
        entry.put("agility", c.agility());
        entry.put(
                "weapons",
                c.weapons().stream()
                        .map(w -> Map.of("id", w.name(), "label", w.label(),
                                "min", w.minDamage(), "max", w.maxDamage()))
                        .toList());
        entry.put(
                "spells",
                c.spells().stream()
                        .map(s -> Map.of("id", s.name(), "label", s.label(), "cost", s.cost(),
                                "power", s.power(), "healing", s.healing()))
                        .toList());
        return entry;
    }
}
