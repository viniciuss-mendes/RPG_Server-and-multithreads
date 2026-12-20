package rpg.game;

/** A hero at one moment, safe to hand to other threads. */
public record HeroView(
        int id,
        String name,
        HeroClass heroClass,
        int life,
        int mana,
        Weapon weapon,
        boolean legendaryReady) {

    public boolean alive() {
        return life > 0;
    }
}
