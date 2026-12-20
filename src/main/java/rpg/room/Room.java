package rpg.room;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import rpg.game.Action;
import rpg.game.BattleView;
import rpg.game.Companion;
import rpg.game.Dice;
import rpg.game.HeroClass;
import rpg.game.HeroView;
import rpg.game.RefusedException;

/**
 * A place where people fight one battle after another.
 *
 * <p>Each room has one thread, and only that thread touches the fields below "state". Every other
 * thread leaves a task in the inbox and waits for its answer. So the rules need no lock, everyone
 * sees the moves in the same order, and a busy room does not hold back the others.
 */
public final class Room {

    /** Moves waiting for their turn. Over this, the room refuses instead of growing. */
    private static final int MAX_WAITING = 500;
    private static final long ALLY_FIRST_TURN_MILLIS = 2_000;
    private static final List<String> ALLY_NAMES =
            List.of("Aurora", "Borin", "Celeste", "Dario", "Elara", "Fausto", "Gaia", "Heitor",
                    "Iris");
    static final List<HeroClass> ALLY_CLASSES =
            List.of(HeroClass.PALADINO, HeroClass.MAGO, HeroClass.GUERREIRO, HeroClass.DRAGAO);

    /** What a person gets when starting to watch. {@code heroId} is 0 for someone without a hero. */
    public record Welcome(int heroId, Moment moment, String json, People people) {}

    /** What the list of rooms shows. */
    public record Summary(
            String code, BattleView.Phase phase, int bossLife, int bossMaxLife, int heroes, int players) {}

    /** A person's place, kept for a while when the connection is lost. */
    private static final class Seat {
        int heroId;
        int connections;
        long waitsUntil;
    }

    private final String code;
    private final int allies;
    private final Lobby lobby;
    private final Settings settings;
    private final BlockingQueue<Task<?>> inbox = new LinkedBlockingQueue<>();
    private final Thread thread;
    private volatile boolean closed;
    private volatile Summary summary;

    // State: only the thread of the room.
    private final Map<String, Seat> seats = new HashMap<>();
    private final Map<Watcher, String> watchers = new LinkedHashMap<>();
    private final Map<Integer, Long> allyTurns = new HashMap<>();
    private final Dice pace;
    private Match match;
    private String latestJson;
    private People people = new People(0, List.of());
    private int lastId;

    Room(String code, int allies, Lobby lobby, Settings settings) {
        this.code = code;
        this.allies = allies;
        this.lobby = lobby;
        this.settings = settings;
        pace = Dice.seeded(lobby.newSeed());
        newMatch();
        thread = settings.threads().newThread(this::run);
        thread.setName("room-" + code);
    }

    public String code() {
        return code;
    }

    public Summary summary() {
        return summary;
    }

    void start() {
        thread.start();
    }

    void stop() {
        thread.interrupt();
    }

    /** Gives a hero to the owner of the token. After a battle, this starts the next one. */
    int join(String token, String name, HeroClass heroClass) {
        return ask(() -> {
            Seat seat = seats.get(token);
            if (seat != null && match.view().phase() == BattleView.Phase.FIGHTING
                    && match.view().hero(seat.heroId).isPresent()) {
                throw new RefusedException("Você já tem um herói nesta batalha.");
            }
            boolean another = match.view().phase() != BattleView.Phase.FIGHTING;
            Match before = match;
            if (another) {
                newMatch();
            }
            int id = lastId + 1;
            try {
                play(new Move.Join(id, name, heroClass, false));
            } catch (RefusedException e) {
                match = before;
                latestJson = before.latest().json();
                throw e;
            }
            lastId = id;
            if (another) {
                callAllies();
            }
            Seat place = seats.computeIfAbsent(token, t -> new Seat());
            place.heroId = id;
            place.waitsUntil = now() + settings.graceMillis();
            lobby.seated(token, this);
            return id;
        });
    }

    public void act(String token, Action action) {
        ask(() -> {
            Seat seat = seats.get(token);
            play(new Move.Act(seat == null ? 0 : seat.heroId, action));
            return null;
        });
    }

    /** Gives the place up at once. */
    public void leave(String token) {
        tell(() -> removeSeat(token));
    }

    /** Shows the room as it is now and then every change, with nothing lost in between. */
    public void watch(String token, Watcher watcher) {
        ask(() -> {
            Seat seat = seats.get(token);
            if (seat != null) {
                seat.connections++;
            }
            watcher.onWelcome(new Welcome(
                    seat == null ? 0 : seat.heroId, match.latest(), latestJson, people));
            watchers.put(watcher, token);
            tellPeople();
            return null;
        });
    }

    /** Never refused, because a watcher left behind would stay in the memory. */
    public void unwatch(Watcher watcher) {
        tell(() -> {
            String token = watchers.remove(watcher);
            Seat seat = token == null ? null : seats.get(token);
            if (seat != null && seat.connections > 0 && --seat.connections == 0) {
                seat.waitsUntil = now() + settings.graceMillis();
            }
            tellPeople();
        });
    }

    // Talking to the thread of the room, from any other.

    private static final class Task<T> {
        private final Supplier<T> work;
        private final CompletableFuture<T> answer = new CompletableFuture<>();

        Task(Supplier<T> work) {
            this.work = work;
        }

        void run() {
            try {
                answer.complete(work.get());
            } catch (RuntimeException e) {
                answer.completeExceptionally(e);
            }
        }

        void refuse() {
            answer.completeExceptionally(new RefusedException("Esta sala fechou."));
        }
    }

    private <T> T ask(Supplier<T> work) {
        if (inbox.size() >= MAX_WAITING) {
            throw new RefusedException("A sala está sobrecarregada. Tente de novo.");
        }
        try {
            return leaveTask(work).answer.get();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RefusedException refused) {
                throw new RefusedException(refused.getMessage());
            }
            throw new IllegalStateException(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException("The server is closing");
        }
    }

    private void tell(Runnable work) {
        leaveTask(() -> {
            work.run();
            return null;
        });
    }

    private <T> Task<T> leaveTask(Supplier<T> work) {
        Task<T> task = new Task<>(work);
        inbox.add(task);
        // The room may have emptied the inbox for the last time just before this task got there.
        if (closed && inbox.remove(task)) {
            task.refuse();
        }
        return task;
    }

    // From here on, only the thread of the room.

    private void run() {
        try {
            do {
                Task<?> task = inbox.poll(
                        Math.max(0, nextDeadline() - now()), TimeUnit.MILLISECONDS);
                if (task != null) {
                    task.run();
                }
                expireSeats();
                playAllies();
                updateSummary();
            } while (!seats.isEmpty() || !watchers.isEmpty());
        } catch (InterruptedException e) {
            // The server is closing.
        } finally {
            closed = true;
            seats.keySet().forEach(token -> lobby.unseated(token, this));
            lobby.closed(this);
            for (Task<?> task = inbox.poll(); task != null; task = inbox.poll()) {
                task.refuse();
            }
        }
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }

    private long nextDeadline() {
        long next = now() + 60_000;
        for (Seat seat : seats.values()) {
            if (seat.connections == 0) {
                next = Math.min(next, seat.waitsUntil);
            }
        }
        if (match.view().phase() == BattleView.Phase.FIGHTING) {
            for (long turn : allyTurns.values()) {
                next = Math.min(next, turn);
            }
        }
        return next;
    }

    private void expireSeats() {
        long now = now();
        List<String> gone = new ArrayList<>();
        seats.forEach((token, seat) -> {
            if (seat.connections == 0 && seat.waitsUntil <= now) {
                gone.add(token);
            }
        });
        gone.forEach(this::removeSeat);
    }

    private void removeSeat(String token) {
        Seat seat = seats.remove(token);
        if (seat == null) {
            return;
        }
        lobby.unseated(token, this);
        if (match.view().phase() == BattleView.Phase.FIGHTING
                && match.view().hero(seat.heroId).isPresent()) {
            play(new Move.Leave(seat.heroId));
            if (match.view().heroes().isEmpty()) {
                newMatch();
                broadcast(match.latest());
            }
        }
        tellPeople();
    }

    private void newMatch() {
        match = new Match(settings.dice(), lobby.newSeed(), settings.turnMillis(), now());
        allyTurns.clear();
        latestJson = match.latest().json();
        updateSummary();
    }

    private void callAllies() {
        int called = 0;
        for (String name : ALLY_NAMES) {
            if (called == allies) {
                return;
            }
            if (match.view().heroes().stream().noneMatch(h -> h.name().equalsIgnoreCase(name))) {
                int id = ++lastId;
                play(new Move.Join(id, name, ALLY_CLASSES.get(called % ALLY_CLASSES.size()), true));
                allyTurns.put(id, now() + ALLY_FIRST_TURN_MILLIS + 600L * called);
                called++;
            }
        }
    }

    private void playAllies() {
        for (int id : List.copyOf(allyTurns.keySet())) {
            HeroView ally = match.view().hero(id).orElse(null);
            if (match.view().phase() != BattleView.Phase.FIGHTING || ally == null
                    || !ally.alive()) {
                allyTurns.remove(id);
            } else if (allyTurns.get(id) <= now()) {
                play(new Move.Act(id, Companion.choose(ally)));
                allyTurns.put(id, now() + settings.turnMillis() + pace.between(200, 1_000));
            }
        }
    }

    private void play(Move move) {
        Moment moment = match.apply(move, now());
        broadcast(moment);
        lobby.countMove();
        if (moment.view().phase().over() && match.fullyRecorded()) {
            lobby.keep(match.replay(lobby.newCode(8)));
        }
    }

    private void broadcast(Moment moment) {
        latestJson = moment.json();
        watchers.keySet().forEach(watcher -> watcher.onMoment(moment, latestJson));
    }

    private void tellPeople() {
        int watching = 0;
        for (String token : watchers.values()) {
            if (!seats.containsKey(token)) {
                watching++;
            }
        }
        List<Integer> away =
                seats.values().stream().filter(s -> s.connections == 0).map(s -> s.heroId)
                        .sorted().toList();
        People now = new People(watching, away);
        if (!now.equals(people)) {
            people = now;
            watchers.keySet().forEach(watcher -> watcher.onPeople(now));
        }
    }

    private void updateSummary() {
        BattleView view = match.view();
        summary = new Summary(code, view.phase(), view.bossLife(), view.bossMaxLife(), view.heroes().size(),
                seats.size());
    }
}
