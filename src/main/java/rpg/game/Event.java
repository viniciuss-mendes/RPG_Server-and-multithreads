package rpg.game;

/**
 * One thing that happened in a battle. Programs read the fields, and people read the text.
 *
 * @param heroId the hero it is about, or 0
 * @param with the weapon, spell or boss move, or an empty text
 * @param amount the life taken or given back
 */
public record Event(
        Type type, int heroId, String with, int amount, boolean critical, String text) {

    public enum Type {
        START,
        JOIN,
        LEAVE,
        EQUIP,
        BOSS_HURT,
        BOSS_DODGE,
        BOSS_HEAL,
        BOSS_GROWS,
        BOSS_SHRINKS,
        HERO_HURT,
        HERO_DODGE,
        HERO_HEAL,
        HERO_CURSED,
        HERO_DOWN,
        WON,
        LOST
    }
}
