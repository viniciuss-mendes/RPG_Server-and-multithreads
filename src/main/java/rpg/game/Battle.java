package rpg.game;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.LongSupplier;

/**
 * Heroes against one boss. Every rule is here, so players only say what they want to do.
 *
 * <p>Each player has a thread, and all of them call this object. One lock guards the whole battle:
 * a turn changes the boss and the hero together, and nobody can see or change half of it.
 */
public final class Battle {

    /** Receives what happened. Called with the lock held, so it must return at once. */
    @FunctionalInterface
    public interface Listener {
        void onUpdate(BattleView view, List<String> news);
    }

    public static final int BOSS_LIFE = 10_000;
    public static final long TURN_MILLIS = 1_500;
    public static final int MAX_HEROES = 32;
    public static final int MAX_NAME_LENGTH = 20;

    private static final int MANA_PER_TURN = 10;

    private final Dice dice;
    private final LongSupplier clock;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Map<Integer, Hero> heroes = new LinkedHashMap<>();
    private final List<String> news = new ArrayList<>();
    private BattleView.Phase phase = BattleView.Phase.WAITING;
    private int bossLife = BOSS_LIFE;
    private int lastId;

    /**
     * @param clock the time in milliseconds, from any starting point
     */
    public Battle(Dice dice, LongSupplier clock) {
        this.dice = dice;
        this.clock = clock;
    }

    /** Adds a listener and returns the battle as it is, with no update lost in between. */
    public synchronized BattleView listen(Listener listener) {
        listeners.add(listener);
        return view();
    }

    public void ignore(Listener listener) {
        listeners.remove(listener);
    }

    public synchronized BattleView view() {
        return new BattleView(phase, bossLife, heroes.values().stream().map(Hero::view).toList());
    }

    /** Puts a hero in the battle and returns its id. Starts a new battle when there is none. */
    public synchronized int join(String name, HeroClass heroClass) {
        String clean = cleanName(name);
        if (phase != BattleView.Phase.FIGHTING) {
            heroes.clear();
            bossLife = BOSS_LIFE;
            phase = BattleView.Phase.FIGHTING;
            news.add("O chefe apareceu, com " + BOSS_LIFE + " de vida!");
        }
        if (heroes.size() >= MAX_HEROES) {
            throw new RefusedException("A batalha está cheia.");
        }
        if (heroes.values().stream().anyMatch(h -> h.name.equalsIgnoreCase(clean))) {
            throw new RefusedException("Já há um herói com esse nome.");
        }
        Hero hero = new Hero(++lastId, clean, heroClass);
        hero.legendaryReady = dice.chance(20);
        heroes.put(hero.id, hero);
        news.add(clean + " (" + heroClass.label() + ") entrou na batalha!");
        publish();
        return hero.id;
    }

    /** Takes a hero out. Does nothing when it is no longer there. */
    public synchronized void leave(int heroId) {
        Hero hero = heroes.remove(heroId);
        if (hero == null) {
            return;
        }
        news.add(hero.name + " saiu da batalha.");
        if (phase == BattleView.Phase.FIGHTING) {
            if (heroes.isEmpty()) {
                phase = BattleView.Phase.WAITING;
                bossLife = BOSS_LIFE;
            } else {
                loseWhenAllFell();
            }
        }
        publish();
    }

    /** One turn: the hero acts and, if it survives, the boss strikes back at that hero. */
    public synchronized void act(int heroId, Action action) {
        Hero hero = heroes.get(heroId);
        if (phase != BattleView.Phase.FIGHTING || hero == null) {
            throw new RefusedException("A batalha terminou. Escolha um herói para jogar de novo.");
        }
        if (!hero.alive()) {
            throw new RefusedException("Seu herói caiu. Espere o fim da batalha.");
        }
        long now = clock.getAsLong();
        if (now < hero.nextTurnAt) {
            throw new RefusedException("Calma! Espere seu próximo turno.");
        }

        if (action instanceof Action.Attack) {
            attack(hero);
        } else if (action instanceof Action.Cast cast) {
            cast(hero, cast.spell());
        } else if (action instanceof Action.Equip equip) {
            equip(hero, equip.weapon());
        } else {
            legendary(hero);
        }

        hero.nextTurnAt = now + TURN_MILLIS;
        hero.legendaryReady = dice.chance(20);
        if (bossLife == 0) {
            phase = BattleView.Phase.WON;
            news.add("CHEFE DERROTADO! Parabéns, heróis!");
        } else {
            bossTurn(hero);
            loseWhenAllFell();
        }
        publish();
    }

    private void attack(Hero hero) {
        int damage = dice.between(hero.weapon.minDamage(), hero.weapon.maxDamage());
        strike(hero, hero.weapon.label(), plus(damage, hero.strength), 30);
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
            news.add(
                    hero.name + " usou " + spell.label() + " e recuperou " + (hero.life - before)
                            + " de vida.");
        } else {
            strike(hero, spell.label(), plus(spell.power(), hero.magic), 30);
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
        news.add(hero.name + " equipou " + weapon.label() + ".");
    }

    private void legendary(Hero hero) {
        if (!hero.legendaryReady) {
            throw new RefusedException("O Voto Solene de Bul-Kathos não está disponível agora.");
        }
        int damage = dice.between(500, 900);
        if (dice.chance(30)) {
            damage *= 2;
            news.add("ACERTO CRÍTICO de " + hero.name + "!");
        }
        strike(hero, "Voto Solene de Bul-Kathos", plus(damage, hero.strength), 20);
    }

    private void strike(Hero hero, String how, int damage, int dodgeChance) {
        if (dice.chance(dodgeChance)) {
            news.add("O chefe esquivou do ataque de " + hero.name + " (" + how + ").");
            return;
        }
        bossLife = Math.max(0, bossLife - damage);
        news.add(hero.name + " causou " + damage + " de dano com " + how + ".");
        if (bossLife > 0 && dice.chance(40)) {
            int before = bossLife;
            bossLife = Math.min(BOSS_LIFE, bossLife + dice.between(0, 1000));
            if (bossLife > before) {
                news.add("O chefe recuperou " + (bossLife - before) + " de vida.");
            }
        }
    }

    private void bossTurn(Hero hero) {
        switch (dice.between(1, 6)) {
            case 1 -> bossHit(hero, "Fúria do Dragão", 400, 600, hero.heroClass.armor());
            case 2 -> bossHit(hero, "Rabo Chicote", 350, 600, hero.heroClass.armor());
            case 3 -> bossHit(hero, "Tempestade de Fogo", 400, 1000, hero.heroClass.resistance());
            case 4 -> {
                hero.strength = Math.max(0, hero.strength - dice.between(1, 5));
                news.add("O chefe enfraqueceu " + hero.name + ": menos força física.");
            }
            case 5 -> {
                hero.mana = Math.max(0, hero.mana - dice.between(2, 5));
                news.add("O chefe roubou mana de " + hero.name + ".");
            }
            default -> {
                hero.magic = Math.max(0, hero.magic - dice.between(1, 3));
                news.add("O chefe anulou parte da magia de " + hero.name + ".");
            }
        }
    }

    private void bossHit(Hero hero, String how, int min, int max, int blocked) {
        if (dice.chance(hero.heroClass.agility() / 2)) {
            news.add(hero.name + " esquivou de " + how + "!");
            return;
        }
        int damage = dice.between(min, max);
        boolean critical = dice.chance(30);
        if (critical) {
            damage *= 2;
        }
        damage -= damage * blocked / 100;
        hero.hurt(damage);
        news.add(
                "O chefe usou " + how + " e causou " + damage + " de dano em " + hero.name
                        + (critical ? " (crítico)." : "."));
        if (!hero.alive()) {
            news.add(hero.name + " caiu em batalha!");
        }
    }

    private void loseWhenAllFell() {
        if (heroes.values().stream().noneMatch(Hero::alive)) {
            phase = BattleView.Phase.LOST;
            news.add("Todos os heróis caíram. O chefe venceu.");
        }
    }

    private void publish() {
        List<String> latest = List.copyOf(news);
        news.clear();
        BattleView view = view();
        for (Listener listener : listeners) {
            listener.onUpdate(view, latest);
        }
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
