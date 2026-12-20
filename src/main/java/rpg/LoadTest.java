package rpg;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.LongAdder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import rpg.game.HeroClass;

/**
 * Fills a server with players that use real connections, as a browser does: one that receives the
 * news and one that sends the moves. It measures the time of each move and checks that none was
 * lost, repeated or seen out of order.
 */
final class LoadTest {

    private static final Pattern NUMBER = Pattern.compile("\"number\":(\\d+)");
    private static final Pattern BOSS_LIFE = Pattern.compile("\"bossLife\":(\\d+)");
    private static final Pattern BLOW =
            Pattern.compile("\"type\":\"(BOSS_HURT|BOSS_HEAL|BOSS_GROWS|BOSS_SHRINKS)\",\"hero\":\\d+,\"with\":\"\\w*\","
                    + "\"amount\":(\\d+)");

    private final int port;
    private final int rooms;
    private final int playersPerRoom;
    private final int seconds;
    private final int slow;

    private final Collection<Long> answers = new ConcurrentLinkedQueue<>();
    private final Collection<Long> news = new ConcurrentLinkedQueue<>();
    private final Collection<String> problems = new ConcurrentLinkedQueue<>();
    private final LongAdder joins = new LongAdder();
    private final LongAdder turns = new LongAdder();
    private final LongAdder moments = new LongAdder();
    private volatile boolean measuring;
    private volatile boolean stopping;
    private volatile boolean closing;

    LoadTest(int port, int rooms, int playersPerRoom, int seconds, int slow) {
        this.port = port;
        this.rooms = rooms;
        this.playersPerRoom = playersPerRoom;
        this.seconds = seconds;
        this.slow = slow;
    }

    /** Returns 0 when nothing went wrong. */
    int run() throws Exception {
        Map<String, Long> before = status();
        int total = rooms * playersPerRoom;
        CountDownLatch playing = new CountDownLatch(total);
        List<Player> players = new ArrayList<>();
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < rooms; i++) {
            Player first = new Player("H0");
            first.join("");
            players.add(first);
            for (int j = 1; j < playersPerRoom; j++) {
                Player other = new Player("H" + j);
                other.join(first.room);
                players.add(other);
            }
        }
        for (Player player : players) {
            threads.add(Thread.startVirtualThread(() -> player.play(playing)));
            // About a thousand arrivals per second.
            Thread.sleep(1);
        }
        playing.await();
        List<Socket> stuck = new ArrayList<>();
        for (int i = 0; i < slow; i++) {
            stuck.add(neverReads(players.get(i % total).room));
        }

        long turnsBefore = turns.sum();
        long momentsBefore = moments.sum();
        measuring = true;
        Thread.sleep(seconds * 1_000L);
        measuring = false;
        long turnsMeasured = turns.sum() - turnsBefore;
        long momentsMeasured = moments.sum() - momentsBefore;
        Map<String, Long> during = status();

        stopping = true;
        for (Thread thread : threads) {
            thread.join();
        }
        long moves = status().get("moves") - before.get("moves");
        if (moves != joins.sum() + turns.sum()) {
            problems.add("The server made " + moves + " moves, but the players made "
                    + (joins.sum() + turns.sum()));
        }
        closing = true;
        for (Player player : players) {
            player.close();
        }
        for (Socket socket : stuck) {
            socket.close();
        }

        System.out.printf(Locale.ROOT, "%d rooms, %d players, %d slow readers, %d s%n", rooms, total, slow,
                seconds);
        System.out.printf(Locale.ROOT, "  turns            %,d (%,d per second)%n", turnsMeasured,
                turnsMeasured / seconds);
        System.out.printf(Locale.ROOT, "  news delivered   %,d (%,d per second)%n", momentsMeasured,
                momentsMeasured / seconds);
        System.out.println("  move answered    " + percentiles(answers));
        System.out.println("  news of the move " + percentiles(news));
        System.out.printf(Locale.ROOT, "  server           %d system threads, %d MB of heap%n",
                during.get("systemThreads"), during.get("heapMb"));
        System.out.println("  problems         " + problems.size());
        problems.stream().limit(10).forEach(problem -> System.out.println("    " + problem));
        return problems.isEmpty() && turnsMeasured > 0 ? 0 : 1;
    }

    private Map<String, Long> status() throws IOException {
        try (Connection connection = new Connection()) {
            String json = connection.send("GET", "/api/status", "", "").body;
            return Map.of(
                    "moves", number(json, Pattern.compile("\"moves\":(\\d+)")),
                    "systemThreads", number(json, Pattern.compile("\"systemThreads\":(\\d+)")),
                    "heapMb", number(json, Pattern.compile("\"heapMb\":(\\d+)")));
        }
    }

    /** A page that asks for the news and then stops listening. */
    private Socket neverReads(String room) throws IOException {
        Socket socket = new Socket();
        socket.setReceiveBufferSize(1_024);
        socket.connect(new InetSocketAddress("127.0.0.1", port));
        socket.getOutputStream().write(("GET /api/events?room=" + room
                + " HTTP/1.1\r\nHost: localhost\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        return socket;
    }

    private static String percentiles(Collection<Long> nanos) {
        long[] sorted = nanos.stream().mapToLong(Long::longValue).sorted().toArray();
        if (sorted.length == 0) {
            return "-";
        }
        double[] wanted = {50, 95, 99};
        StringBuilder text = new StringBuilder();
        for (double p : wanted) {
            int index = (int) Math.min(sorted.length - 1L, (long) (sorted.length * p / 100));
            text.append(String.format(Locale.ROOT, "p%.0f %.1f ms   ", p, sorted[index] / 1e6));
        }
        return text + String.format(Locale.ROOT, "max %.1f ms", sorted[sorted.length - 1] / 1e6);
    }

    private static long number(String json, Pattern pattern) {
        Matcher matcher = pattern.matcher(json);
        if (!matcher.find()) {
            throw new IllegalStateException("Unexpected answer: " + json);
        }
        return Long.parseLong(matcher.group(1));
    }

    private final class Player {
        private final String name;
        private final HeroClass heroClass =
                HeroClass.values()[ThreadLocalRandom.current().nextInt(HeroClass.values().length)];
        private final Connection moves = new Connection();
        private Connection events;
        private String cookie = "";
        private String room;
        private volatile long hero;
        private volatile long sentAt;
        private volatile long turnMillis;
        private int lastNumber = -1;
        private long bossLife;

        Player(String name) throws IOException {
            this.name = name;
        }

        /** Returns whether the server accepted the hero. */
        boolean join(String code) throws IOException {
            Answer answer = moves.send("POST", "/api/heroes", cookie,
                    "name=" + name + "&class=" + heroClass + "&room=" + code);
            if (answer.status != 201) {
                return false;
            }
            joins.increment();
            hero = number(answer.body, Pattern.compile("\"id\":(\\d+)"));
            Matcher matcher = Pattern.compile("\"room\":\"(\\w+)\"").matcher(answer.body);
            if (matcher.find()) {
                room = matcher.group(1);
            }
            if (answer.cookie != null) {
                cookie = answer.cookie;
            }
            return true;
        }

        void play(CountDownLatch playing) {
            boolean counted = false;
            try {
                events = new Connection();
                events.socket.setSoTimeout(30_000);
                InputStream stream = events.open("/api/events?room=" + room, cookie);
                receive(line(stream), line(stream)); // event: hello, and its data
                Thread.startVirtualThread(() -> listen(stream));
                playing.countDown();
                counted = true;
                playing.await();
                // Real players do not move all at the same instant.
                Thread.sleep(ThreadLocalRandom.current().nextLong(turnMillis + 1));
                while (!stopping) {
                    turn();
                }
            } catch (IOException | InterruptedException e) {
                problems.add(name + " in " + room + ": " + e);
            } finally {
                if (!counted) {
                    playing.countDown();
                }
            }
        }

        private void turn() throws IOException, InterruptedException {
            long start = System.nanoTime();
            sentAt = start;
            Answer answer = moves.send("POST", "/api/actions", cookie, "action=attack");
            long took = System.nanoTime() - start;
            if (answer.status == 200) {
                turns.increment();
                if (measuring) {
                    answers.add(took);
                }
            } else if (answer.status != 409) {
                problems.add("Status " + answer.status + ": " + answer.body);
            } else if (answer.body.contains("Escolha um herói")) {
                // The battle ended. The first to ask starts the next one.
                join(room);
            }
            Thread.sleep(turnMillis + 1);
        }

        private void listen(InputStream stream) {
            try {
                while (true) {
                    String line = line(stream);
                    if (line.startsWith("data: {\"number\"")) {
                        receive("", line);
                    }
                }
            } catch (IOException e) {
                if (!closing) {
                    problems.add("News of " + room + " stopped: " + e);
                }
            }
        }

        private void receive(String event, String data) {
            long now = System.nanoTime();
            int number = (int) number(data, NUMBER);
            long life = number(data, BOSS_LIFE);
            if (event.contains("hello")) {
                turnMillis = number(data, Pattern.compile("\"turnMillis\":(\\d+)"));
            } else {
                moments.increment();
                long expected = number == 1 ? 10_000 : bossLife;
                Matcher blow = BLOW.matcher(data);
                while (blow.find()) {
                    long amount = Long.parseLong(blow.group(2));
                    expected += blow.group(1).matches("BOSS_HURT|BOSS_SHRINKS") ? -amount : amount;
                }
                if (number != 1 && number != lastNumber + 1) {
                    problems.add("Move " + number + " came after " + lastNumber + " in " + room);
                } else if (life != expected) {
                    problems.add("The boss has " + life + " instead of " + expected + " in " + room);
                }
                long sent = sentAt;
                if (sent != 0 && data.contains("\"with\":") && data.contains("\"hero\":" + hero + ",")
                        && !data.contains("\"type\":\"JOIN\"")) {
                    sentAt = 0;
                    if (measuring) {
                        news.add(now - sent);
                    }
                }
            }
            lastNumber = number;
            bossLife = life;
        }

        void close() throws IOException {
            moves.close();
            if (events != null) {
                events.close();
            }
        }
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        for (int b = in.read(); b != '\n'; b = in.read()) {
            if (b < 0) {
                throw new EOFException("The connection closed");
            }
            if (b != '\r') {
                line.write(b);
            }
        }
        return line.toString(StandardCharsets.UTF_8);
    }

    private record Answer(int status, String cookie, String body) {}

    /** Just enough HTTP to hold thousands of connections in one program. */
    private final class Connection implements AutoCloseable {
        private final Socket socket = new Socket("127.0.0.1", port);
        private final InputStream in = new BufferedInputStream(socket.getInputStream());

        Connection() throws IOException {
            socket.setTcpNoDelay(true);
        }

        Answer send(String method, String path, String cookie, String form) throws IOException {
            request(method, path, cookie, form);
            int status = Integer.parseInt(line(in).split(" ")[1]);
            String newCookie = null;
            int length = 0;
            for (String header = line(in); !header.isEmpty(); header = line(in)) {
                String lower = header.toLowerCase(Locale.ROOT);
                if (lower.startsWith("content-length:")) {
                    length = Integer.parseInt(header.substring(15).strip());
                } else if (lower.startsWith("set-cookie:")) {
                    newCookie = header.substring(11).split(";")[0].strip();
                }
            }
            return new Answer(status, newCookie,
                    new String(in.readNBytes(length), StandardCharsets.UTF_8));
        }

        /** Asks for an answer that never ends. */
        InputStream open(String path, String cookie) throws IOException {
            request("GET", path, cookie, "");
            String status = line(in);
            if (!status.contains(" 200 ")) {
                throw new IOException(path + ": " + status);
            }
            while (!line(in).isEmpty()) {
                // The headers do not matter here.
            }
            return new Chunks(in);
        }

        private void request(String method, String path, String cookie, String form)
                throws IOException {
            socket.getOutputStream().write((method + " " + path + " HTTP/1.1\r\nHost: localhost\r\n"
                    + "Cookie: " + cookie + "\r\nContent-Length: " + form.length() + "\r\n\r\n"
                    + form).getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }

    /** Removes the sizes that HTTP puts between the pieces of an answer without a length. */
    private static final class Chunks extends InputStream {
        private final InputStream in;
        private int left;

        Chunks(InputStream in) {
            this.in = in;
        }

        @Override
        public int read() throws IOException {
            if (left == 0) {
                String size = line(in);
                left = Integer.parseInt(size.isEmpty() ? line(in) : size, 16);
                if (left == 0) {
                    return -1;
                }
            }
            left--;
            return in.read();
        }
    }
}
