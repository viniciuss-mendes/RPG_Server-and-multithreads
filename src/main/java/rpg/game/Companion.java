package rpg.game;

/** How the server plays a hero of its own. It sees what a player sees and obeys the same rules. */
public final class Companion {

    private Companion() {}

    public static Action choose(HeroView hero) {
        HeroClass type = hero.heroClass();
        if (hero.life() * 100 < type.life() * 45) {
            for (Spell spell : type.spells()) {
                if (spell == Spell.CURA && hero.mana() >= spell.cost()) {
                    return new Action.Cast(spell);
                }
            }
        }
        if (hero.legendaryReady()) {
            return new Action.Legendary();
        }
        Weapon best = hero.weapon();
        for (Weapon weapon : type.weapons()) {
            if (average(weapon) > average(best)) {
                best = weapon;
            }
        }
        if (best != hero.weapon()) {
            return new Action.Equip(best);
        }
        Action action = new Action.Attack();
        int damage = average(best) * (100 + type.strength());
        for (Spell spell : type.spells()) {
            int power = spell.power() * (100 + type.magic());
            if (!spell.healing() && hero.mana() >= spell.cost() && power > damage) {
                action = new Action.Cast(spell);
                damage = power;
            }
        }
        return action;
    }

    private static int average(Weapon weapon) {
        return (weapon.minDamage() + weapon.maxDamage()) / 2;
    }
}
