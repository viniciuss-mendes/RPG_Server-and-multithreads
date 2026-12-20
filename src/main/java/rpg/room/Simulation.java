package rpg.room;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import rpg.game.BattleView;
import rpg.game.Companion;
import rpg.game.Dice;
import rpg.game.HeroClass;
import rpg.game.HeroView;

/** A whole battle played by the server alone, without waiting. The same seed gives the same one. */
public final class Simulation {

    private Simulation() {}

    /**
     * @param party the name and the class of each hero
     */
    public static Replay play(long seed, List<Map.Entry<String, HeroClass>> party) {
        Match match = new Match(Dice::seeded, seed, Settings.TURN_MILLIS, 0);
        Dice pace = Dice.seeded(~seed);
        Map<Integer, Long> turns = new HashMap<>();
        for (Map.Entry<String, HeroClass> hero : party) {
            int id = turns.size() + 1;
            match.apply(new Move.Join(id, hero.getKey(), hero.getValue(), true), 0);
            turns.put(id, 1_500L + 500L * id);
        }
        while (!match.view().phase().over()) {
            Map.Entry<Integer, Long> next =
                    turns.entrySet().stream().min(Map.Entry.comparingByValue()).orElseThrow();
            BattleView view = match.view();
            HeroView hero = view.hero(next.getKey()).orElseThrow();
            if (hero.alive()) {
                long now = next.getValue();
                match.apply(new Move.Act(hero.id(), Companion.choose(hero)), now);
                next.setValue(now + Settings.TURN_MILLIS + pace.between(200, 1_000));
            } else {
                turns.remove(hero.id());
            }
        }
        return match.replay("simulation");
    }
}
