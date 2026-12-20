package rpg;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import rpg.game.HeroClass;
import rpg.room.Json;
import rpg.room.Replay;
import rpg.room.Simulation;
import rpg.server.Catalog;
import rpg.server.PageFiles;

/** Writes the page with one recorded battle, to be published where there is no server. */
final class Site {

    /** A battle that is long enough, has losses and ends well. */
    static final long SEED = 7;

    private Site() {}

    static Replay battle() {
        return Simulation.play(
                SEED,
                List.of(
                        Map.entry("Ana", HeroClass.MAGO),
                        Map.entry("Bruno", HeroClass.GUERREIRO),
                        Map.entry("Carla", HeroClass.DRAGAO),
                        Map.entry("Davi", HeroClass.LADRAO)));
    }

    static void write(Path folder) throws IOException {
        Files.createDirectories(folder);
        for (String file : PageFiles.NAMES) {
            Files.write(folder.resolve(file), PageFiles.read(file));
        }
        Path page = folder.resolve("index.html");
        Files.writeString(page, Files.readString(page).replace("<html ", "<html data-recorded "));
        Files.writeString(folder.resolve("classes.json"), Json.write(Catalog.classes()));
        Files.writeString(folder.resolve("battle.json"), battle().json());
    }
}
