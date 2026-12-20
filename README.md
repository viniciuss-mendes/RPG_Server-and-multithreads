# RPG Server

[![CI](https://github.com/viniciuss-mendes/RPG_Server-and-multithreads/actions/workflows/ci.yml/badge.svg)](https://github.com/viniciuss-mendes/RPG_Server-and-multithreads/actions/workflows/ci.yml)

A multiplayer game in Java 17 where everyone fights the same boss at the same time, from the browser or
from a terminal. It is an exercise in **sockets and threads**: there is no framework and no runtime
dependency, only the JDK.

The interface is in Portuguese.

![A battle with three heroes, seen by one of them](docs/battle.png)

<details>
<summary>Choosing a hero, and the same game in a terminal</summary>

![The eight classes, with their attributes](docs/classes.png)

```text
CHEFE  vida 9090/10000
Carla  vida 2500/2500  mana 20/20  arma Cajado
1) Atacar  2) Magia  3) Trocar de arma  4) VOTO SOLENE DE BUL-KATHOS!
Sua ação:
  * Ana causou 268 de dano com Cajado.
  * O chefe recuperou 647 de vida.
  * O chefe anulou parte da magia de Ana.
```

</details>

## The game

- Eight classes, each with its own attributes, weapons and spells
- One boss with 10,000 life, which heals, dodges and strikes back at whoever attacks it
- Attack, cast a spell, change weapons or, on lucky turns, use a legendary sword
- Every player sees every move as it happens
- The battle ends when the boss or all the heroes fall, and the next hero to enter starts another

| Class | Life | Mana | Good at |
| --- | --- | --- | --- |
| Guerreiro (warrior) | 4000 | 30 | Weapons and armor |
| Ladrão (thief) | 2800 | 50 | Dodging, with the widest choice of weapons |
| Mago (mage) | 2500 | 100 | Magic, with six spells, two of them for healing |
| Paladino (paladin) | 3200 | 80 | A bit of everything, healing included |
| Animal | 3200 | 30 | Armor and the Bio spell |
| Troll | 2800 | 20 | Strength and armor |
| Dragão (dragon) | 3000 | 40 | Strength and a powerful fire spell |
| Zumbi (zombie) | 2500 | 20 | Resisting magic |

Up to 32 heroes fight at once.

## Running it

You need a JDK, version 17 or later. Gradle is downloaded by the wrapper.

```bash
./gradlew installDist
./build/install/rpg-server/bin/rpg-server
```

Then open <http://localhost:8081>. To be two players on one computer, open a second window in private
mode.

To play from a terminal, against the same boss:

```bash
./build/install/rpg-server/bin/rpg-server client
```

On Windows, use `gradlew.bat` and `rpg-server.bat`.

The server only accepts players from this computer. To play over a local network, start it with the
address of the computer on that network, such as `rpg-server 192.168.0.10`. The others open
`http://192.168.0.10:8081` or run `rpg-server client 192.168.0.10`.

Run the tests with `./gradlew test`.

## How it is built

```mermaid
flowchart LR
    browser["Browser"] -- "moves: HTTP POST" --> web["WebServer"]
    web -- "news: server-sent events" --> browser
    terminal["Terminal client"] <-- "lines over TCP" --> tcp["TerminalServer"]
    web --> battle["Battle: rules and state, one lock"]
    tcp --> battle
```

```text
rpg.game     the rules: classes, weapons, spells and the battle. Knows nothing about networks
rpg.server   the two ways in: a TCP server with menus, and a web server with a page
rpg          the program and the terminal client
```

**The server decides everything.** A player only says "attack" or "cast this spell". The damage, the
luck and the time between turns are worked out in `Battle`, so a modified client gains nothing.

### Threads

| Thread | What it does |
| --- | --- |
| One that accepts connections | Waits for players on the TCP port |
| One reader for each terminal player | Waits for what the player types |
| One writer for each terminal player | Sends lines from a queue |
| One for each open page | Waits for news and sends it to the browser |

- **One lock guards the battle.** A turn changes the boss and the hero together, so no hit is lost and
  nobody sees half a turn.
- **No one waits for the network while holding the lock.** News goes into a queue for each player. One
  whose connection is too slow is disconnected instead of holding back the others.
- **What leaves the lock cannot change.** Other threads receive immutable copies of the state.

### Safety

- Lines, forms, queues and the number of connections have limits, and idle terminals are disconnected.
- Each browser hero belongs to a random token in an `HttpOnly` cookie.
- Names are shown as text, never as HTML, and a Content Security Policy allows only the page's own
  script. Control characters are removed, so that a name cannot rewrite someone's terminal.

### Tests

The rules are tested with loaded dice, and hundreds of random battles check that they end and keep life
and mana within their limits. In another test, 16 threads attack at once and the boss must lose exactly
the sum of the hits. The servers are tested over real connections. CI runs everything on Linux and
Windows.

## Limitations

- There is one battle for the whole server, kept in memory. It ends with the program.
- There is no encryption and there are no accounts. Use it on your computer or on a network you trust.

## History and credits

**Current version (2026):** [Vinicius Silva Mendes](https://github.com/viniciuss-mendes), who rewrote the
server, the rules and the terminal client, and added the web page.

**Original version (2022):** **Lucas Bottrel Lopes de Moura** and **Vinicius Silva Mendes**. The classes,
weapons, spells and boss come from it. It also had a game for three players on one keyboard, in Java and
in C++. All of it is still in the
[first commit](https://github.com/viniciuss-mendes/RPG_Server-and-multithreads/tree/242174c).

The rewrite fixed, among others, these problems of the original:

| Original | Now |
| --- | --- |
| Each client told the server how much damage it did, so anyone could send a winning number | The server works it out |
| Threads changed the boss's life and the list of players without a lock | One lock guards the battle |
| A message in the wrong format ended that player's thread | It is refused, and the game goes on |
| A letter typed in a menu closed the client | It asks again |
| The dragon's fire ignored magic strength, because of an integer division | It counts |
| The server closed when the boss fell | Another battle starts |

## License

The current code is under the [MIT License](LICENSE). The license does not cover the original code in
the first commit.
