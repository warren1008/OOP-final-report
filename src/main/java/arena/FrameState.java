package arena;

import java.util.List;

public record FrameState(long tick, double radius, List<Snake> snakes, List<Pellet> food,
                         List<Bomb> bombs) {
    public static final int MAX_PLAYERS = 5;
    public static final int BOMB_RADIUS = 130;
    public static final int THIEF_RADIUS = 180;
    public static final int TICKS_PER_SECOND = 25;
    public static final int SKILL_SLOTS = 3;

    public enum Kind { NORMAL, MEGA_GROWTH, DIET_FOOD, BOMB, GHOST_POWER, THIEF, BOOST }

    public FrameState {
        snakes = List.copyOf(snakes);
        food = List.copyOf(food);
        bombs = List.copyOf(bombs);
    }

    public FrameState(long tick, double radius, List<Snake> snakes, List<Pellet> food) {
        this(tick, radius, snakes, food, List.of());
    }

    public record Point(double x, double y) {}

    /** Body points run from head to tail and remain available after a crash. */
    public record Snake(int id, String name, int colorIndex, boolean alive,
                        double angle, int length, List<Point> body, List<Kind> skills,
                        long ghostUntilTick, long boostUntilTick, boolean boosting) {
        public Snake {
            body = List.copyOf(body);
            skills = List.copyOf(skills);
        }

        public Snake(int id, String name, int colorIndex, boolean alive,
                     double angle, int length, List<Point> body) {
            this(id, name, colorIndex, alive, angle, length, body, List.of(), 0, 0, false);
        }

        public boolean isGhostAt(long tick) {
            return alive && ghostUntilTick > 0 && tick <= ghostUntilTick;
        }
    }

    public record Pellet(double x, double y, int colorIndex, Kind kind) {
        public Pellet(double x, double y, int colorIndex) {
            this(x, y, colorIndex, Kind.NORMAL);
        }
    }

    public record Bomb(int ownerId, double x, double y, long explodeTick) {}
}
