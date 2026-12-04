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
    public enum DeathCause {
        WALL("撞到邊界"), SELF("撞到自己"), OTHER("撞到其他蛇"), BOMB("被炸彈炸到了");
        private final String label;
        DeathCause(String label) { this.label=label; }
        public String label() { return label; }
    }
    public record LifeRecord(long elapsedTicks,int peakLength,int respawns,List<DeathCause> causes) {
        public LifeRecord { causes=List.copyOf(causes); }
        public String reason() { return causes.isEmpty() ? "這次沒收到出局原因" : String.join("、",causes.stream().map(DeathCause::label).toList()); }
    }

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
                        long ghostUntilTick, long boostUntilTick, boolean boosting,boolean boostHeld,LifeRecord life) {
        public Snake {
            body = List.copyOf(body);
            skills = List.copyOf(skills);
            java.util.Objects.requireNonNull(life);
        }

        public Snake(int id,String name,int colorIndex,boolean alive,double angle,int length,List<Point> body,
                     List<Kind> skills,long ghostUntilTick,long boostUntilTick,boolean boosting,LifeRecord life) {
            this(id,name,colorIndex,alive,angle,length,body,skills,ghostUntilTick,boostUntilTick,boosting,false,life);
        }

        public Snake(int id,String name,int colorIndex,boolean alive,double angle,int length,List<Point> body,
                     List<Kind> skills,long ghostUntilTick,long boostUntilTick,boolean boosting) {
            this(id,name,colorIndex,alive,angle,length,body,skills,ghostUntilTick,boostUntilTick,boosting,false,new LifeRecord(0,length,0,List.of()));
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
