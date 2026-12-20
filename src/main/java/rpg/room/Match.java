package rpg.room;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongFunction;
import rpg.game.Battle;
import rpg.game.BattleView;
import rpg.game.Dice;
import rpg.game.Event;

/** One battle and the list of its moves. Not safe for threads: a room owns it. */
final class Match {

    /** Far more than any battle takes. It only keeps the memory within a limit. */
    private static final int MAX_MOVES = 2_000;

    record Entry(long at, Move move) {}

    private final LongFunction<Dice> dice;
    private final long seed;
    private final long turnMillis;
    private final long startedAt;
    private final Battle battle;
    private final List<Entry> entries = new ArrayList<>();
    private Moment latest;

    /**
     * @param dice makes the dice of a seed
     */
    Match(LongFunction<Dice> dice, long seed, long turnMillis, long now) {
        this.dice = dice;
        this.seed = seed;
        this.turnMillis = turnMillis;
        startedAt = now;
        battle = new Battle(dice.apply(seed), turnMillis);
        latest = new Moment(0, 0, battle.view(), List.of());
    }

    Moment latest() {
        return latest;
    }

    BattleView view() {
        return latest.view();
    }

    /** Does a move and keeps it. One that the rules refuse leaves no trace. */
    Moment apply(Move move, long now) {
        long at = now - startedAt;
        List<Event> events = move.apply(battle, at);
        if (entries.size() <= MAX_MOVES) {
            entries.add(new Entry(at, move));
        }
        latest = new Moment(latest.number() + 1, at, battle.view(), events);
        return latest;
    }

    boolean fullyRecorded() {
        return entries.size() <= MAX_MOVES;
    }

    Replay replay(String id) {
        return new Replay(id, dice, seed, turnMillis, List.copyOf(entries), latest);
    }
}
