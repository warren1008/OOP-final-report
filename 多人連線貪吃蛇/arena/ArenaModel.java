package arena;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.swing.SwingUtilities;

/** EDT-owned Subject. Board, scoreboard and status independently subscribe to the same snapshot. */
final class ArenaModel implements AutoCloseable {
    private final Set<ArenaSnapshotListener> listeners = new LinkedHashSet<>();
    private FrameState current;
    private int myId = -1;
    private boolean closed;

    interface Subscription extends AutoCloseable { @Override void close(); }

    Subscription subscribe(ArenaSnapshotListener listener) {
        requireEdt();
        if (closed) throw new IllegalStateException("Model is closed");
        if (!listeners.add(java.util.Objects.requireNonNull(listener))) throw new IllegalArgumentException("Already subscribed");
        listener.onSnapshot(current, myId);
        return new Subscription() {
            private boolean removed;
            @Override public void close() {
                requireEdt();
                if (!removed) { removed = true; listeners.remove(listener); }
            }
        };
    }

    void publish(FrameState frame, int id) {
        requireEdt();
        if (closed) throw new IllegalStateException("Model is closed");
        if (current == frame && myId == id) return;
        current = frame;
        myId = id;
        // Observers may remove themselves while being notified.
        for (ArenaSnapshotListener listener : List.copyOf(listeners)) {
            if (listeners.contains(listener)) listener.onSnapshot(frame, id);
        }
    }

    int listenerCount() { requireEdt(); return listeners.size(); }
    FrameState current() { requireEdt();return current; }

    @Override public void close() {
        requireEdt();
        listeners.clear(); current = null; myId = -1; closed = true;
    }

    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Use the Swing EDT");
    }
}
