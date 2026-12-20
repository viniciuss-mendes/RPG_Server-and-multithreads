package rpg.game;

/** The state of a hero. Only {@link Battle} uses it, from a single thread. */
final class Hero {

    final int id;
    final String name;
    final HeroClass heroClass;
    final boolean ally;
    int life;
    int mana;
    int strength;
    int magic;
    Weapon weapon;
    boolean legendaryReady;
    long nextTurnAt = Long.MIN_VALUE;

    Hero(int id, String name, HeroClass heroClass, boolean ally) {
        this.id = id;
        this.name = name;
        this.heroClass = heroClass;
        this.ally = ally;
        life = heroClass.life();
        mana = heroClass.mana();
        strength = heroClass.strength();
        magic = heroClass.magic();
        weapon = heroClass.weapons().get(0);
    }

    boolean alive() {
        return life > 0;
    }

    void heal(int points) {
        life = Math.min(heroClass.life(), life + points);
    }

    void hurt(int points) {
        life = Math.max(0, life - points);
    }

    void recoverMana(int points) {
        mana = Math.min(heroClass.mana(), mana + points);
    }

    HeroView view() {
        return new HeroView(id, name, heroClass, ally, life, mana, weapon, legendaryReady);
    }
}
