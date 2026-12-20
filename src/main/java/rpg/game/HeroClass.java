package rpg.game;

import java.util.List;

/** What a player can be. A hero starts with the first weapon of the list. */
public enum HeroClass {
    GUERREIRO("Guerreiro", 4000, 30, 100, 20, 80, 20, 20,
            List.of(Weapon.PORRETE, Weapon.ESPADA), List.of(Spell.TEMPESTADE)),
    LADRAO("Ladrão", 2800, 50, 50, 30, 40, 50, 80,
            List.of(Weapon.CAJADO, Weapon.PORRETE, Weapon.BESTA, Weapon.ESFERA),
            List.of(Spell.TEMPESTADE, Spell.INTOXICACAO)),
    MAGO("Mago", 2500, 100, 40, 100, 30, 80, 40,
            List.of(Weapon.CAJADO, Weapon.TRIDENTE),
            List.of(Spell.TEMPESTADE, Spell.INTOXICACAO, Spell.BIO, Spell.FLAMA, Spell.POCAO,
                    Spell.CURA)),
    PALADINO("Paladino", 3200, 80, 60, 50, 60, 60, 60,
            List.of(Weapon.BESTA, Weapon.TRIDENTE),
            List.of(Spell.TEMPESTADE, Spell.FLAMA, Spell.POCAO)),
    ANIMAL("Animal", 3200, 30, 80, 20, 80, 20, 50,
            List.of(Weapon.GARRA), List.of(Spell.BIO)),
    TROLL("Troll", 2800, 20, 100, 20, 80, 20, 20,
            List.of(Weapon.CAJADO, Weapon.PORRETE), List.of(Spell.INTOXICACAO)),
    DRAGAO("Dragão", 3000, 40, 100, 20, 50, 50, 30,
            List.of(Weapon.GARRA), List.of(Spell.HALITO)),
    ZUMBI("Zumbi", 2500, 20, 40, 20, 40, 80, 50,
            List.of(Weapon.CAJADO, Weapon.GARRA, Weapon.PORRETE), List.of(Spell.INTOXICACAO));

    private final String label;
    private final int life;
    private final int mana;
    private final int strength;
    private final int magic;
    private final int armor;
    private final int resistance;
    private final int agility;
    private final List<Weapon> weapons;
    private final List<Spell> spells;

    HeroClass(
            String label,
            int life,
            int mana,
            int strength,
            int magic,
            int armor,
            int resistance,
            int agility,
            List<Weapon> weapons,
            List<Spell> spells) {
        this.label = label;
        this.life = life;
        this.mana = mana;
        this.strength = strength;
        this.magic = magic;
        this.armor = armor;
        this.resistance = resistance;
        this.agility = agility;
        this.weapons = weapons;
        this.spells = spells;
    }

    public String label() {
        return label;
    }

    public int life() {
        return life;
    }

    public int mana() {
        return mana;
    }

    /** Percentage added to the damage of weapons. */
    public int strength() {
        return strength;
    }

    /** Percentage added to the damage of spells. */
    public int magic() {
        return magic;
    }

    /** Percentage of physical damage that is blocked. */
    public int armor() {
        return armor;
    }

    /** Percentage of magical damage that is blocked. */
    public int resistance() {
        return resistance;
    }

    /** Half of it is the chance, in percent, of dodging the boss. */
    public int agility() {
        return agility;
    }

    public List<Weapon> weapons() {
        return weapons;
    }

    public List<Spell> spells() {
        return spells;
    }
}
