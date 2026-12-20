package rpg.game;

import java.util.List;
import java.util.Optional;

/** The battle at one moment, safe to hand to other threads. */
public record BattleView(Phase phase, int bossLife, int bossMaxLife, List<HeroView> heroes) {

    public enum Phase {
        /** Nobody is fighting yet. */
        WAITING,
        FIGHTING,
        WON,
        LOST;

        public boolean over() {
            return this == WON || this == LOST;
        }
    }

    public Optional<HeroView> hero(int id) {
        return heroes.stream().filter(h -> h.id() == id).findFirst();
    }
}
