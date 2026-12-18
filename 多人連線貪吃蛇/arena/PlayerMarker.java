package arena;

/** Same connection identity on the board, scoreboard and radar; independent of colour/rank. */
final class PlayerMarker {
    private PlayerMarker() {}
    static String label(FrameState.Snake snake) { return "#" + snake.id(); }
    static String name(FrameState.Snake snake) { return label(snake) + " " + snake.name(); }
}
