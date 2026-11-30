package arena;

import java.awt.*;
import java.awt.event.*;
import java.lang.reflect.Field;
import java.util.Locale;
import javax.swing.*;

/** P0 evidence only: invokes the standard main, observes UI inputs and received frames.
 * Never sets game fields, creates clients, steers, boosts, respawns, or changes timing.
 */
public final class ObserveP0Lobby {
    private static long start = System.nanoTime();
    private static long lastTick = -1;
    private static Object field(Object object, String name) {
        try { Field f = object.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(object); }
        catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }
    private static void log(String text) {
        System.out.printf(Locale.ROOT, "%.3f %s%n", (System.nanoTime()-start)/1e9, text);
        System.out.flush();
    }
    private static ArenaView find(Component c) {
        if (c instanceof ArenaView view) return view;
        if (c instanceof Container container) for (Component child : container.getComponents()) {
            ArenaView result = find(child); if (result != null) return result;
        }
        return null;
    }
    public static void main(String[] args) {
        log("START pid="+ProcessHandle.current().pid()+" standard ArenaClient.main; observer-only");
        Runtime.getRuntime().addShutdownHook(new Thread(() -> log("PROCESS_SHUTDOWN")));
        Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
            if (event instanceof KeyEvent k && k.getID()!=KeyEvent.KEY_TYPED)
                log("KEY id="+k.getID()+" code="+k.getKeyCode()+" target="+k.getComponent().getClass().getSimpleName());
            if (event instanceof MouseEvent m && (m.getID()==MouseEvent.MOUSE_PRESSED || m.getID()==MouseEvent.MOUSE_DRAGGED))
                log("MOUSE id="+m.getID()+" x="+m.getX()+" y="+m.getY()+" target="+m.getComponent().getClass().getSimpleName());
            if (event instanceof FocusEvent f) log("FOCUS id="+f.getID()+" target="+f.getComponent().getClass().getSimpleName());
            if (event instanceof WindowEvent w && (w.getID()==WindowEvent.WINDOW_CLOSED || w.getID()==WindowEvent.WINDOW_CLOSING))
                log("WINDOW id="+w.getID()+" title="+(w.getWindow() instanceof Frame f ? f.getTitle() : "dialog"));
        }, AWTEvent.KEY_EVENT_MASK | AWTEvent.MOUSE_EVENT_MASK | AWTEvent.MOUSE_MOTION_EVENT_MASK | AWTEvent.FOCUS_EVENT_MASK | AWTEvent.WINDOW_EVENT_MASK);
        ArenaClient.main(args);
        SwingUtilities.invokeLater(() -> {
            Timer timer = new Timer(100, e -> {
                if (java.util.Arrays.stream(Window.getWindows()).noneMatch(Window::isDisplayable)) {
                    ((Timer)e.getSource()).stop(); log("OBSERVER_STOP no displayable windows"); return;
                }
                for (Window window : Window.getWindows()) {
                    if (!window.isShowing()) continue;
                    ArenaView view = find(window); if (view == null) continue;
                    FrameState frame = (FrameState) field(view,"current");
                    if (frame == null) continue;
                    if (frame.tick()==lastTick) continue; lastTick=frame.tick();
                    int myId=(Integer)field(view,"myId");
                    log("FRAME tick="+frame.tick()+" myId="+myId+" players="+frame.snakes().size());
                    for (FrameState.Snake s : frame.snakes()) {
                        String head=s.body().isEmpty()?"empty":s.body().get(0).toString();
                        log("SNAKE id="+s.id()+" name="+s.name()+" alive="+s.alive()+" angle="+s.angle()+" length="+s.length()+" boost="+s.boosting()+" skills="+s.skills()+" head="+head);
                    }
                }
            });
            timer.start(); // diagnostic timer only; it does not control any game object
        });
    }
}
