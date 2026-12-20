package rpg.game;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class CompanionTest {

    private static Action choose(
            HeroClass type, int life, int mana, Weapon weapon, boolean legendary) {
        return Companion.choose(
                new HeroView(1, "Aurora", type, true, life, mana, weapon, legendary));
    }

    @Test
    void picksTheBestMoveThatItCanPay() {
        assertEquals(new Action.Cast(Spell.CURA),
                choose(HeroClass.MAGO, 900, 100, Weapon.TRIDENTE, true));
        assertEquals(new Action.Legendary(),
                choose(HeroClass.MAGO, 2500, 100, Weapon.TRIDENTE, true));
        assertEquals(new Action.Equip(Weapon.TRIDENTE),
                choose(HeroClass.MAGO, 2500, 100, Weapon.CAJADO, false));
        assertEquals(new Action.Cast(Spell.BIO),
                choose(HeroClass.MAGO, 2500, 100, Weapon.TRIDENTE, false));
        assertEquals(new Action.Cast(Spell.INTOXICACAO),
                choose(HeroClass.MAGO, 2500, 13, Weapon.TRIDENTE, false));
        assertEquals(new Action.Attack(),
                choose(HeroClass.MAGO, 900, 5, Weapon.TRIDENTE, false));
    }
}
