package rpg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import rpg.game.BattleView;
import rpg.server.PageFiles;

class SiteTest {

    @Test
    void writesThePageWithABattleThatTheHeroesWin(@TempDir Path folder) throws Exception {
        Site.write(folder);

        for (String file : PageFiles.NAMES) {
            assertTrue(Files.size(folder.resolve(file)) > 0, file);
        }
        assertTrue(Files.readString(folder.resolve("index.html")).contains("<html data-recorded"));
        assertEquals(BattleView.Phase.WON, Site.battle().end().view().phase());
        assertEquals(Site.battle().json(), Files.readString(folder.resolve("battle.json")));
    }
}
