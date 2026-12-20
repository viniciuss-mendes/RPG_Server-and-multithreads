package rpg.game;

import java.util.SplittableRandom;

/** Where the luck comes from. Tests replace it to know what will happen. */
@FunctionalInterface
public interface Dice {

    /** A number from {@code min} to {@code max}, both included. */
    int between(int min, int max);

    /** True {@code percent} times in a hundred. */
    default boolean chance(int percent) {
        return between(1, 100) <= percent;
    }

    /** The same seed always gives the same luck, which is what makes a replay possible. */
    static Dice seeded(long seed) {
        SplittableRandom random = new SplittableRandom(seed);
        return (min, max) -> random.nextInt(min, max + 1);
    }
}
