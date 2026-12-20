package rpg.room;

import java.util.concurrent.ThreadFactory;
import java.util.function.LongFunction;
import rpg.game.Dice;

/**
 * What changes between a normal server, a load test and the automated tests.
 *
 * @param threads makes one thread for each room and each connection
 * @param turnMillis how long a hero waits between two turns
 * @param graceMillis how long a hero waits for its player to connect again
 * @param maxRooms how many rooms can be open at once
 * @param dice makes the dice of a seed
 */
public record Settings(
        ThreadFactory threads,
        long turnMillis,
        long graceMillis,
        int maxRooms,
        LongFunction<Dice> dice) {

    public static final long TURN_MILLIS = 1_500;

    public static Settings standard() {
        return new Settings(
                Thread.ofVirtual().factory(), TURN_MILLIS, 30_000, 1_000, Dice::seeded);
    }

    public Settings withThreads(ThreadFactory other) {
        return new Settings(other, turnMillis, graceMillis, maxRooms, dice);
    }

    public Settings withTurnMillis(long other) {
        return new Settings(threads, other, graceMillis, maxRooms, dice);
    }

    public Settings withGraceMillis(long other) {
        return new Settings(threads, turnMillis, other, maxRooms, dice);
    }

    public Settings withMaxRooms(int other) {
        return new Settings(threads, turnMillis, graceMillis, other, dice);
    }

    public Settings withDice(LongFunction<Dice> other) {
        return new Settings(threads, turnMillis, graceMillis, maxRooms, other);
    }
}
