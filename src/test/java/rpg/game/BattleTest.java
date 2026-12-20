package rpg.game;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static rpg.LoadedDice.CALM;
import static rpg.LoadedDice.CRUEL;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class BattleTest {

    private static final long TURN = 1_500;
    private static final Action ATTACK = new Action.Attack();

    private long now;

    private static Battle battle(Dice dice) {
        return new Battle(dice, TURN);
    }

    private static HeroView hero(Battle battle, int id) {
        return battle.view().hero(id).orElseThrow();
    }

    /** Acts without having to wait. */
    private List<Event> act(Battle battle, int id, Action action) {
        now += TURN;
        return battle.act(id, action, now);
    }

    private static void refused(String message, Runnable move) {
        assertEquals(message, assertThrows(RefusedException.class, move::run).getMessage());
    }

    @Test
    void theServerWorksOutTheDamage() {
        Battle battle = battle(CALM);
        battle.join(1, "Ana", HeroClass.GUERREIRO, false);

        List<Event> events = act(battle, 1, ATTACK);

        // The club takes 180 and the warrior's strength doubles it.
        assertEquals(Battle.BOSS_LIFE - 360, battle.view().bossLife());
        assertEquals(
                new Event(Event.Type.BOSS_HURT, 1, "PORRETE", 360, false,
                        "Ana causou 360 de dano com Porrete."),
                events.get(0));
    }

    @Test
    void magicStrengthCountsForEverySpell() {
        Battle battle = battle(CALM);
        battle.join(1, "Ana", HeroClass.DRAGAO, false);

        act(battle, 1, new Action.Cast(Spell.HALITO));

        assertEquals(Battle.BOSS_LIFE - 480, battle.view().bossLife());
        assertEquals(40 - 12 - 2, hero(battle, 1).mana());
    }

    @Test
    void refusedMovesCostNothing() {
        Battle battle = battle(CALM);
        battle.join(1, "Ana", HeroClass.TROLL, false);
        act(battle, 1, new Action.Cast(Spell.INTOXICACAO));
        BattleView before = battle.view();

        refused("Mana insuficiente.",
                () -> act(battle, 1, new Action.Cast(Spell.INTOXICACAO)));
        refused("Seu herói não conhece essa magia.",
                () -> act(battle, 1, new Action.Cast(Spell.CURA)));
        refused("Seu herói não usa essa arma.",
                () -> act(battle, 1, new Action.Equip(Weapon.ESPADA)));
        refused("Você já está com essa arma.",
                () -> act(battle, 1, new Action.Equip(Weapon.CAJADO)));
        refused("O Voto Solene de Bul-Kathos não está disponível agora.",
                () -> act(battle, 1, new Action.Legendary()));

        assertEquals(before, battle.view());
    }

    @Test
    void eachHeroWaitsForItsTurn() {
        Battle battle = battle(CALM);
        battle.join(1, "Ana", HeroClass.MAGO, false);
        battle.join(2, "Bruno", HeroClass.MAGO, false);

        battle.act(1, ATTACK, 0);
        refused("Calma! Espere seu próximo turno.", () -> battle.act(1, ATTACK, TURN - 1));
        battle.act(2, ATTACK, TURN - 1);
        battle.act(1, ATTACK, TURN);
    }

    @Test
    void lifeAndManaStayWithinTheirLimits() {
        Battle battle = battle(CALM);
        battle.join(1, "Ana", HeroClass.MAGO, false);

        act(battle, 1, new Action.Cast(Spell.CURA));
        assertEquals(HeroClass.MAGO.life(), hero(battle, 1).life());
        for (int i = 0; i < 5; i++) {
            act(battle, 1, ATTACK);
        }
        assertEquals(HeroClass.MAGO.mana() - 2, hero(battle, 1).mana());
    }

    @Test
    void winsOnceAndThenNobodyMoves() {
        Battle battle = battle(CALM);
        battle.join(1, "Ana", HeroClass.GUERREIRO, false);
        int hurt = 0;
        while (battle.view().phase() == BattleView.Phase.FIGHTING) {
            hurt += act(battle, 1, ATTACK).get(0).amount();
        }

        assertEquals(BattleView.Phase.WON, battle.view().phase());
        assertEquals(Battle.BOSS_LIFE, hurt, "The last blow only takes what is left");
        assertThrows(RefusedException.class, () -> act(battle, 1, ATTACK));
        refused("A batalha terminou.", () -> battle.join(2, "Bruno", HeroClass.MAGO, false));
        assertEquals(List.of(), battle.leave(1));
    }

    @Test
    void losesWhenTheLastHeroFalls() {
        Battle battle = battle(CRUEL);
        battle.join(1, "Ana", HeroClass.ANIMAL, false);
        battle.join(2, "Bruno", HeroClass.GUERREIRO, false);

        // 1000, doubled, with 20% blocked: 1600 for each turn. The bear stops after two.
        act(battle, 1, ATTACK);
        act(battle, 1, ATTACK);
        assertFalse(hero(battle, 1).alive());
        refused("Seu herói caiu. Espere o fim da batalha.", () -> act(battle, 1, ATTACK));
        assertEquals(BattleView.Phase.FIGHTING, battle.view().phase());

        battle.leave(2);
        assertEquals(BattleView.Phase.LOST, battle.view().phase());
    }

    @Test
    void namesAreCleanAndUnique() {
        Battle battle = battle(CALM);
        battle.join(1, "  A\u001b[2Jna\n ", HeroClass.MAGO, false);

        assertEquals("A [2Jna", hero(battle, 1).name());
        refused("Já há um herói com esse nome.",
                () -> battle.join(2, "a [2JNA", HeroClass.TROLL, false));
        refused("Informe um nome.", () -> battle.join(2, " \t", HeroClass.TROLL, false));
        refused("Use um nome de até 20 caracteres.",
                () -> battle.join(2, "x".repeat(21), HeroClass.TROLL, false));
    }

    @Test
    void aRefusedNameDoesNotStartABattle() {
        Battle battle = battle(CALM);

        assertThrows(RefusedException.class, () -> battle.join(1, "", HeroClass.MAGO, false));

        assertEquals(BattleView.Phase.WAITING, battle.view().phase());
    }

    @Test
    void theBossFollowsTheSizeOfTheGroup() {
        Battle battle = battle(CALM);
        battle.join(1, "Ana", HeroClass.GUERREIRO, false);
        for (int i = 0; i < 10; i++) {
            act(battle, 1, ATTACK);
        }
        assertEquals(6_400, battle.view().bossLife());

        // Entering and leaving must not be a way of healing the boss, or of hurting it.
        for (int id = 2; id < 50; id++) {
            battle.join(id, "Bruno", HeroClass.MAGO, false);
            assertEquals(12_800, battle.view().bossLife());
            assertEquals(20_000, battle.view().bossMaxLife());
            battle.leave(id);
            assertEquals(6_400, battle.view().bossLife());
            assertEquals(10_000, battle.view().bossMaxLife());
        }
    }

    @Test
    void theRoomHasAnEnd() {
        Battle battle = battle(CALM);
        for (int id = 1; id <= Battle.MAX_HEROES; id++) {
            battle.join(id, "Herói " + id, HeroClass.ZUMBI, false);
        }
        refused("A sala está cheia.", () -> battle.join(99, "Outro", HeroClass.ZUMBI, false));
    }

    @Test
    void randomBattlesAlwaysEndAndKeepTheLimits() {
        for (int seed = 0; seed < 300; seed++) {
            Battle battle = battle(Dice.seeded(seed));
            List<Integer> ids = new ArrayList<>();
            for (HeroClass c : HeroClass.values()) {
                ids.add(ids.size() + 1);
                battle.join(ids.size(), c.label(), c, false);
            }
            int maxLife = 8 * Battle.BOSS_LIFE;
            int bossLife = maxLife;
            for (int turn = 0; battle.view().phase() == BattleView.Phase.FIGHTING; turn++) {
                assertTrue(turn < 100_000, "The battle does not end");
                int id = ids.get(turn % ids.size());
                if (!hero(battle, id).alive()) {
                    continue;
                }
                for (Event event : act(battle, id, Companion.choose(hero(battle, id)))) {
                    if (event.type() == Event.Type.BOSS_HURT) {
                        bossLife -= event.amount();
                    } else if (event.type() == Event.Type.BOSS_HEAL) {
                        bossLife += event.amount();
                    }
                }
                assertEquals(bossLife, battle.view().bossLife(), "The events tell every change");
                assertTrue(bossLife >= 0 && bossLife <= maxLife);
                for (HeroView h : battle.view().heroes()) {
                    assertTrue(h.life() >= 0 && h.life() <= h.heroClass().life());
                    assertTrue(h.mana() >= 0 && h.mana() <= h.heroClass().mana());
                }
            }
        }
    }
}
