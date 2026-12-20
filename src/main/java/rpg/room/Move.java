package rpg.room;

import java.util.List;
import rpg.game.Action;
import rpg.game.Battle;
import rpg.game.Event;
import rpg.game.HeroClass;

/** Everything that can change a battle. A battle is its seed and its list of moves. */
sealed interface Move {

    /** Does it, at the given number of milliseconds since the battle started. */
    List<Event> apply(Battle battle, long at);

    record Join(int heroId, String name, HeroClass heroClass, boolean ally) implements Move {
        @Override
        public List<Event> apply(Battle battle, long at) {
            return battle.join(heroId, name, heroClass, ally);
        }
    }

    record Act(int heroId, Action action) implements Move {
        @Override
        public List<Event> apply(Battle battle, long at) {
            return battle.act(heroId, action, at);
        }
    }

    record Leave(int heroId) implements Move {
        @Override
        public List<Event> apply(Battle battle, long at) {
            return battle.leave(heroId);
        }
    }
}
