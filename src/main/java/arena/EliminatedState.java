package arena;

final class EliminatedState implements PlayerState {
    static final EliminatedState INSTANCE = new EliminatedState();
    private EliminatedState() {}
    @Override public boolean isAlive() { return false; }
    @Override public void enter(ArenaWorld.Player player) {
        player.boostUntilTick = 0;
        player.boostHeld = false;
        player.boostTicks = 0;
        player.boosting = false;
        player.ghostUntilTick = 0;
    }
    @Override public void respawn(ArenaWorld world, ArenaWorld.Player player) { world.spawn(player); }
}
