package rpg.game;

/** What a hero does with a turn. */
public sealed interface Action {

    record Attack() implements Action {}

    record Cast(Spell spell) implements Action {}

    record Equip(Weapon weapon) implements Action {}

    /** The legendary sword, which is only there on some turns. */
    record Legendary() implements Action {}
}
