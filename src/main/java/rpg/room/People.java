package rpg.room;

import java.util.List;

/**
 * Who is around in a room.
 *
 * @param watching connections without a hero
 * @param away heroes whose player lost the connection and may still come back
 */
public record People(int watching, List<Integer> away) {}
