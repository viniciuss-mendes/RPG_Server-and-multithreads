package rpg.server;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import rpg.game.Action;
import rpg.game.Battle;
import rpg.game.HeroClass;
import rpg.game.RefusedException;
import rpg.game.Spell;
import rpg.game.Weapon;
import rpg.room.Json;
import rpg.room.Lobby;
import rpg.room.Moment;
import rpg.room.People;
import rpg.room.Replay;
import rpg.room.Room;
import rpg.room.Watcher;

/**
 * The rooms in the browser. Moves arrive as forms, and what happens goes out as server-sent events,
 * each page on a thread of its own.
 */
public final class WebServer implements Closeable {

    private static final int MAX_FORM_BYTES = 1_000;
    private static final int MAX_STREAMS = 5_000;
    private static final int MAX_WAITING = 200;
    private static final String COOKIE = "rpg_hero";
    private static final String PAGE_POLICY =
            "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self';"
                    + " connect-src 'self'; base-uri 'none'; form-action 'none';"
                    + " frame-ancestors 'none'";

    private static final Map<String, String> TYPES =
            Map.of(
                    "html", "text/html; charset=utf-8",
                    "js", "text/javascript; charset=utf-8",
                    "css", "text/css; charset=utf-8",
                    "svg", "image/svg+xml");

    static {
        // Limits of the HTTP server of the JDK, which by default has none. They can only be given as
        // system properties, before the first server is created.
        property("jdk.httpserver.maxConnections", "12000");
        // Seconds for a request to arrive whole, so that a slow one does not hold a connection.
        property("sun.net.httpserver.maxReqTime", "10");
        property("sun.net.httpserver.maxIdleConnections", "6000");
        // Without this, small answers wait for the acknowledgement of the previous packet.
        property("sun.net.httpserver.nodelay", "true");
    }

    private static void property(String name, String value) {
        if (System.getProperty(name) == null) {
            System.setProperty(name, value);
        }
    }

    private final Lobby lobby;
    private final HttpServer server;
    private final ExecutorService threads;
    private final Semaphore streams;
    private final int maxStreams;

    /**
     * @param port the port, or 0 for any that is free
     */
    public WebServer(Lobby lobby, InetAddress address, int port) throws IOException {
        this(lobby, address, port, MAX_STREAMS);
    }

    WebServer(Lobby lobby, InetAddress address, int port, int maxStreams) throws IOException {
        this.lobby = lobby;
        this.maxStreams = maxStreams;
        streams = new Semaphore(maxStreams);
        // Never a pool: a page that is too slow has its thread interrupted, and a thread that was
        // used again could already be serving someone else.
        threads = Executors.newThreadPerTaskExecutor(lobby.settings().threads());
        // The default queue has 50 places, and people who arrive together would be turned away.
        server = HttpServer.create(new InetSocketAddress(address, port), 1_000);
        server.setExecutor(threads);
        server.createContext("/", this::handle);
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public void start() {
        server.start();
    }

    @Override
    public void close() {
        server.stop(0);
        threads.shutdownNow();
    }

    private void handle(HttpExchange http) throws IOException {
        try (http) {
            String method = http.getRequestMethod();
            String route = method + " " + http.getRequestURI().getPath();
            try {
                if (method.equals("POST")) {
                    refuseOtherSites(http);
                }
                switch (route) {
                    case "GET /api/classes" -> sendJson(http, 200, Catalog.classes());
                    case "GET /api/lobby" -> sendJson(http, 200, lobbyNow(http));
                    case "GET /api/status" -> sendJson(http, 200, status());
                    case "GET /api/events" -> stream(http);
                    case "GET /api/replay" -> replay(http);
                    case "POST /api/heroes" -> join(http);
                    case "POST /api/actions" -> act(http);
                    case "POST /api/leave" -> leave(http);
                    default -> sendFile(http, route);
                }
            } catch (RefusedException e) {
                sendJson(http, 409, Map.of("error", e.getMessage()));
            } catch (IllegalArgumentException e) {
                sendJson(http, 400, Map.of("error", "Pedido inválido."));
            }
        }
    }

    /** Any page on the internet can send a form to this computer. Browsers say where it is from. */
    private static void refuseOtherSites(HttpExchange http) {
        String origin = http.getRequestHeaders().getFirst("Origin");
        String host = http.getRequestHeaders().getFirst("Host");
        if (origin != null && !origin.equals("http://" + host)
                && !origin.equals("https://" + host)) {
            throw new IllegalArgumentException("Another site");
        }
    }

    private Map<String, Object> lobbyNow(HttpExchange http) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("rooms", lobby.rooms().stream().limit(50).map(room -> Map.of(
                "code", room.code(),
                "phase", room.phase(),
                "bossLife", room.bossLife(),
                "bossMaxLife", room.bossMaxLife(),
                "heroes", room.heroes(),
                "maxHeroes", Battle.MAX_HEROES)).toList());
        json.put("replays", lobby.replays().stream().map(Replay::summary).toList());
        json.put("yours", lobby.roomOf(token(http)).map(Room::code).orElse(null));
        return json;
    }

    /** What the load test and a curious visitor want to know about the threads. */
    private Map<String, Object> status() {
        Runtime runtime = Runtime.getRuntime();
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("rooms", lobby.rooms().size());
        json.put("pages", maxStreams - streams.availablePermits());
        json.put("moves", lobby.moves());
        // Virtual threads are not counted here.
        json.put("systemThreads", ManagementFactory.getThreadMXBean().getThreadCount());
        json.put("heapMb", (runtime.totalMemory() - runtime.freeMemory()) >> 20);
        return json;
    }

    private void replay(HttpExchange http) throws IOException {
        String id = query(http).getOrDefault("id", "");
        for (Replay replay : lobby.replays()) {
            if (replay.id().equals(id)) {
                send(http, 200, "application/json; charset=utf-8",
                        replay.json().getBytes(StandardCharsets.UTF_8));
                return;
            }
        }
        sendJson(http, 404, Map.of("error", "Essa batalha não está mais guardada."));
    }

    private void join(HttpExchange http) throws IOException {
        Map<String, String> form = readForm(http);
        HeroClass heroClass = HeroClass.valueOf(form.getOrDefault("class", ""));
        String name = form.getOrDefault("name", "");
        String code = form.getOrDefault("room", "");
        Lobby.Ticket ticket =
                code.isEmpty()
                        ? lobby.create(token(http),
                                Integer.parseInt(form.getOrDefault("allies", "0")), name, heroClass)
                        : lobby.join(token(http), code, name, heroClass);
        http.getResponseHeaders()
                .add("Set-Cookie",
                        COOKIE + "=" + ticket.token() + "; Path=/; HttpOnly; SameSite=Strict");
        sendJson(http, 201, Map.of("id", ticket.heroId(), "room", ticket.room().code()));
    }

    private void act(HttpExchange http) throws IOException {
        Map<String, String> form = readForm(http);
        String option = form.getOrDefault("option", "");
        Action action =
                switch (form.getOrDefault("action", "")) {
                    case "attack" -> new Action.Attack();
                    case "cast" -> new Action.Cast(Spell.valueOf(option));
                    case "equip" -> new Action.Equip(Weapon.valueOf(option));
                    case "legendary" -> new Action.Legendary();
                    default -> throw new IllegalArgumentException();
                };
        String token = token(http);
        Room room = lobby.roomOf(token)
                .orElseThrow(() -> new RefusedException("Entre em uma sala para jogar."));
        room.act(token, action);
        sendJson(http, 200, Map.of());
    }

    private void leave(HttpExchange http) throws IOException {
        String token = token(http);
        lobby.roomOf(token).ifPresent(room -> room.leave(token));
        sendJson(http, 200, Map.of());
    }

    /** Leaves what happens in a queue, ready to be sent. The room calls it and must not wait. */
    private static final class Page implements Watcher {
        private final BlockingQueue<String> waiting = new LinkedBlockingQueue<>(MAX_WAITING);
        private final Thread writer = Thread.currentThread();
        private final long turnMillis;

        Page(long turnMillis) {
            this.turnMillis = turnMillis;
        }

        @Override
        public void onWelcome(Room.Welcome welcome) {
            push("event: hello\ndata: {\"you\":" + welcome.heroId() + ",\"turnMillis\":" + turnMillis
                    + ",\"people\":"
                    + describe(welcome.people()) + ",\"moment\":" + welcome.json() + "}\n\n");
        }

        @Override
        public void onMoment(Moment moment, String json) {
            push("data: " + json + "\n\n");
        }

        @Override
        public void onPeople(People people) {
            push("event: people\ndata: " + describe(people) + "\n\n");
        }

        private void push(String event) {
            if (!waiting.offer(event)) {
                // Too far behind. The browser connects again and gets the whole picture.
                writer.interrupt();
            }
        }

        private static String describe(People people) {
            return Json.write(Map.of("watching", people.watching(), "away", people.away()));
        }
    }

    /** Sends a room as it is now and after each change, until the page closes. */
    private void stream(HttpExchange http) throws IOException {
        Room room = lobby.room(query(http).getOrDefault("room", "")).orElse(null);
        if (room == null) {
            sendJson(http, 404, Map.of("error", "Essa sala não existe mais."));
            return;
        }
        if (!streams.tryAcquire()) {
            sendJson(http, 503, Map.of("error", "O servidor está cheio."));
            return;
        }
        Page page = new Page(lobby.settings().turnMillis());
        try {
            room.watch(token(http), page);
            http.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
            http.getResponseHeaders().set("Cache-Control", "no-store");
            http.sendResponseHeaders(200, 0);
            OutputStream out = http.getResponseBody();
            while (true) {
                // Without news, a comment finds out whether the page is still there.
                String event = page.waiting.poll(2, TimeUnit.SECONDS);
                out.write((event == null ? ":\n\n" : event).getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
        } catch (InterruptedException e) {
            // Closing, or the page was too slow.
        } finally {
            room.unwatch(page);
            streams.release();
        }
    }

    private static String token(HttpExchange http) {
        return http.getRequestHeaders().getOrDefault("Cookie", List.of()).stream()
                .flatMap(header -> Arrays.stream(header.split(";")))
                .map(String::strip)
                .filter(cookie -> cookie.startsWith(COOKIE + "="))
                .map(cookie -> cookie.substring(COOKIE.length() + 1))
                .findFirst()
                .orElse("");
    }

    private static Map<String, String> query(HttpExchange http) {
        String query = http.getRequestURI().getRawQuery();
        return query == null ? Map.of() : decode(query);
    }

    private static Map<String, String> readForm(HttpExchange http) throws IOException {
        byte[] body = http.getRequestBody().readNBytes(MAX_FORM_BYTES + 1);
        if (body.length > MAX_FORM_BYTES) {
            throw new IllegalArgumentException("Form too long");
        }
        return decode(new String(body, StandardCharsets.UTF_8));
    }

    private static Map<String, String> decode(String pairs) {
        Map<String, String> form = new HashMap<>();
        for (String pair : pairs.split("&")) {
            String[] parts = pair.split("=", 2);
            if (parts.length == 2) {
                form.put(parts[0], URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
            }
        }
        return form;
    }

    /** Only the files of the list, so no path can reach anything else. */
    private static void sendFile(HttpExchange http, String route) throws IOException {
        String file = route.equals("GET /") ? "index.html" : route.replace("GET /", "");
        if (!PageFiles.NAMES.contains(file)) {
            sendJson(http, 404, Map.of("error", "Não encontrado."));
            return;
        }
        http.getResponseHeaders().set("Content-Security-Policy", PAGE_POLICY);
        send(http, 200, TYPES.get(file.substring(file.indexOf('.') + 1)), PageFiles.read(file));
    }

    private static void sendJson(HttpExchange http, int status, Object body) throws IOException {
        send(http, status, "application/json; charset=utf-8",
                Json.write(body).getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange http, int status, String type, byte[] body)
            throws IOException {
        http.getResponseHeaders().set("Content-Type", type);
        http.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        http.getResponseHeaders().set("Cache-Control", "no-store");
        http.sendResponseHeaders(status, body.length);
        http.getResponseBody().write(body);
    }
}
