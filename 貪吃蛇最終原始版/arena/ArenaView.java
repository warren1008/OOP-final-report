package arena;

import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.*;
import java.net.*;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.DoubleConsumer;
import javax.swing.*;

final class ArenaView extends JPanel implements ArenaSnapshotListener {
    private static final Color FIELD = new Color(249, 250, 240);
    private static final Color OUTSIDE = new Color(225, 235, 219);
    private static final Color GRID = new Color(223, 230, 216);
    private static final int[] KEYS = {
        KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_UP, KeyEvent.VK_DOWN,
        KeyEvent.VK_Q, KeyEvent.VK_W, KeyEvent.VK_E, KeyEvent.VK_SPACE
    };
    private static final double FOOD_RADIUS = 4.5;
    private static final Color DANGER = new Color(0xC44336);
    private static final int GRID_STEP = 32;
    private static final double TICK_NANOS = 40_000_000.0;
    private static final Font NAME_FONT = Theme.font(12, true);

    private final DoubleConsumer steer;
    private final java.util.function.Consumer<Boolean> boost;
    private final java.util.function.IntConsumer useSkill;
    private final Timer animation;
    private final Set<Integer> pressed = new HashSet<>();
    private final WindowAdapter windowFocus = new WindowAdapter() {
        @Override public void windowLostFocus(WindowEvent e) { clearInput(); }
    };
    private Window window;
    private FrameState current;
    private FrameState previous;
    private FrameState.Snake player;
    private int myId = -1;
    private long receivedAt;
    private long animatedAt;
    private long lastMouseCommand;
    private double lastHeading = Double.NaN;
    private double cameraX;
    private double cameraY;
    private double blendNanos = TICK_NANOS;
    private boolean aiming;
    private boolean watching;
    private Integer watchedId;
    private FrameState.Point practiceGoal;
    private int mouseX;
    private int mouseY;

    public ArenaView(DoubleConsumer steer, java.util.function.IntConsumer useSkill) {
        this(steer,held->{},useSkill);
    }

    public ArenaView(DoubleConsumer steer,java.util.function.Consumer<Boolean> boost, java.util.function.IntConsumer useSkill) {
        this.steer = steer;
        this.boost = boost;
        this.useSkill = useSkill;
        setOpaque(true);
        setBackground(FIELD);
        setPreferredSize(new Dimension(720, 540));
        setFocusable(true);
        // The board consumes game keys, not text composition. Lobby text fields keep IME support.
        enableInputMethods(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
        addFocusListener(new java.awt.event.FocusAdapter() {
            @Override public void focusLost(java.awt.event.FocusEvent e) { clearInput(); }
        });
        animation = new Timer(16, e -> animate());
        animation.setCoalesce(true);
        for (int key : KEYS) {
            bindKey(key, false);
            bindKey(key, true);
        }
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                aimAt(e);
            }
            @Override public void mouseMoved(MouseEvent e) { aimAt(e); }
            @Override public void mouseDragged(MouseEvent e) { aimAt(e); }
            @Override public void mouseExited(MouseEvent e) { aiming = false; }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addHierarchyListener(e -> {
            Window next = isShowing() ? SwingUtilities.getWindowAncestor(this) : null;
            if (next != window) {
                if (window != null) window.removeWindowFocusListener(windowFocus);
                window = next;
                if (window != null) window.addWindowFocusListener(windowFocus);
            }
            if (isShowing() && current != null) {
                animatedAt = System.nanoTime();
                animation.start();
            } else if (!isShowing()) {
                animation.stop();
                clearInput();
            }
        });
    }

    public void showFrame(FrameState frame, int myId) {
        if (frame == null) return;
        if (current != null && this.myId == myId && current.tick() == frame.tick()) return;
        boolean newSession = current == null || this.myId != myId || frame.tick() < current.tick();
        FrameState.Snake oldPlayer = player;
        previous = newSession ? null : current;
        current = frame;
        this.myId = myId;
        player = snakeWithId(frame, myId);
        receivedAt = System.nanoTime();
        blendNanos = previous == null ? TICK_NANOS
                : Math.min(3, Math.max(1, frame.tick() - previous.tick())) * TICK_NANOS;
        if (player != null && !player.body().isEmpty() &&
                (newSession || oldPlayer == null || (!oldPlayer.alive() && player.alive()))) {
            cameraX = player.body().get(0).x();
            cameraY = player.body().get(0).y();
            animatedAt = receivedAt;
            clearInput();
            requestFocusInWindow();
        }
        if (player == null || !player.alive()) clearInput();
        if (isShowing() && !animation.isRunning()) animation.start();
        repaint();
    }

    @Override public void onSnapshot(FrameState frame, int id) {
        if (frame == null) reset(); else showFrame(frame, id);
    }

    public void reset() {
        animation.stop();
        current = null;
        previous = null;
        player = null;
        myId = -1;
        watching=false;watchedId=null;practiceGoal=null;
        cameraX = cameraY = 0;
        clearInput();
        repaint();
    }

    private void clearInput() {
        aiming = false;
        if(pressed.contains(KeyEvent.VK_SPACE))boost.accept(false);
        pressed.clear();
        lastHeading = Double.NaN;
    }
    void watch(Integer id) {
        boolean changed=!watching||!java.util.Objects.equals(watchedId,id);
        watching=true;watchedId=id;clearInput();
        FrameState.Snake target=focusSnake();
        if(changed) {
            cameraX=target==null?0:target.body().get(0).x();cameraY=target==null?0:target.body().get(0).y();
        }
        repaint();
    }
    void stopWatching() { watching=false;watchedId=null;clearInput(); }
    void practiceGoal(FrameState.Point point) { practiceGoal=point;repaint(); }
    private FrameState.Snake focusSnake() {
        if(!watching)return player;
        FrameState.Snake target=watchedId==null?null:snakeWithId(current,watchedId);
        return target!=null&&target.alive()&&!target.body().isEmpty()?target:null;
    }

    private void bindKey(int key, boolean released) {
        KeyStroke stroke = KeyStroke.getKeyStroke(key, 0, released);
        getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(stroke, stroke);
        getActionMap().put(stroke, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                if (player == null || !player.alive()) return;
                if (released) {
                    if (!pressed.remove(key)) return;
                } else if (!pressed.add(key)) return;
                if(key==KeyEvent.VK_SPACE) {
                    boost.accept(!released);
                    return;
                }
                if (key == KeyEvent.VK_Q || key == KeyEvent.VK_W || key == KeyEvent.VK_E) {
                    if (!released) useSkill.accept(key == KeyEvent.VK_Q ? 0 : key == KeyEvent.VK_W ? 1 : 2);
                    return;
                }
                aiming = false;
                int dx = direction(KeyEvent.VK_RIGHT) - direction(KeyEvent.VK_LEFT);
                int dy = direction(KeyEvent.VK_DOWN) - direction(KeyEvent.VK_UP);
                if (dx != 0 || dy != 0) sendHeading(Math.atan2(dy, dx));
            }
        });
    }

    private int direction(int arrow) {
        return pressed.contains(arrow) ? 1 : 0;
    }

    private void aimAt(MouseEvent e) {
        if (player == null || !player.alive()) return;
        pressed.remove(KeyEvent.VK_UP);
        pressed.remove(KeyEvent.VK_DOWN);
        pressed.remove(KeyEvent.VK_LEFT);
        pressed.remove(KeyEvent.VK_RIGHT);
        aiming = true;
        mouseX = e.getX();
        mouseY = e.getY();
    }

    private void sendHeading(double angle) {
        if (!Double.isNaN(lastHeading) && Math.cos(angle - lastHeading) > 0.99995) return;
        lastHeading = angle;
        steer.accept(angle);
    }

    private void animate() {
        if (current == null) return;
        long now = System.nanoTime();
        double elapsed = Math.min(0.10, (now - animatedAt) / 1.0e9);
        animatedAt = now;
        FrameState.Snake focus=focusSnake();
        if (focus != null && !focus.body().isEmpty()) {
            FrameState.Snake old = interpolationSource(focus);
            FrameState.Point head = pointAt(focus, old, 0, blend(now));
            double follow = 1 - Math.exp(-elapsed * 15);
            cameraX += (head.x() - cameraX) * follow;
            cameraY += (head.y() - cameraY) * follow;
            if (aiming && player.alive() && now - lastMouseCommand >= TICK_NANOS) {
                double zoom = zoom();
                double dx = mouseX - getWidth() * 0.5 - (head.x() - cameraX) * zoom;
                double dy = mouseY - getHeight() * 0.5 - (head.y() - cameraY) * zoom;
                if (Math.hypot(dx, dy) >= 10) sendHeading(Math.atan2(dy, dx));
                lastMouseCommand = now;
            }
        }
        repaint();
    }

    private double blend(long now) {
        return Math.min(1.0, Math.max(0.0, (now - receivedAt) / blendNanos));
    }

    private double zoom() {
        if(watching&&focusSnake()==null&&current!=null)return Math.min(getWidth(),getHeight())/(current.radius()*2+80);
        return Math.max(0.98, Math.min(1.65, Math.min(getWidth() / 570.0, getHeight() / 420.0)));
    }

    private static FrameState.Snake snakeWithId(FrameState frame, int id) {
        if (frame != null) {
            for (FrameState.Snake snake : frame.snakes()) if (snake.id() == id) return snake;
        }
        return null;
    }

    private FrameState.Snake interpolationSource(FrameState.Snake snake) {
        FrameState.Snake old = snakeWithId(previous, snake.id());
        if (old == null || old.alive() != snake.alive() || old.body().isEmpty()) return null;
        return old;
    }

    private static FrameState.Point pointAt(FrameState.Snake snake, FrameState.Snake old, int i, double t) {
        FrameState.Point next = snake.body().get(i);
        if (old == null || t >= 1) return next;
        FrameState.Point from = old.body().get(Math.min(i, old.body().size() - 1));
        return new FrameState.Point(from.x() + t * (next.x() - from.x()), from.y() + t * (next.y() - from.y()));
    }

    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            Theme.smooth(g);
            double zoom = zoom();
            double halfWidth = getWidth() / (2.0 * zoom);
            double halfHeight = getHeight() / (2.0 * zoom);
            Rectangle2D viewport = new Rectangle2D.Double(cameraX - halfWidth, cameraY - halfHeight,
                    2 * halfWidth, 2 * halfHeight);
            g.translate(getWidth() * 0.5, getHeight() * 0.5);
            g.scale(zoom, zoom);
            g.translate(-cameraX, -cameraY);
            paintField(g, viewport, current == null ? 1050 : current.radius());
            if(practiceGoal!=null) {
                g.setColor(new Color(0x247E70));g.setStroke(new BasicStroke(2));
                g.draw(new Ellipse2D.Double(practiceGoal.x()-22,practiceGoal.y()-22,44,44));
                g.setFont(Theme.font(13,true));g.drawString("目標",(float)practiceGoal.x()-13,(float)practiceGoal.y()-28);
            }
            if (current == null) return;
            double t = blend(System.nanoTime());
            if (player != null && player.alive() && !player.body().isEmpty()
                    && player.skills().contains(FrameState.Kind.THIEF)) {
                FrameState.Point head = pointAt(player, interpolationSource(player), 0, t);
                double r = FrameState.THIEF_RADIUS;
                g.setColor(new Color(33, 132, 108, 65));
                g.setStroke(new BasicStroke(1, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                        1, new float[]{2, 7}, 0));
                g.draw(new Ellipse2D.Double(head.x() - r, head.y() - r, 2 * r, 2 * r));
            }
            long dangerTick = Long.MAX_VALUE;
            for (FrameState.Bomb bomb : current.bombs()) {
                paintBomb(g, bomb, current.tick(), myId);
                if (bomb.explodeTick() > current.tick() && bomb.ownerId() != myId
                        && dangerTick > bomb.explodeTick() && overlapsBlast(player, bomb)) {
                    dangerTick = bomb.explodeTick();
                }
            }
            for (FrameState.Pellet food : current.food()) {
                if (viewport.intersects(food.x() - 10, food.y() - 10, 20, 20)) paintPellet(g, food);
            }
            for (FrameState.Snake snake : current.snakes()) {
                if (snake.alive() && snake.id() != myId) paintSnake(g, snake, t, viewport);
            }
            if (player != null) paintSnake(g, player, t, viewport);
            for (FrameState.Snake snake : current.snakes()) {
                if ((snake.alive() || snake.id() == myId) && !snake.body().isEmpty()) {
                    FrameState.Point head = pointAt(snake, interpolationSource(snake), 0, t);
                    paintName(g, snake, head, zoom);
                }
            }
            if (dangerTick != Long.MAX_VALUE) {
                Graphics2D screen = (Graphics2D) graphics.create();
                Theme.smooth(screen);
                paintWarning(screen, secondsLeft(dangerTick - current.tick()));
                screen.dispose();
            }
        } finally {
            g.dispose();
        }
    }

    private static void paintField(Graphics2D g, Rectangle2D view, double radius) {
        Ellipse2D arena = new Ellipse2D.Double(-radius, -radius, 2 * radius, 2 * radius);
        boolean borderVisible = !arena.contains(view);
        Graphics2D ground = (Graphics2D) g.create();
        if (borderVisible) {
            g.setColor(OUTSIDE);
            g.fill(view);
            ground.clip(arena);
            ground.setColor(FIELD);
            ground.fill(view);
        }
        int minX = (int) Math.floor(view.getMinX() / GRID_STEP) * GRID_STEP;
        int minY = (int) Math.floor(view.getMinY() / GRID_STEP) * GRID_STEP;
        ground.setStroke(new BasicStroke(0.7f));
        ground.setColor(GRID);
        for (int x = minX; x <= view.getMaxX(); x += GRID_STEP) {
            ground.draw(new Line2D.Double(x, view.getMinY(), x, view.getMaxY()));
        }
        for (int y = minY; y <= view.getMaxY(); y += GRID_STEP) {
            ground.draw(new Line2D.Double(view.getMinX(), y, view.getMaxX(), y));
        }
        ground.setColor(new Color(179, 195, 176));
        ground.setStroke(new BasicStroke(1.0f));
        int step = GRID_STEP * 4;
        for (int x = Math.floorDiv(minX, step) * step; x <= view.getMaxX(); x += step) {
            for (int y = Math.floorDiv(minY, step) * step; y <= view.getMaxY(); y += step) {
                ground.draw(new Line2D.Double(x - 3, y, x + 3, y));
                ground.draw(new Line2D.Double(x, y - 3, x, y + 3));
            }
        }
        ground.dispose();
        if (borderVisible) {
            g.setColor(new Color(121, 147, 120));
            g.setStroke(new BasicStroke(2.3f));
            g.draw(arena);
            g.setColor(new Color(168, 184, 150));
            g.setStroke(new BasicStroke(1.0f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1, new float[]{5, 7}, 0));
            g.draw(new Ellipse2D.Double(7 - radius, 7 - radius, 2 * radius - 14, 2 * radius - 14));
        }
    }

    private static void paintPellet(Graphics2D g, FrameState.Pellet food) {
        boolean normal = food.kind() == FrameState.Kind.NORMAL;
        double r = normal ? FOOD_RADIUS : 2 * FOOD_RADIUS;
        double x = food.x(), y = food.y();
        disc(g, x, y + 1.4, r, new Color(51, 74, 52, 28));
        if (normal) {
            disc(g, x, y, r, Theme.snake(food.colorIndex()));
            disc(g, x - r * 0.28, y - r * 0.35, r * 0.27, new Color(255, 255, 255, 162));
        } else {
            paintFoodIcon(g, food.kind(), x, y, r);
        }
    }

    /** Draws the same symbol on the field, in the skill bar, and in the guide. */
    static void paintFoodIcon(Graphics2D original, FrameState.Kind kind, double x, double y, double radius) {
        Graphics2D g = (Graphics2D) original.create();
        g.translate(x, y);
        g.scale(radius / 10, radius / 10);
        Color color = switch (kind) {
            case NORMAL -> Theme.snake(0);
            case MEGA_GROWTH -> new Color(0xBC791A);
            case DIET_FOOD -> new Color(0x347FB5);
            case BOMB -> DANGER;
            case GHOST_POWER -> new Color(0x7864B1);
            case THIEF -> new Color(0x247E70);
            case BOOST -> new Color(0xB86B09);
        };
        disc(g, 0, 0, 10, color.darker());
        disc(g, 0, -0.45, 9.2, color);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        switch (kind) {
            case NORMAL -> disc(g, -2.5, -3, 2.1, new Color(255, 255, 255, 165));
            case BOOST -> {
                Path2D bolt = new Path2D.Double();
                bolt.moveTo(1,-7); bolt.lineTo(-5,1); bolt.lineTo(0,1);
                bolt.lineTo(-1,7); bolt.lineTo(5,-1); bolt.lineTo(1,-1); bolt.closePath();
                g.fill(bolt);
            }
            case MEGA_GROWTH, DIET_FOOD -> {
                g.drawLine(-4, 0, 4, 0);
                if (kind == FrameState.Kind.MEGA_GROWTH) g.drawLine(0, -4, 0, 4);
            }
            case BOMB -> {
                disc(g, -1, 1.1, 4.4, Color.WHITE);
                g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new QuadCurve2D.Double(0.3, -1.9, 1, -6.7, 4, -5.3));
                disc(g, 4.6, -5.1, 1.1, Theme.GOLD);
            }
            case GHOST_POWER -> {
                Path2D ghost = new Path2D.Double();
                ghost.moveTo(-5.2, 4.5);
                ghost.lineTo(-5.2, -0.8);
                ghost.curveTo(-5.2, -7.6, 5.2, -7.6, 5.2, -0.8);
                ghost.lineTo(5.2, 4.5);
                ghost.lineTo(2.5, 2.8);
                ghost.lineTo(0, 4.8);
                ghost.lineTo(-2.5, 2.8);
                ghost.closePath();
                g.fill(ghost);
                disc(g, -1.9, -1, 0.85, color);
                disc(g, 1.9, -1, 0.85, color);
            }
            case THIEF -> {
                Path2D mask = new Path2D.Double();
                mask.moveTo(-6.1, -3.3);
                mask.quadTo(0, -1.6, 6.1, -3.3);
                mask.quadTo(5.2, 5.7, 0, 2.2);
                mask.quadTo(-5.2, 5.7, -6.1, -3.3);
                g.fill(mask);
                disc(g, -3.0, 0, 1.0, color);
                disc(g, 3.0, 0, 1.0, color);
            }
        }
        g.dispose();
    }

    private static boolean overlapsBlast(FrameState.Snake snake, FrameState.Bomb bomb) {
        if (snake == null || !snake.alive()) return false;
        double squared = FrameState.BOMB_RADIUS * FrameState.BOMB_RADIUS;
        for (FrameState.Point bead : snake.body()) {
            double dx = bead.x() - bomb.x(), dy = bead.y() - bomb.y();
            if (dx * dx + dy * dy <= squared) return true;
        }
        return false;
    }

    private static long secondsLeft(long ticks) {
        return (ticks + FrameState.TICKS_PER_SECOND - 1) / FrameState.TICKS_PER_SECOND;
    }

    private static void paintBomb(Graphics2D original, FrameState.Bomb bomb, long tick, int myId) {
        Graphics2D g = (Graphics2D) original.create();
        g.translate(bomb.x(), bomb.y());
        double r = FrameState.BOMB_RADIUS;
        long remaining = bomb.explodeTick() - tick;
        Ellipse2D range = new Ellipse2D.Double(-r, -r, 2 * r, 2 * r);
        if (remaining > 0) {
            boolean own = bomb.ownerId() == myId;
            g.setColor(own ? new Color(174, 133, 54, 14) : new Color(213, 71, 44, 20));
            g.fill(range);
            g.setColor(own ? new Color(168, 129, 57, 155) : new Color(195, 65, 47, 178));
            g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                    1, new float[]{6, 5}, 0));
            g.draw(range);
            paintFoodIcon(g, FrameState.Kind.BOMB, 0, 0, 12);
            String label = secondsLeft(remaining) + " s";
            g.setFont(Theme.latin(11, true));
            int width = g.getFontMetrics().stringWidth(label) + 9;
            g.setColor(Theme.INK);
            g.fill(new RoundRectangle2D.Double(-width / 2.0, 14, width, 15, 7, 7));
            g.setColor(Color.WHITE);
            g.drawString(label, (float) (4.5 - width / 2.0), 25.5f);
        } else {
            double age = Math.min(1, -remaining / 8.0);
            g.setColor(new Color(252, 165, 53, (int) (86 * (1 - age))));
            g.fill(range);
            double wave = r * (0.12 + 0.88 * age);
            g.setStroke(new BasicStroke(5));
            g.setColor(new Color(202, 76, 44, (int) (210 * (1 - age))));
            g.draw(new Ellipse2D.Double(-wave, -wave, wave * 2, wave * 2));
        }
        g.dispose();
    }

    private void paintWarning(Graphics2D g, long seconds) {
        int width = getWidth(), height = getHeight();
        g.setColor(DANGER);
        g.setStroke(new BasicStroke(4));
        g.drawRoundRect(2, 2, width - 5, height - 5, 17, 17);
        String label = "炸彈倒數　" + seconds + " 秒";
        g.setFont(Theme.font(14, true));
        FontMetrics fm = g.getFontMetrics();
        int boxWidth = fm.stringWidth(label) + 26;
        int x = width - boxWidth - 13;
        g.fillRoundRect(x, 13, boxWidth, 32, 12, 12);
        g.setColor(Color.WHITE);
        g.drawString(label, x + 13, 13 + (32 - fm.getHeight()) / 2 + fm.getAscent());
    }

    private void paintSnake(Graphics2D original, FrameState.Snake snake, double t, Rectangle2D view) {
        List<FrameState.Point> body = snake.body();
        if (body.isEmpty()) return;
        Graphics2D g = (Graphics2D) original.create();
        FrameState.Snake old = interpolationSource(snake);
        Color color = Theme.snake(snake.colorIndex());
        boolean ghost = snake.isGhostAt(current.tick());
        if (ghost) {
            color = new Color((color.getRed() + 210) / 2, (color.getGreen() + 200) / 2,
                    (color.getBlue() + 255) / 2);
            g.setComposite(AlphaComposite.SrcOver.derive(0.54f));
        }
        Color edge = color.darker();
        Color shade = new Color(30, 55, 39, 32);
        for (int i = body.size() - 1; i >= 1; i--) {
            FrameState.Point point = pointAt(snake, old, i, t);
            double x = point.x(), y = point.y();
            if (!view.intersects(x - 13, y - 13, 26, 26)) continue;
            double tail = Math.min(3, body.size() - i - 1);
            double r = 7.3 + tail * 0.85;
            if (ghost) {
                disc(g, x, y, r, color);
                g.setColor(new Color(105, 85, 158, 130));
                g.setStroke(new BasicStroke(0.8f));
                g.draw(new Ellipse2D.Double(x - r, y - r, r * 2, r * 2));
            } else {
                disc(g, x + 0.3, y + 1.9, r + 0.4, shade);
                disc(g, x, y, r, edge);
                disc(g, x, y - 0.6, r - 0.4, color);
                disc(g, x - r * 0.23, y - r * 0.32, r * 0.53, new Color(255, 255, 255, 22));
            }
        }
        FrameState.Point head = pointAt(snake, old, 0, t);
        double angle = snake.angle();
        if (old != null && t < 1) {
            double turn = angle - old.angle();
            angle = old.angle() + Math.atan2(Math.sin(turn), Math.cos(turn)) * t;
        }
        Graphics2D face = (Graphics2D) g.create();
        face.translate(head.x(), head.y());
        disc(face, 0.4, 1.7, 11.4, shade);
        disc(face, 0, 0, 11.2, edge);
        disc(face, 0, -0.4, 10.8, color);
        face.rotate(angle);
        for (int side : new int[]{-1, 1}) {
            if (snake.boosting() && snake.alive()) {
                face.setColor(new Color(91, 124, 95, 151));
                face.setStroke(new BasicStroke(1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                face.draw(new Line2D.Double(-21, side * 13, -10, side * 13));
                face.draw(new Line2D.Double(-15, side * 16, -9, side * 16));
            }
            double eyeY = side * 6.8;
            disc(face, 4, eyeY, 5.1, new Color(255, 254, 246));
            disc(face, 5.8, eyeY + side * 0.4, 2.55, Theme.INK);
            disc(face, 6.4, eyeY - 0.55, 0.85, Color.WHITE);
        }
        face.dispose();
        g.dispose();
    }

    private static void disc(Graphics2D g, double x, double y, double r, Color color) {
        g.setColor(color);
        g.fill(new Ellipse2D.Double(x - r, y - r, r * 2, r * 2));
    }

    private void paintName(Graphics2D g, FrameState.Snake snake, FrameState.Point head, double zoom) {
        Graphics2D label = (Graphics2D) g.create();
        label.translate(head.x(), head.y() - 15);
        label.scale(1 / zoom, 1 / zoom);
        label.setFont(NAME_FONT);
        FontMetrics fm = label.getFontMetrics();
        boolean ghost = snake.isGhostAt(current.tick());
        String name = PlayerMarker.name(snake);
        if (ghost) {
            long seconds = Math.max(1, (snake.ghostUntilTick() - current.tick() + 24) / FrameState.TICKS_PER_SECOND);
            name += " · 穿透 " + seconds + " 秒";
        }
        int w = fm.stringWidth(name) + 18;
        int h = fm.getHeight() + 4;
        double x = -w / 2.0, y = -h - 3;
        boolean local = snake.id() == myId;
        Color fill = ghost ? new Color(0x655493) : local ? Theme.INK : new Color(255, 255, 248, 244);
        label.setColor(fill);
        label.fill(new RoundRectangle2D.Double(x, y, w, h, 11, 11));
        Path2D pointer = new Path2D.Double();
        pointer.moveTo(-4, -4);
        pointer.lineTo(0, 0);
        pointer.lineTo(4, -4);
        pointer.closePath();
        label.fill(pointer);
        label.setColor(local || ghost ? Color.WHITE : Theme.INK);
        label.drawString(name, (float) x + 9, (float) y + fm.getAscent() + 2);
        label.dispose();
    }
}
