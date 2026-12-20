package rpg.server;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import rpg.game.Action;
import rpg.game.Battle;
import rpg.game.BattleView;
import rpg.game.HeroClass;
import rpg.game.HeroView;
import rpg.game.RefusedException;
import rpg.game.Spell;
import rpg.game.Weapon;
import rpg.room.Lobby;
import rpg.room.Moment;
import rpg.room.Room;
import rpg.room.Watcher;

/** The menus of one person in a terminal. Reads lines and turns them into moves. */
final class TerminalSession {

    private static final int MAX_LINE_BYTES = 200;
    private static final int IDLE_MILLIS = 10 * 60 * 1_000;
    private static final int MAX_LISTED_ROOMS = 7;

    private final Lobby lobby;
    private final InputStream in;
    private final Outbox out;
    private String name = "";
    private String token = "";
    private Room room;
    private Screen screen;

    /** Prints what happens in a room. The room calls it, so it only leaves lines in a queue. */
    private final class Screen implements Watcher {
        volatile int heroId;
        volatile BattleView view;

        @Override
        public void onWelcome(Room.Welcome welcome) {
            heroId = welcome.heroId();
            view = welcome.moment().view();
        }

        @Override
        public void onMoment(Moment moment, String json) {
            view = moment.view();
            moment.events().forEach(event -> out.send("  * " + event.text()));
        }
    }

    TerminalSession(Lobby lobby, Socket socket) throws IOException {
        this.lobby = lobby;
        socket.setSoTimeout(IDLE_MILLIS);
        in = new BufferedInputStream(socket.getInputStream());
        out = new Outbox(socket, lobby.settings().threads());
    }

    void run() throws IOException {
        try {
            out.send("=== RPG: heróis contra o chefe ===");
            out.send("Digite \"sair\" quando quiser parar.");
            name = ask("Nome do seu herói (ou \"voltar CÓDIGO\", se a conexão caiu):");
            if (name.toLowerCase(Locale.ROOT).startsWith("voltar ")) {
                comeBack(name.substring(7).strip().toUpperCase(Locale.ROOT));
            }
            while (true) {
                if (room == null) {
                    chooseRoom();
                } else {
                    fight();
                }
            }
        } catch (GoodbyeException e) {
            leaveRoom();
            out.send("Até a próxima!");
        } finally {
            // After a lost connection, the room still keeps the place for a while.
            stopWatching();
            out.finish();
        }
    }

    private void comeBack(String code) throws IOException {
        Optional<Room> previous = lobby.roomOf(code);
        if (previous.isPresent()) {
            token = code;
            out.send("De volta à sala " + previous.get().code() + ".");
            watch(previous.get());
        } else {
            out.send("Esse código não vale mais.");
            name = ask("Nome do seu herói:");
        }
    }

    private void chooseRoom() throws IOException {
        List<Room.Summary> open = lobby.rooms().stream().limit(MAX_LISTED_ROOMS).toList();
        List<String> options = new ArrayList<>();
        options.add("Nova sala, com dois aliados do servidor");
        options.add("Nova sala vazia");
        for (Room.Summary other : open) {
            options.add("Sala " + other.code() + " - " + other.heroes() + " de "
                    + Battle.MAX_HEROES + " heróis, chefe com " + other.bossLife() + " de vida");
        }
        int option = options.indexOf(choose("SALAS", options, Function.identity()));
        if (option < 2) {
            join("", option == 0 ? 2 : 0);
        } else {
            join(open.get(option - 2).code(), 0);
        }
    }

    /**
     * Asks for the class, and for another name while the room refuses this one.
     *
     * @param code the room, or an empty text for a new one
     */
    private void join(String code, int allies) throws IOException {
        HeroClass heroClass =
                choose("ESCOLHA SEU HERÓI", List.of(HeroClass.values()), TerminalSession::describe);
        while (true) {
            try {
                Lobby.Ticket ticket =
                        code.isEmpty()
                                ? lobby.create(token, allies, name, heroClass)
                                : lobby.join(token, code, name, heroClass);
                token = ticket.token();
                watch(ticket.room());
                out.send(name + " (" + heroClass.label() + ") entrou na sala "
                        + ticket.room().code() + ".");
                out.send("Se a conexão cair, volte com: voltar " + token);
                return;
            } catch (RefusedException e) {
                out.send(e.getMessage());
                String other = ask("Outro nome (ou Enter para ver as salas):");
                if (other.isEmpty()) {
                    leaveRoom();
                    return;
                }
                name = other;
            }
        }
    }

    private void watch(Room next) {
        stopWatching();
        screen = new Screen();
        room = next;
        room.watch(token, screen);
    }

    private void stopWatching() {
        if (screen != null) {
            room.unwatch(screen);
            screen = null;
        }
    }

    private void leaveRoom() {
        stopWatching();
        if (room != null) {
            room.leave(token);
            room = null;
        }
    }

    private void fight() throws IOException {
        while (true) {
            BattleView view = screen.view;
            Optional<HeroView> self = view.hero(screen.heroId);
            if (view.phase() != BattleView.Phase.FIGHTING || self.isEmpty()) {
                String answer = ask("Enter para jogar de novo aqui, ou \"salas\" para trocar:");
                if (answer.equalsIgnoreCase("salas")) {
                    leaveRoom();
                } else {
                    if (name.toLowerCase(Locale.ROOT).startsWith("voltar ")) {
                        name = ask("Nome do seu herói:");
                    }
                    join(room.code(), 0);
                }
                return;
            }
            HeroView hero = self.get();
            if (!hero.alive()) {
                ask("Seu herói caiu. Espere o fim da batalha e aperte Enter.");
                continue;
            }
            try {
                room.act(token, chooseAction(view, hero));
                Thread.sleep(lobby.settings().turnMillis());
            } catch (RefusedException e) {
                out.send(e.getMessage());
            } catch (InterruptedException e) {
                throw new GoodbyeException();
            }
        }
    }

    private Action chooseAction(BattleView view, HeroView hero) throws IOException {
        out.send("");
        out.send("CHEFE  vida " + view.bossLife() + "/" + view.bossMaxLife());
        out.send(
                hero.name() + "  vida " + hero.life() + "/" + hero.heroClass().life() + "  mana "
                        + hero.mana() + "/" + hero.heroClass().mana() + "  arma "
                        + hero.weapon().label());
        out.send("1) Atacar  2) Magia  3) Trocar de arma"
                + (hero.legendaryReady() ? "  4) VOTO SOLENE DE BUL-KATHOS!" : ""));
        while (true) {
            switch (ask("Sua ação:")) {
                case "1" -> {
                    return new Action.Attack();
                }
                case "2" -> {
                    return new Action.Cast(
                            choose("MAGIAS", hero.heroClass().spells(), TerminalSession::describe));
                }
                case "3" -> {
                    return new Action.Equip(
                            choose("ARMAS", hero.heroClass().weapons(), TerminalSession::describe));
                }
                case "4" -> {
                    return new Action.Legendary();
                }
                default -> out.send("Digite o número de uma das ações.");
            }
        }
    }

    private <T> T choose(String title, List<T> options, Function<T, String> label)
            throws IOException {
        out.send("");
        out.send(title);
        for (int i = 0; i < options.size(); i++) {
            out.send("  " + (i + 1) + ") " + label.apply(options.get(i)));
        }
        while (true) {
            String typed = ask("Número:");
            if (typed.matches("[1-9]") && Integer.parseInt(typed) <= options.size()) {
                return options.get(Integer.parseInt(typed) - 1);
            }
            out.send("Digite um número de 1 a " + options.size() + ".");
        }
    }

    private static String describe(HeroClass c) {
        return c.label() + " - vida " + c.life() + ", mana " + c.mana() + ", força " + c.strength()
                + ", magia " + c.magic() + ", armadura " + c.armor() + ", resistência "
                + c.resistance() + ", agilidade " + c.agility();
    }

    private static String describe(Weapon w) {
        return w.label() + " - dano de " + w.minDamage() + " a " + w.maxDamage();
    }

    private static String describe(Spell s) {
        return s.label() + " - " + (s.healing() ? "cura " : "dano ") + s.power() + ", custa "
                + s.cost() + " de mana";
    }

    private String ask(String question) throws IOException {
        out.send(question);
        String line = readLine().strip();
        if (line.equalsIgnoreCase("sair")) {
            throw new GoodbyeException();
        }
        return line;
    }

    /** Reads a line of limited size, so that nobody can fill the memory with one that never ends. */
    private String readLine() throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        for (int b = in.read(); b != '\n'; b = in.read()) {
            if (b < 0) {
                throw new EOFException();
            }
            if (line.size() == MAX_LINE_BYTES) {
                throw new IOException("Line too long");
            }
            line.write(b);
        }
        return line.toString(StandardCharsets.UTF_8);
    }

    /** The player asked to leave. */
    private static final class GoodbyeException extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }
}
