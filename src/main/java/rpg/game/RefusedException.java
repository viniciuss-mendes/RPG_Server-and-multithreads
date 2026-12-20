package rpg.game;

/** A move that the rules do not allow. The message is in Portuguese, ready for the player. */
public final class RefusedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public RefusedException(String message) {
        super(message);
    }
}
