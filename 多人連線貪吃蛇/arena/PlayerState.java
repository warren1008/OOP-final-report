package arena;

/** Server-side lifecycle behavior delegated by each Player context. */
interface PlayerState {
    boolean isAlive();
    default void enter(ArenaWorld.Player player) {}
    default void advance(ArenaWorld.Player player) {}
    default void steer(ArenaWorld.Player player, double angle) {}
    default void setBoost(ArenaWorld.Player player, boolean held) {}
    default void useSkill(ArenaWorld world, ArenaWorld.Player player, int slot) {}
    default void respawn(ArenaWorld world, ArenaWorld.Player player) {}
}
