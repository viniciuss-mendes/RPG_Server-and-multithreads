package rpg.server;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;

/** The files of the page, which travel inside the program. */
public final class PageFiles {

    /** Nothing outside this list is ever served. */
    public static final Set<String> NAMES =
            Set.of("index.html", "style.css", "icon.svg", "app.js", "arena.js", "dom.js", "replay.js",
                    "room.js", "scene.js", "sprites.js");

    private PageFiles() {}

    public static byte[] read(String name) throws IOException {
        try (InputStream content = PageFiles.class.getResourceAsStream("/web/" + name)) {
            return content.readAllBytes();
        }
    }
}
