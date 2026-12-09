package arena;

/** The GUI uses the same game actions over local TCP or the shared room service. */
interface ArenaConnection extends AutoCloseable {
    int id();
    FrameState frame();
    String error();
    void steer(double angle);
    void setBoost(boolean held);
    void useSkill(int slot);
    void respawn();
    @Override void close();
}
