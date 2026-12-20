package rpg.room;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static rpg.LoadedDice.CALM;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import rpg.game.Action;
import rpg.game.Battle;
import rpg.game.BattleView;
import rpg.game.Dice;
import rpg.game.HeroClass;
import rpg.game.RefusedException;

@Timeout(20)
class RoomTest {

    private static final Action ATTACK = new Action.Attack();

    private Lobby lobby = new Lobby(
            Settings.standard().withTurnMillis(0).withGraceMillis(200).withDice(seed -> CALM));

    @AfterEach
    void close() {
        lobby.close();
    }

    /** Keeps everything that a watcher is told. */
    private static final class Notes implements Watcher {
        final BlockingQueue<Moment> moments = new LinkedBlockingQueue<>();
        volatile Room.Welcome welcome;
        volatile People people;

        @Override
        public void onWelcome(Room.Welcome now) {
            welcome = now;
        }

        @Override
        public void onMoment(Moment moment, String json) {
            moments.add(moment);
        }

        @Override
        public void onPeople(People now) {
            people = now;
        }
    }

    private static Notes watch(Lobby.Ticket ticket) {
        Notes notes = new Notes();
        ticket.room().watch(ticket.token(), notes);
        return notes;
    }

    private static void until(BooleanSupplier done) throws InterruptedException {
        while (!done.getAsBoolean()) {
            Thread.sleep(5);
        }
    }

    @Test
    void noMoveIsLostWhenEveryoneMovesAtOnce() throws Exception {
        for (int round = 0; round < 30; round++) {
            Lobby.Ticket first = lobby.create("", 0, "Herói 0", HeroClass.ZUMBI);
            Notes one = watch(first);
            List<Lobby.Ticket> tickets = new ArrayList<>(List.of(first));
            for (int i = 1; i < Battle.MAX_HEROES; i++) {
                tickets.add(
                        lobby.join("", first.room().code(), "Herói " + i, HeroClass.ZUMBI));
            }
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> turns = new ArrayList<>();
            try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
                for (Lobby.Ticket ticket : tickets) {
                    turns.add(threads.submit(() -> {
                        start.await();
                        for (int turn = 0; turn < 50; turn++) {
                            ticket.room().act(ticket.token(), ATTACK);
                        }
                        return null;
                    }));
                }
                start.countDown();
                for (Future<?> turn : turns) {
                    turn.get();
                }
            }

            // The staff takes 50, plus 40%.
            Notes now = watch(first);
            int moves = Battle.MAX_HEROES * 50;
            assertEquals(Battle.MAX_HEROES * Battle.BOSS_LIFE - moves * 70,
                    now.welcome.moment().view().bossLife());
            int number = now.welcome.moment().number();
            assertEquals(Battle.MAX_HEROES + moves, number);
            // And everyone sees all of them, in order.
            List<Integer> numbers = one.moments.stream().map(Moment::number).toList();
            assertEquals(java.util.stream.IntStream.rangeClosed(2, number).boxed().toList(),
                    numbers);
        }
    }

    @Test
    void roomsDoNotMix() {
        Lobby.Ticket ana = lobby.create("", 0, "Ana", HeroClass.GUERREIRO);
        Lobby.Ticket bruno = lobby.create("", 0, "Ana", HeroClass.MAGO);

        ana.room().act(ana.token(), ATTACK);

        assertEquals(1, watch(bruno).welcome.moment().number());
        assertThrows(RefusedException.class, () -> bruno.room().act(ana.token(), ATTACK));
        assertEquals(2, lobby.rooms().size());
    }

    @Test
    void aStuckRoomDoesNotHoldBackTheOthers() throws Exception {
        Lobby.Ticket stuck = lobby.create("", 0, "Ana", HeroClass.MAGO);
        Lobby.Ticket free = lobby.create("", 0, "Bruno", HeroClass.MAGO);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch reached = new CountDownLatch(1);
        stuck.room().watch("", new Watcher() {
            @Override
            public void onWelcome(Room.Welcome welcome) {}

            @Override
            public void onMoment(Moment moment, String json) {
                reached.countDown();
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        Thread waiting =
                Thread.startVirtualThread(() -> stuck.room().act(stuck.token(), ATTACK));
        reached.await();

        for (int i = 0; i < 100; i++) {
            free.room().act(free.token(), ATTACK);
        }
        assertTrue(waiting.isAlive());

        release.countDown();
        waiting.join();
    }

    @Test
    void theServerPlaysTheAllies() throws Exception {
        lobby = new Lobby(Settings.standard().withTurnMillis(0));
        Lobby.Ticket ana = lobby.create("", 3, "Aurora", HeroClass.MAGO);
        Notes notes = watch(ana);

        BattleView view = notes.welcome.moment().view();
        while (view.heroes().size() < 4) {
            view = notes.moments.take().view();
        }
        assertEquals(1, view.heroes().stream().filter(h -> h.name().equals("Aurora")).count());
        assertEquals(3, view.heroes().stream().filter(h -> h.ally()).count());
        // Nobody else is playing, so any blow is theirs.
        while (view.bossLife() == view.bossMaxLife()) {
            view = notes.moments.take().view();
        }
    }

    @Test
    void aLostConnectionCanComeBack() throws Exception {
        Lobby.Ticket ana = lobby.create("", 0, "Ana", HeroClass.MAGO);
        Lobby.Ticket bruno = lobby.join("", ana.room().code(), "Bruno", HeroClass.TROLL);
        Notes page = watch(ana);
        Notes other = watch(bruno);

        ana.room().unwatch(page);
        until(() -> other.people.away().equals(List.of(ana.heroId())));
        Notes again = watch(ana);
        assertEquals(ana.heroId(), again.welcome.heroId());
        until(() -> other.people.away().isEmpty());

        // Much longer than the place is kept for someone who is away.
        Thread.sleep(400);
        ana.room().act(ana.token(), ATTACK);

        ana.room().unwatch(again);
        until(() -> other.moments.stream().anyMatch(m -> m.view().heroes().size() == 1));
        assertTrue(lobby.roomOf(ana.token()).isEmpty());
    }

    @Test
    void aSpectatorSeesButDoesNotPlay() throws Exception {
        Lobby.Ticket ana = lobby.create("", 0, "Ana", HeroClass.MAGO);
        Notes player = watch(ana);
        Notes spectator = new Notes();
        ana.room().watch("", spectator);

        until(() -> player.people.watching() == 1);
        assertEquals(0, spectator.welcome.heroId());
        ana.room().act(ana.token(), ATTACK);
        assertEquals(2, spectator.moments.take().number());
        assertThrows(RefusedException.class, () -> ana.room().act("", ATTACK));
    }

    @Test
    void theBattleIsKeptAndTheNextOneStarts() throws Exception {
        Lobby.Ticket ana = lobby.create("", 1, "Ana", HeroClass.GUERREIRO);
        Notes notes = watch(ana);
        assertThrows(RefusedException.class,
                () -> lobby.join(ana.token(), ana.room().code(), "Outra", HeroClass.MAGO));
        while (lobby.replays().isEmpty()) {
            try {
                ana.room().act(ana.token(), ATTACK);
            } catch (RefusedException e) {
                // The ally gave the last blow.
            }
        }

        Replay replay = lobby.replays().get(0);
        assertEquals(BattleView.Phase.WON, replay.end().view().phase());
        List<Moment> seen = new ArrayList<>(List.of(notes.welcome.moment()));
        seen.addAll(notes.moments);
        List<Moment> played = replay.moments();
        assertEquals(played.subList(played.size() - seen.size(), played.size()), seen);

        Lobby.Ticket again =
                lobby.join(ana.token(), ana.room().code(), "Ana", HeroClass.GUERREIRO);
        assertEquals(ana.token(), again.token());
        assertTrue(again.heroId() > ana.heroId());
        Moment now = watch(again).welcome.moment();
        assertEquals(BattleView.Phase.FIGHTING, now.view().phase());
        assertEquals(2, now.view().heroes().size(), "The ally came back too");
    }

    @Test
    void emptyRoomsCloseAndGiveTheirPlaceBack() throws Exception {
        lobby = new Lobby(Settings.standard().withGraceMillis(50).withMaxRooms(1));
        for (int i = 0; i < 20; i++) {
            Lobby.Ticket ana = lobby.create("", 2, "Ana", HeroClass.MAGO);
            assertThrows(RefusedException.class,
                    () -> lobby.create("", 0, "Bruno", HeroClass.MAGO));
            if (i % 2 == 0) {
                ana.room().leave(ana.token());
            }
            until(() -> lobby.rooms().isEmpty());
            assertThrows(RefusedException.class,
                    () -> ana.room().act(ana.token(), ATTACK));
            assertTrue(lobby.roomOf(ana.token()).isEmpty());
            // The vacancy comes right after the room leaves the list.
            Thread.sleep(5);
        }
        assertThrows(RefusedException.class, () -> lobby.create("", 0, "", HeroClass.MAGO));
        until(() -> lobby.rooms().isEmpty());
    }

    /** Whoever asks while the room closes must always get an answer. */
    @Test
    void nobodyWaitsForeverForARoomThatCloses() throws Exception {
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 2_000; i++) {
                Lobby.Ticket ana = lobby.create("", 0, "Ana", HeroClass.MAGO);
                Future<?> asking = threads.submit(() -> {
                    try {
                        ana.room().act(ana.token(), ATTACK);
                    } catch (RefusedException e) {
                        return false;
                    }
                    return true;
                });
                ana.room().leave(ana.token());
                asking.get(5, TimeUnit.SECONDS);
            }
        }
    }

    @Test
    void enteringAnotherRoomLeavesTheFirst() throws Exception {
        Lobby.Ticket first = lobby.create("", 0, "Ana", HeroClass.MAGO);
        Lobby.Ticket second = lobby.create(first.token(), 0, "Ana", HeroClass.MAGO);

        until(() -> lobby.rooms().size() == 1);
        assertFalse(first.token().equals(second.token()));
        assertEquals(second.room(), lobby.roomOf(second.token()).orElseThrow());
    }

    @Test
    void theDiceOfARealServerAreRandom() {
        long distinct = java.util.stream.LongStream.range(0, 50)
                .map(i -> lobby.newSeed()).distinct().count();
        assertEquals(50, distinct);
        assertEquals(Dice.seeded(5).between(1, 1 << 30), Dice.seeded(5).between(1, 1 << 30));
    }
}
