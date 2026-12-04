package arena;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;

/** Optional real snapshot Observer. Its clock measures GUI notifications, never network RTT. */
final class TeachingPanel extends Theme.Card implements ArenaSnapshotListener {
    private final JLabel identity = value();
    private final JLabel phase = value();
    private final JLabel tick = value();
    private final JLabel subscribers = value();
    private final JLabel age = value();
    private final JLabel transition = value();
    private final IntSupplier listenerCount;
    private final LongSupplier nanoTime;
    private final Timer clock = new Timer(250, e -> refreshAge());
    private long lastNotification;
    private boolean hasNotification;
    private Boolean previousAlive;

    TeachingPanel(IntSupplier listenerCount) { this(listenerCount, System::nanoTime); }

    TeachingPanel(IntSupplier listenerCount, LongSupplier nanoTime) {
        super(new BorderLayout(0, 5), Theme.PAPER, Theme.LINE, 14);
        this.listenerCount = listenerCount;
        this.nanoTime = nanoTime;
        setBorder(new EmptyBorder(9, 12, 9, 12));
        JPanel values = Theme.clear(new GridLayout(2, 3, 12, 4));
        for (JLabel label : new JLabel[]{identity, phase, tick, subscribers, age, transition}) values.add(label);
        add(values, BorderLayout.CENTER);
        JPanel explanation = Theme.clear(new GridLayout(2, 1, 0, 2));
        explanation.add(Theme.label("TCP 快照 → ArenaModel → 棋盤／排行／狀態／音效／觀測", 12, true, Theme.INK));
        explanation.add(Theme.label("生命狀態依伺服器快照；通知間隔是畫面端時間，並非網路延遲。", 11, false, Theme.MUTED));
        add(explanation, BorderLayout.SOUTH);
        getAccessibleContext().setAccessibleName("即時教學觀測面板");
        phase.setToolTipText("對照 Server 的 PlayerState；Client 顯示快照中的 alive，沒有直接讀取 Server 物件。");
        age.setToolTipText("距離本面板上次收到 Observer 通知的時間，不是 Ping 或 TCP 往返時間。");
        clock.setCoalesce(true);
        addHierarchyListener(e -> syncClock());
        clear();
        setVisible(false);
    }

    private static JLabel value() { return Theme.label("", 12, true, Theme.INK); }

    @Override public void onSnapshot(FrameState frame, int id) {
        if (frame == null) { clear(); return; }
        FrameState.Snake me = frame.snakes().stream().filter(s -> s.id() == id).findFirst().orElse(null);
        identity.setText(me == null ? "玩家：等待資料" : "玩家 " + PlayerMarker.name(me));
        identity.setToolTipText(me == null ? null : PlayerMarker.name(me));
        phase.setText(me == null ? "生命狀態：等待資料" : me.alive() ? "存活 · AliveState" : "出局 · EliminatedState");
        tick.setText("更新 #" + frame.tick() + " · " + frame.snakes().size() + " 人");
        if (me != null) {
            if (previousAlive == null) transition.setText("最近觀測：" + (me.alive() ? "存活" : "出局"));
            else if (previousAlive != me.alive()) transition.setText(me.alive() ? "最近觀測：出局 → 重生" : "最近觀測：存活 → 出局");
            previousAlive = me.alive();
        }
        lastNotification = nanoTime.getAsLong();
        hasNotification = true;
        refreshAge();
        syncClock();
    }

    void refreshAge() {
        subscribers.setText("已訂閱元件：" + listenerCount.getAsInt());
        age.setText(hasNotification ? "距通知 " + Math.max(0, (nanoTime.getAsLong() - lastNotification) / 1_000_000) + " ms" : "距通知：—");
    }

    void clear() {
        clock.stop();
        hasNotification = false;
        previousAlive = null;
        identity.setText("玩家：等待資料");
        identity.setToolTipText(null);
        phase.setText("生命狀態：等待資料");
        tick.setText("更新：—");
        transition.setText("最近觀測：—");
        refreshAge();
    }

    void disconnected() {
        clear();
        phase.setText("連線已中斷");
        transition.setText("最近觀測：已離線");
    }

    void visibilityChanged() { syncClock(); }

    private void syncClock() {
        if (isShowing() && hasNotification) clock.start(); else clock.stop();
    }
}
