package rpg.room;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongFunction;
import rpg.game.Dice;

/**
 * A battle that ended, kept as its seed and its moves. Watching it again runs the rules again, so
 * a whole battle takes a few kilobytes.
 */
public final class Replay {

    private final String id;
    private final LongFunction<Dice> dice;
    private final long seed;
    private final long turnMillis;
    private final List<Match.Entry> entries;
    private final Moment end;

    Replay(
            String id,
            LongFunction<Dice> dice,
            long seed,
            long turnMillis,
            List<Match.Entry> entries,
            Moment end) {
        this.id = id;
        this.dice = dice;
        this.seed = seed;
        this.turnMillis = turnMillis;
        this.entries = entries;
        this.end = end;
    }

    public String id() {
        return id;
    }

    /** The last moment, as it was seen. */
    public Moment end() {
        return end;
    }

    /** The whole battle, worked out again. */
    public List<Moment> moments() {
        Match match = new Match(dice, seed, turnMillis, 0);
        List<Moment> moments = new ArrayList<>(entries.size());
        for (Match.Entry entry : entries) {
            moments.add(match.apply(entry.move(), entry.at()));
        }
        return moments;
    }

    /** What a list of battles shows. */
    public Map<String, Object> summary() {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("id", id);
        json.put("won", end.view().bossLife() == 0);
        json.put("seconds", end.at() / 1_000);
        json.put("heroes", end.view().heroes().stream()
                .map(h -> Map.of("name", h.name(), "class", h.heroClass().name())).toList());
        return json;
    }

    public String json() {
        StringBuilder json = new StringBuilder("{\"turnMillis\":" + turnMillis);
        json.append(",\"moments\":[");
        String comma = "";
        for (Moment moment : moments()) {
            json.append(comma).append(moment.json());
            comma = ",";
        }
        return json.append("]}").toString();
    }
}
