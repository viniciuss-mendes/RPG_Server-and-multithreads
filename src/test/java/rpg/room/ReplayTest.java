package rpg.room;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import rpg.game.Action;
import rpg.game.BattleView;
import rpg.game.Companion;
import rpg.game.Dice;
import rpg.game.HeroClass;
import rpg.game.HeroView;
import rpg.game.RefusedException;
import rpg.game.Spell;

class ReplayTest {

    @Test
    void theReplayIsExactlyWhatHappened() {
        for (int seed = 0; seed < 50; seed++) {
            Match match = new Match(Dice::seeded, seed, 1_000, 5_000);
            List<Moment> seen = new ArrayList<>();
            for (int id = 1; id <= 4; id++) {
                seen.add(match.apply(
                        new Move.Join(id, "Herói " + id, HeroClass.values()[id], false), 5_000));
            }
            for (long now = 6_000; !match.view().phase().over(); now += 1_000) {
                for (HeroView hero : match.view().heroes()) {
                    if (now == 9_000 && hero.id() == 4) {
                        seen.add(match.apply(new Move.Leave(4), now));
                    } else if (hero.alive() && !match.view().phase().over()) {
                        seen.add(match.apply(
                                new Move.Act(hero.id(), Companion.choose(hero)), now));
                        // Refused: it must not be kept, nor use the dice.
                        long again = now;
                        assertThrows(RefusedException.class, () -> match.apply(
                                new Move.Act(hero.id(), new Action.Cast(Spell.HALITO)), again));
                    }
                }
            }

            assertEquals(seen, match.replay("x").moments());
        }
    }

    @Test
    void anotherSeedIsAnotherBattle() {
        List<Map.Entry<String, HeroClass>> party = List.of(Map.entry("Ana", HeroClass.MAGO));

        assertEquals(Simulation.play(1, party).json(), Simulation.play(1, party).json());
        assertNotEquals(Simulation.play(1, party).json(), Simulation.play(2, party).json());
    }

    /** The numbers of the README. Whatever the size of the group, anything can happen. */
    @Test
    void theBossIsAMatchForAnyGroup() {
        double alone = wins(0);
        double one = wins(1);
        double two = wins(2);
        double three = wins(3);

        for (double percent : new double[] {alone, one, two, three}) {
            assertTrue(percent > 30 && percent < 80, alone + " " + one + " " + two + " " + three);
        }
    }

    private static double wins(int allies) {
        int wins = 0;
        int battles = 0;
        for (HeroClass type : HeroClass.values()) {
            List<Map.Entry<String, HeroClass>> party = new ArrayList<>();
            party.add(Map.entry("Ana", type));
            for (int i = 0; i < allies; i++) {
                party.add(Map.entry("Aliado " + i, Room.ALLY_CLASSES.get(i)));
            }
            for (int seed = 0; seed < 500; seed++) {
                Moment end = Simulation.play(seed, party).end();
                battles++;
                wins += end.view().phase() == BattleView.Phase.WON ? 1 : 0;
            }
        }
        double percent = 100.0 * wins / battles;
        System.out.println("Wins with " + allies + " allies: " + percent + "%");
        return percent;
    }
}
