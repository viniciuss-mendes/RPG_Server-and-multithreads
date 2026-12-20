package rpg.room;

import java.io.Closeable;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.LongAdder;
import rpg.game.HeroClass;
import rpg.game.RefusedException;

/** The open rooms, who is in each one and the last battles. Safe for threads. */
public final class Lobby implements Closeable {

    public static final int MAX_ALLIES = 3;

    private static final int MAX_REPLAYS = 20;
    /** Without the characters that look like others. */
    private static final String LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

    /**
     * A person's place in a room.
     *
     * @param token the secret that proves whose place it is
     */
    public record Ticket(String token, Room room, int heroId) {}

    private final Settings settings;
    private final Map<String, Room> rooms = new ConcurrentHashMap<>();
    private final Map<String, Room> seats = new ConcurrentHashMap<>();
    private final Semaphore vacancies;
    private final SecureRandom random = new SecureRandom();
    private final LongAdder moves = new LongAdder();
    private final Deque<Replay> replays = new ArrayDeque<>();

    public Lobby(Settings settings) {
        this.settings = settings;
        vacancies = new Semaphore(settings.maxRooms());
    }

    public Settings settings() {
        return settings;
    }

    /** How many moves all the rooms have made. */
    public long moves() {
        return moves.sum();
    }

    /** The open rooms, with the fullest first. */
    public List<Room.Summary> rooms() {
        return rooms.values().stream()
                .map(Room::summary)
                .sorted(Comparator.comparing(Room.Summary::players).reversed()
                        .thenComparing(Room.Summary::code))
                .toList();
    }

    public Optional<Room> room(String code) {
        return Optional.ofNullable(rooms.get(code));
    }

    /** The room where the owner of the token has a place. */
    public Optional<Room> roomOf(String token) {
        return Optional.ofNullable(seats.get(token));
    }

    /** Opens a room and puts its first hero there. */
    public Ticket create(String oldToken, int allies, String name, HeroClass heroClass) {
        if (allies < 0 || allies > MAX_ALLIES) {
            throw new IllegalArgumentException("Allies");
        }
        if (!vacancies.tryAcquire()) {
            throw new RefusedException("O servidor está cheio de salas. Entre em uma delas.");
        }
        Room room;
        do {
            room = new Room(newCode(4), allies, this, settings);
        } while (rooms.putIfAbsent(room.code(), room) != null);
        // Its first task is this hero. If the hero is refused, the room closes by itself.
        room.start();
        return enter(oldToken, room, name, heroClass);
    }

    public Ticket join(String oldToken, String code, String name, HeroClass heroClass) {
        Room room = rooms.get(code);
        if (room == null) {
            throw new RefusedException("Essa sala não existe mais.");
        }
        return enter(oldToken, room, name, heroClass);
    }

    /** One place for each person: entering a room leaves the previous one. */
    private Ticket enter(String oldToken, Room room, String name, HeroClass heroClass) {
        Room previous = seats.get(oldToken);
        String token = previous == room ? oldToken : newCode(24);
        int heroId = room.join(token, name, heroClass);
        if (previous != null && previous != room) {
            previous.leave(oldToken);
        }
        return new Ticket(token, room, heroId);
    }

    /** The last battles, with the newest first. */
    public List<Replay> replays() {
        synchronized (replays) {
            return new ArrayList<>(replays);
        }
    }

    @Override
    public void close() {
        rooms.values().forEach(Room::stop);
    }

    // Called by the threads of the rooms.

    void seated(String token, Room room) {
        seats.put(token, room);
    }

    void unseated(String token, Room room) {
        seats.remove(token, room);
    }

    void closed(Room room) {
        if (rooms.remove(room.code(), room)) {
            vacancies.release();
        }
    }

    void countMove() {
        moves.increment();
    }

    void keep(Replay replay) {
        synchronized (replays) {
            replays.addFirst(replay);
            if (replays.size() > MAX_REPLAYS) {
                replays.removeLast();
            }
        }
    }

    long newSeed() {
        return random.nextLong();
    }

    String newCode(int length) {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < length; i++) {
            code.append(LETTERS.charAt(random.nextInt(LETTERS.length())));
        }
        return code.toString();
    }
}
