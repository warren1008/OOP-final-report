package arena;

final class AliveState implements PlayerState {
    static final AliveState INSTANCE = new AliveState();
    private AliveState() {}
    @Override public boolean isAlive() { return true; }
    @Override public void advance(ArenaWorld.Player player) { player.advanceBody(); }
    @Override public void setBoost(ArenaWorld.Player player, boolean held) { player.boostHeld=held;player.refreshBoost(); }
    @Override public void steer(ArenaWorld.Player player, double angle) {
        if (Double.isFinite(angle)) player.targetAngle = Math.atan2(Math.sin(angle), Math.cos(angle));
    }
    @Override public void useSkill(ArenaWorld world, ArenaWorld.Player player, int slot) {
        world.activateSkill(player, slot);
    }
}
