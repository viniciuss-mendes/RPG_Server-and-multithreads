package rpg.game;

import java.util.concurrent.ThreadLocalRandom;

/** Where the luck comes from. Tests replace it to know what will happen. */
@FunctionalInterface
public interface Dice {

    /** A number from {@code min} to {@code max}, both included. */
    int between(int min, int max);

    /** True {@code percent} times in a hundred. */
    default boolean chance(int percent) {
        return between(1, 100) <= percent;
    }

    static Dice random() {
        return (min, max) -> ThreadLocalRandom.current().nextInt(min, max + 1);
    }
}
