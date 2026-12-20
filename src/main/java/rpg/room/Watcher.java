package rpg.room;

/**
 * Someone who sees a room. The thread of the room makes these calls, in the order in which things
 * happened, so they must return at once.
 */
public interface Watcher {

    /** The room as it is now. Always the first call. */
    void onWelcome(Room.Welcome welcome);

    /**
     * @param json the same moment, written once for everyone
     */
    void onMoment(Moment moment, String json);

    /** People came, left or lost their connection. */
    default void onPeople(People people) {}
}
