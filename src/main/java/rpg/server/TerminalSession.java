package rpg.server;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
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

/** The menus of one player in a terminal. Reads lines and turns them into moves. */
final class TerminalSession {

    private static final int MAX_LINE_BYTES = 200;
    private static final int IDLE_MILLIS = 10 * 60 * 1_000;

    private final Battle battle;
    private final InputStream in;
    private final Outbox out;
    private int heroId;

    TerminalSession(Battle battle, Socket socket) throws IOException {
        this.battle = battle;
        socket.setSoTimeout(IDLE_MILLIS);
        in = new BufferedInputStream(socket.getInputStream());
        out = new Outbox(socket);
    }

    void run() throws IOException {
        Battle.Listener listener = (view, news) -> news.forEach(line -> out.send("  * " + line));
        try {
            out.send("=== RPG: heróis contra o chefe ===");
            out.send("Digite \"sair\" quando quiser parar.");
            battle.listen(listener);
            String name = ask("Nome do seu herói:");
            while (true) {
                name = join(name);
                fight();
            }
        } catch (GoodbyeException e) {
            out.send("Até a próxima!");
        } finally {
            battle.ignore(listener);
            battle.leave(heroId);
            out.finish();
        }
    }

    /** Asks for the class, and for another name while the battle refuses this one. */
    private String join(String firstName) throws IOException {
        String name = firstName;
        HeroClass heroClass =
                choose("ESCOLHA SEU HERÓI", List.of(HeroClass.values()), TerminalSession::describe);
        while (true) {
            try {
                heroId = battle.join(name, heroClass);
                return name;
            } catch (RefusedException e) {
                out.send(e.getMessage());
                name = ask("Nome do seu herói:");
            }
        }
    }

    private void fight() throws IOException {
        while (true) {
            BattleView view = battle.view();
            Optional<HeroView> self = view.hero(heroId);
            if (view.phase() != BattleView.Phase.FIGHTING || self.isEmpty()) {
                ask("Aperte Enter para jogar de novo.");
                return;
            }
            HeroView hero = self.get();
            if (!hero.alive()) {
                ask("Seu herói caiu. Espere o fim da batalha e aperte Enter.");
                continue;
            }
            try {
                battle.act(heroId, chooseAction(view, hero));
                Thread.sleep(Battle.TURN_MILLIS);
            } catch (RefusedException e) {
                out.send(e.getMessage());
            } catch (InterruptedException e) {
                throw new GoodbyeException();
            }
        }
    }

    private Action chooseAction(BattleView view, HeroView hero) throws IOException {
        out.send("");
        out.send("CHEFE  vida " + view.bossLife() + "/" + Battle.BOSS_LIFE);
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
