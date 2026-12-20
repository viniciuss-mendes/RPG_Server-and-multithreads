package rpg;

import rpg.game.Dice;

/** Dice that always fall the same way. */
public final class LoadedDice {

    private LoadedDice() {}

    /** No critical hits, dodges or healing, the least damage, and the boss only takes mana. */
    public static final Dice CALM =
            (min, max) -> min == 1 && max == 100 ? 100 : min == 1 && max == 6 ? 5 : min;

    /** The boss always lands its worst blow. */
    public static final Dice CRUEL =
            (min, max) -> min == 1 && max == 100 ? 26 : min == 1 && max == 6 ? 3 : max;
}
