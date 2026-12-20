package rpg.game;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class BattleTest {

    /** No critical hits, dodges or healing, the least damage, and the boss only takes mana. */
    private static final Dice CALM =
            (min, max) -> min == 1 && max == 100 ? 100 : min == 1 && max == 6 ? 5 : min;

    /** The boss always lands its worst blow. */
    private static final Dice CRUEL =
            (min, max) -> min == 1 && max == 100 ? 26 : min == 1 && max == 6 ? 3 : max;

    private static final Action ATTACK = new Action.Attack();

    private final AtomicLong time = new AtomicLong();

    private Battle battle(Dice dice) {
        return new Battle(dice, () -> time.addAndGet(Battle.TURN_MILLIS));
    }

    private static HeroView hero(Battle battle, int id) {
        return battle.view().hero(id).orElseThrow();
    }

    private static void refused(String message, Runnable move) {
        assertEquals(message, assertThrows(RefusedException.class, move::run).getMessage());
    }

    @Test
    void theServerWorksOutTheDamage() {
        Battle battle = battle(CALM);
        int ana = battle.join("Ana", HeroClass.GUERREIRO);

        battle.act(ana, ATTACK);

        // The club takes 180 and the warrior's strength doubles it.
        assertEquals(Battle.BOSS_LIFE - 360, battle.view().bossLife());
    }

    @Test
    void magicStrengthCountsForEverySpell() {
        Battle battle = battle(CALM);
        int ana = battle.join("Ana", HeroClass.DRAGAO);

        battle.act(ana, new Action.Cast(Spell.HALITO));

        assertEquals(Battle.BOSS_LIFE - 480, battle.view().bossLife());
        assertEquals(40 - 12 - 2, hero(battle, ana).mana());
    }

    @Test
    void refusedMovesCostNothing() {
        Battle battle = battle(CALM);
        int ana = battle.join("Ana", HeroClass.TROLL);
        battle.act(ana, new Action.Cast(Spell.INTOXICACAO));
        BattleView before = battle.view();

        refused("Mana insuficiente.", () -> battle.act(ana, new Action.Cast(Spell.INTOXICACAO)));
        refused("Seu herói não conhece essa magia.",
                () -> battle.act(ana, new Action.Cast(Spell.CURA)));
        refused("Seu herói não usa essa arma.",
                () -> battle.act(ana, new Action.Equip(Weapon.ESPADA)));
        refused("Você já está com essa arma.",
                () -> battle.act(ana, new Action.Equip(Weapon.CAJADO)));
        refused("O Voto Solene de Bul-Kathos não está disponível agora.",
                () -> battle.act(ana, new Action.Legendary()));

        assertEquals(before, battle.view());
    }

    @Test
    void eachHeroWaitsForItsTurn() {
        AtomicLong now = new AtomicLong();
        Battle battle = new Battle(CALM, now::get);
        int ana = battle.join("Ana", HeroClass.MAGO);
        int bruno = battle.join("Bruno", HeroClass.MAGO);

        battle.act(ana, ATTACK);
        refused("Calma! Espere seu próximo turno.", () -> battle.act(ana, ATTACK));
        battle.act(bruno, ATTACK);
        now.set(Battle.TURN_MILLIS);
        battle.act(ana, ATTACK);
    }

    @Test
    void lifeAndManaStayWithinTheirLimits() {
        Battle battle = battle(CALM);
        int ana = battle.join("Ana", HeroClass.MAGO);

        battle.act(ana, new Action.Cast(Spell.CURA));
        assertEquals(HeroClass.MAGO.life(), hero(battle, ana).life());
        for (int i = 0; i < 5; i++) {
            battle.act(ana, ATTACK);
        }
        assertEquals(HeroClass.MAGO.mana() - 2, hero(battle, ana).mana());
    }

    @Test
    void winsOnceAndTheNextHeroStartsAnotherBattle() {
        Battle battle = battle(CALM);
        int ana = battle.join("Ana", HeroClass.GUERREIRO);
        while (battle.view().phase() == BattleView.Phase.FIGHTING) {
            battle.act(ana, ATTACK);
        }

        assertEquals(BattleView.Phase.WON, battle.view().phase());
        assertEquals(0, battle.view().bossLife());
        assertThrows(RefusedException.class, () -> battle.act(ana, ATTACK));

        int again = battle.join("Ana", HeroClass.MAGO);
        assertEquals(BattleView.Phase.FIGHTING, battle.view().phase());
        assertEquals(Battle.BOSS_LIFE, battle.view().bossLife());
        assertEquals(List.of(again), battle.view().heroes().stream().map(HeroView::id).toList());
    }

    @Test
    void losesWhenTheLastHeroFalls() {
        Battle battle = battle(CRUEL);
        int ana = battle.join("Ana", HeroClass.ANIMAL);
        int bruno = battle.join("Bruno", HeroClass.GUERREIRO);

        // 1000, doubled, with 20% blocked: 1600 for each turn. The bear stops after two.
        battle.act(ana, ATTACK);
        battle.act(ana, ATTACK);
        assertFalse(hero(battle, ana).alive());
        refused("Seu herói caiu. Espere o fim da batalha.", () -> battle.act(ana, ATTACK));
        assertEquals(BattleView.Phase.FIGHTING, battle.view().phase());

        battle.leave(bruno);
        assertEquals(BattleView.Phase.LOST, battle.view().phase());
    }

    @Test
    void namesAreCleanAndUnique() {
        Battle battle = battle(CALM);
        int ana = battle.join("  A\u001b[2Jna\n ", HeroClass.MAGO);

        assertEquals("A [2Jna", hero(battle, ana).name());
        refused("Já há um herói com esse nome.", () -> battle.join("a [2JNA", HeroClass.TROLL));
        refused("Informe um nome.", () -> battle.join(" \t", HeroClass.TROLL));
        refused("Use um nome de até 20 caracteres.",
                () -> battle.join("x".repeat(21), HeroClass.TROLL));
    }

    @Test
    void aRefusedNameDoesNotStartABattle() {
        Battle battle = battle(CALM);

        assertThrows(RefusedException.class, () -> battle.join("", HeroClass.MAGO));

        assertEquals(BattleView.Phase.WAITING, battle.view().phase());
    }

    @Test
    void noHitIsLostWhenEveryoneAttacksAtOnce() throws Exception {
        for (int round = 0; round < 50; round++) {
            Battle battle = battle(CALM);
            int players = 16;
            ExecutorService threads = Executors.newFixedThreadPool(players);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> turns = new ArrayList<>();
            for (int i = 0; i < players; i++) {
                int id = battle.join("Herói " + i, HeroClass.ZUMBI);
                turns.add(
                        threads.submit(
                                () -> {
                                    start.await();
                                    for (int turn = 0; turn < 5; turn++) {
                                        battle.act(id, ATTACK);
                                    }
                                    return null;
                                }));
            }
            start.countDown();
            for (Future<?> turn : turns) {
                turn.get();
            }
            threads.shutdown();
            // The staff takes 50, plus 40%.
            assertEquals(Battle.BOSS_LIFE - players * 5 * 70, battle.view().bossLife());
        }
    }

    @Test
    void randomBattlesAlwaysEndAndKeepTheLimits() {
        Dice dice = Dice.random();
        int wins = 0;
        for (int i = 0; i < 300; i++) {
            Battle battle = battle(dice);
            battle.listen(
                    (view, news) -> {
                        assertTrue(view.bossLife() >= 0 && view.bossLife() <= Battle.BOSS_LIFE);
                        for (HeroView h : view.heroes()) {
                            assertTrue(h.life() >= 0 && h.life() <= h.heroClass().life());
                            assertTrue(h.mana() >= 0 && h.mana() <= h.heroClass().mana());
                        }
                    });
            List<Integer> ids = new ArrayList<>();
            for (HeroClass c : HeroClass.values()) {
                ids.add(battle.join(c.label(), c));
            }
            for (int turn = 0; battle.view().phase() == BattleView.Phase.FIGHTING; turn++) {
                assertTrue(turn < 100_000, "The battle does not end");
                int id = ids.get(turn % ids.size());
                if (hero(battle, id).alive()) {
                    battle.act(id, ATTACK);
                }
            }
            if (battle.view().phase() == BattleView.Phase.WON) {
                wins++;
            }
        }
        assertTrue(wins > 0);
        System.out.println("Wins: " + wins + " of 300");
    }
}
