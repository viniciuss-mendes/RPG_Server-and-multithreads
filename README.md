# RPG Server

[![CI](https://github.com/viniciuss-mendes/RPG_Server-and-multithreads/actions/workflows/ci.yml/badge.svg)](https://github.com/viniciuss-mendes/RPG_Server-and-multithreads/actions/workflows/ci.yml)

A multiplayer game in Java 25 where up to eight people fight the same boss at the same time, from the
browser or from a terminal. It is an exercise in **sockets and threads**: there is no framework and no
runtime dependency, only the JDK.

**[Watch a recorded battle](https://viniciuss-mendes.github.io/RPG_Server-and-multithreads/)**. To play, run
the server on your computer. The interface is in Portuguese.

![A battle with two people and two allies played by the server](docs/battle.png)

- **Rooms.** Open one, send its link to friends, or watch a battle without playing
- **Allies.** Up to three heroes played by the server, for when there is nobody else around
- **Replays.** The last 20 battles can be watched again, with pause, seeking and speed
- **Coming back.** Who loses the connection has 30 seconds to return to the same hero

<details>
<summary>The rooms, and the same game in a terminal</summary>

![The classes, the open rooms and the recent battles](docs/lobby.png)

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

Attack, cast a spell, change weapons or, on lucky turns, use a legendary sword. The boss heals, dodges and
strikes back at whoever attacks it. It gains 10,000 life for each hero, so a group does not win by numbers
alone: played by the server 4,000 times each, battles with one to four heroes were won 40%, 52%, 45% and 71% of
the time.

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

## Running it

You need a JDK, version 25 or later. Gradle is downloaded by the wrapper.

```bash
./gradlew installDist
./build/install/rpg-server/bin/rpg-server
```

Then open <http://localhost:8081>. To be two players on one computer, open a second window in private mode.

To play from a terminal, in the same rooms:

```bash
./build/install/rpg-server/bin/rpg-server client
```

On Windows, use `gradlew.bat` and `rpg-server.bat`.

The server only accepts players from this computer. To play over a local network, start it with the address
of the computer on that network, such as `rpg-server 192.168.0.10`. The others open
`http://192.168.0.10:8081` or run `rpg-server client 192.168.0.10`.

`./gradlew test` runs the tests, and `rpg-server --help` shows every option.

## How it is built

```mermaid
flowchart LR
    browser["Browser"] -- "moves: HTTP POST" --> web["WebServer"]
    web -- "news: server-sent events" --> browser
    terminal["Terminal client"] <-- "lines over TCP" --> tcp["TerminalServer"]
    web -- "tasks" --> inbox["Inbox of the room"]
    tcp -- "tasks" --> inbox
    inbox --> room["Room: one thread, one battle"]
    room -- "moments" --> queues["A queue for each person"]
```

```text
rpg.game     the rules: classes, weapons, spells and the battle. Knows nothing about networks or time
rpg.room     rooms, allies, replays and who is connected
rpg.server   the two ways in: a TCP server with menus, and a web server with a page
rpg          the program, the terminal client and the load test
```

**The server decides everything.** A player only says "attack" or "cast this spell". The damage, the luck
and the time between turns are worked out in `Battle`, so a modified client gains nothing.

**One thread owns each room.** Nobody else touches its state: the other threads leave a task in its inbox and
wait for the answer. The rules need no lock, everyone sees the moves in the same order, and a busy room does
not hold back the others.

**A battle is a seed and a list of moves.** The same seed gives the same dice, so a replay runs the rules
again instead of storing every state. A test compares each moment of 50 replays with what really happened.

**No one waits for the network.** News goes into a queue for each person. One whose connection is too slow is
disconnected, and gets the whole picture on coming back.

### Virtual threads, measured

Each room and each connection has its own thread, which keeps the code simple and used to be expensive.
`rpg-server load` fills a server with players over real connections and checks that no move is lost, repeated
or seen out of order. With 2,000 players in 500 rooms, plus 50 connections that never read:

| | Virtual threads | One system thread each |
| --- | --- | --- |
| Threads of the system | 21 | 2,562 |
| Answer to a move, median | 1.5 ms | 4.5 ms |
| Answer to a move, 99th percentile | 12.5 ms | 115.8 ms |
| Moves per second | 1,326 | 1,328 |
| Lost or repeated | 0 | 0 |

One run of 15 seconds each, with the server and the players on the same laptop with 8 cores. The moves per
second are the same because the turns of the game set the pace. To repeat it:

```bash
rpg-server --threads=virtual      # or platform
rpg-server load --rooms=500 --players=4 --seconds=15 --slow=50
```

### Safety

- Lines, forms, queues, rooms and connections have limits, and slow requests and idle terminals are cut.
- Each hero belongs to a random token, which browsers keep in an `HttpOnly` cookie. Forms sent by other sites
  are refused.
- Names are shown as text, never as HTML, and a Content Security Policy allows only the page's own scripts.
  Control characters are removed, so that a name cannot rewrite someone's terminal.

### Tests

The rules are tested with loaded dice, and hundreds of random battles check that they end and keep life and
mana within their limits. Rooms are tested with everyone moving at once, with a stuck room, with lost
connections and while closing. The servers are tested over real connections. CI runs everything on Linux and
Windows. The page itself has no automated tests.

## Limitations

- Rooms and replays are kept in memory. They end with the program.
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
| Threads changed the boss's life and the list of players without a lock | One thread owns each room, so there is nothing to lock |
| A message in the wrong format ended that player's thread | It is refused, and the game goes on |
| A letter typed in a menu closed the client | It asks again |
| The dragon's fire ignored magic strength, because of an integer division | It counts |
| The server closed when the boss fell | Another battle starts |

## License

The current code is under the [MIT License](LICENSE). The license does not cover the original code in
the first commit.
