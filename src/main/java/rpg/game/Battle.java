package rpg.game;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Heroes against one boss. Every rule is here, so players only say what they want to do.
 *
 * <p>There is no lock and no clock: one thread owns a battle and says what time it is. With the same
 * dice and the same moves, the same battle happens again.
 */
public final class Battle {

    /** The life of the boss for each hero. With a fixed life, a group would always win. */
    public static final int BOSS_LIFE = 10_000;
    public static final int MAX_HEROES = 8;
    public static final int MAX_NAME_LENGTH = 20;

    private static final int MANA_PER_TURN = 10;

    private final Dice dice;
    private final long turnMillis;
    private final Map<Integer, Hero> heroes = new LinkedHashMap<>();
    private final List<Event> events = new ArrayList<>();
    private BattleView.Phase phase = BattleView.Phase.WAITING;
    private int bossLife = BOSS_LIFE;
    private int bossMaxLife = BOSS_LIFE;

    /**
     * @param turnMillis how long a hero waits between two turns
     */
    public Battle(Dice dice, long turnMillis) {
        this.dice = dice;
        this.turnMillis = turnMillis;
    }

    public BattleView view() {
        return new BattleView(phase, bossLife, bossMaxLife, heroes.values().stream().map(Hero::view).toList());
    }

    /**
     * Puts a hero in the battle. The first one starts it.
     *
     * @param id a number that no other hero of this battle has had
     * @param ally whether the server plays this hero
     */
    public List<Event> join(int id, String name, HeroClass heroClass, boolean ally) {
        if (phase.over()) {
            throw new RefusedException("A batalha terminou.");
        }
        String clean = cleanName(name);
        if (heroes.size() >= MAX_HEROES) {
            throw new RefusedException("A sala está cheia.");
        }
        if (heroes.values().stream().anyMatch(h -> h.name.equalsIgnoreCase(clean))) {
            throw new RefusedException("Já há um herói com esse nome.");
        }
        boolean first = phase == BattleView.Phase.WAITING;
        if (first) {
            phase = BattleView.Phase.FIGHTING;
            tell(Event.Type.START, null, "O chefe apareceu, com " + BOSS_LIFE + " de vida!");
        }
        Hero hero = new Hero(id, clean, heroClass, ally);
        hero.legendaryReady = dice.chance(20);
        heroes.put(id, hero);
        tell(Event.Type.JOIN, hero, clean + " (" + heroClass.label() + ") entrou na batalha!");
        if (!first) {
            int more = resizeBoss(bossMaxLife + BOSS_LIFE);
            tell(Event.Type.BOSS_GROWS, null, "", more, false,
                    "O chefe ficou mais forte: mais " + more + " de vida.");
        }
        return takeEvents();
    }

    /** Takes a hero out. Does nothing when it is not there or the battle is over. */
    public List<Event> leave(int heroId) {
        if (phase.over() || !heroes.containsKey(heroId)) {
            return List.of();
        }
        Hero hero = heroes.remove(heroId);
        tell(Event.Type.LEAVE, hero, hero.name + " saiu da batalha.");
        if (!heroes.isEmpty()) {
            // A fallen hero has already had its part in the battle.
            if (hero.alive()) {
                int less = -resizeBoss(bossMaxLife - BOSS_LIFE);
                tell(Event.Type.BOSS_SHRINKS, null, "", less, false,
                        "O chefe ficou mais fraco: menos " + less + " de vida.");
            }
            loseWhenAllFell();
        }
        return takeEvents();
    }

    /**
     * One turn: the hero acts and, if the boss survives, it strikes back at that hero. A refused
     * move changes nothing and does not use the dice.
     *
     * @param now the time in milliseconds, from any starting point
     */
    public List<Event> act(int heroId, Action action, long now) {
        Hero hero = heroes.get(heroId);
        if (phase != BattleView.Phase.FIGHTING || hero == null) {
            throw new RefusedException("A batalha terminou. Escolha um herói para jogar de novo.");
        }
        if (!hero.alive()) {
            throw new RefusedException("Seu herói caiu. Espere o fim da batalha.");
        }
        if (now < hero.nextTurnAt) {
            throw new RefusedException("Calma! Espere seu próximo turno.");
        }

        switch (action) {
            case Action.Attack() -> attack(hero);
            case Action.Cast(Spell spell) -> cast(hero, spell);
            case Action.Equip(Weapon weapon) -> equip(hero, weapon);
            case Action.Legendary() -> legendary(hero);
        }

        hero.nextTurnAt = now + turnMillis;
        hero.legendaryReady = dice.chance(20);
        if (bossLife == 0) {
            phase = BattleView.Phase.WON;
            tell(Event.Type.WON, null, "CHEFE DERROTADO! Parabéns, heróis!");
        } else {
            bossTurn(hero);
            loseWhenAllFell();
        }
        return takeEvents();
    }

    /**
     * Keeps the same part of the life, so that entering and leaving again changes nothing. Returns
     * the difference.
     */
    private int resizeBoss(int newMaxLife) {
        int before = bossLife;
        bossLife = Math.max(1, (int) ((long) bossLife * newMaxLife / bossMaxLife));
        bossMaxLife = newMaxLife;
        return bossLife - before;
    }

    private void attack(Hero hero) {
        int damage = dice.between(hero.weapon.minDamage(), hero.weapon.maxDamage());
        strike(hero, hero.weapon.name(), hero.weapon.label(), plus(damage, hero.strength), 30,
                false);
        hero.recoverMana(MANA_PER_TURN);
    }

    private void cast(Hero hero, Spell spell) {
        if (!hero.heroClass.spells().contains(spell)) {
            throw new RefusedException("Seu herói não conhece essa magia.");
        }
        if (hero.mana < spell.cost()) {
            throw new RefusedException("Mana insuficiente.");
        }
        hero.mana -= spell.cost();
        if (spell.healing()) {
            int before = hero.life;
            hero.heal(spell.power());
            int healed = hero.life - before;
            tell(Event.Type.HERO_HEAL, hero, spell.name(), healed, false,
                    hero.name + " usou " + spell.label() + " e recuperou " + healed + " de vida.");
        } else {
            strike(hero, spell.name(), spell.label(), plus(spell.power(), hero.magic), 30, false);
        }
    }

    private void equip(Hero hero, Weapon weapon) {
        if (!hero.heroClass.weapons().contains(weapon)) {
            throw new RefusedException("Seu herói não usa essa arma.");
        }
        if (hero.weapon == weapon) {
            throw new RefusedException("Você já está com essa arma.");
        }
        hero.weapon = weapon;
        hero.recoverMana(MANA_PER_TURN);
        tell(Event.Type.EQUIP, hero, weapon.name(), 0, false,
                hero.name + " equipou " + weapon.label() + ".");
    }

    private void legendary(Hero hero) {
        if (!hero.legendaryReady) {
            throw new RefusedException("O Voto Solene de Bul-Kathos não está disponível agora.");
        }
        int damage = dice.between(500, 900);
        boolean critical = dice.chance(30);
        strike(hero, "LEGENDARY", "Voto Solene de Bul-Kathos",
                plus(critical ? damage * 2 : damage, hero.strength), 20, critical);
    }

    private void strike(
            Hero hero, String with, String label, int damage, int dodgeChance, boolean critical) {
        if (dice.chance(dodgeChance)) {
            tell(Event.Type.BOSS_DODGE, hero, with, 0, false,
                    "O chefe esquivou do ataque de " + hero.name + " (" + label + ").");
            return;
        }
        int taken = Math.min(bossLife, damage);
        bossLife -= taken;
        tell(Event.Type.BOSS_HURT, hero, with, taken, critical,
                hero.name + " causou " + taken + " de dano com " + label
                        + (critical ? " (crítico)." : "."));
        if (bossLife > 0 && dice.chance(40)) {
            int healed = Math.min(bossMaxLife - bossLife, dice.between(0, 1000));
            if (healed > 0) {
                bossLife += healed;
                tell(Event.Type.BOSS_HEAL, null, "", healed, false,
                        "O chefe recuperou " + healed + " de vida.");
            }
        }
    }

    private void bossTurn(Hero hero) {
        int armor = hero.heroClass.armor();
        switch (dice.between(1, 6)) {
            case 1 -> bossHit(hero, "FURIA", "Fúria do Dragão", 400, 600, armor);
            case 2 -> bossHit(hero, "CHICOTE", "Rabo Chicote", 350, 600, armor);
            case 3 -> bossHit(hero, "FOGO", "Tempestade de Fogo", 400, 1000,
                    hero.heroClass.resistance());
            case 4 -> {
                hero.strength = Math.max(0, hero.strength - dice.between(1, 5));
                tell(Event.Type.HERO_CURSED, hero,
                        "O chefe enfraqueceu " + hero.name + ": menos força física.");
            }
            case 5 -> {
                hero.mana = Math.max(0, hero.mana - dice.between(2, 5));
                tell(Event.Type.HERO_CURSED, hero, "O chefe roubou mana de " + hero.name + ".");
            }
            default -> {
                hero.magic = Math.max(0, hero.magic - dice.between(1, 3));
                tell(Event.Type.HERO_CURSED, hero,
                        "O chefe anulou parte da magia de " + hero.name + ".");
            }
        }
    }

    private void bossHit(Hero hero, String with, String label, int min, int max, int blocked) {
        if (dice.chance(hero.heroClass.agility() / 2)) {
            tell(Event.Type.HERO_DODGE, hero, with, 0, false,
                    hero.name + " esquivou de " + label + "!");
            return;
        }
        int damage = dice.between(min, max);
        boolean critical = dice.chance(30);
        if (critical) {
            damage *= 2;
        }
        damage = Math.min(hero.life, damage - damage * blocked / 100);
        hero.hurt(damage);
        tell(Event.Type.HERO_HURT, hero, with, damage, critical,
                "O chefe usou " + label + " e causou " + damage + " de dano em " + hero.name
                        + (critical ? " (crítico)." : "."));
        if (!hero.alive()) {
            tell(Event.Type.HERO_DOWN, hero, hero.name + " caiu em batalha!");
        }
    }

    private void loseWhenAllFell() {
        if (heroes.values().stream().noneMatch(Hero::alive)) {
            phase = BattleView.Phase.LOST;
            tell(Event.Type.LOST, null, "Todos os heróis caíram. O chefe venceu.");
        }
    }

    private void tell(Event.Type type, Hero hero, String text) {
        tell(type, hero, "", 0, false, text);
    }

    private void tell(
            Event.Type type, Hero hero, String with, int amount, boolean critical, String text) {
        events.add(new Event(type, hero == null ? 0 : hero.id, with, amount, critical, text));
    }

    private List<Event> takeEvents() {
        List<Event> taken = List.copyOf(events);
        events.clear();
        return taken;
    }

    private static int plus(int value, int percent) {
        return value + value * percent / 100;
    }

    /** Control characters are removed, because they could rewrite the terminal of other players. */
    private static String cleanName(String name) {
        String clean = name.replaceAll("[\\p{Cc}\\p{Cf}\\s]+", " ").strip();
        if (clean.isEmpty()) {
            throw new RefusedException("Informe um nome.");
        }
        if (clean.length() > MAX_NAME_LENGTH) {
            throw new RefusedException("Use um nome de até " + MAX_NAME_LENGTH + " caracteres.");
        }
        return clean;
    }
}
