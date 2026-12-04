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
        explanation.add(Theme.label("地圖、排行和音效都會跟著房間更新。", 12, true, Theme.INK));
        explanation.add(Theme.label("這裡的時間是畫面多久沒更新，不是網速。", 11, false, Theme.MUTED));
        add(explanation, BorderLayout.SOUTH);
        getAccessibleContext().setAccessibleName("目前的遊戲狀態");
        phase.setToolTipText("顯示房間目前回報的狀態：正在玩，或已經出局。");
        age.setToolTipText("這個畫面距離上次更新的時間，不是你和房主之間的連線速度。");
        clock.setCoalesce(true);
        addHierarchyListener(e -> syncClock());
        clear();
        setVisible(false);
    }

    private static JLabel value() { return Theme.label("", 12, true, Theme.INK); }

    @Override public void onSnapshot(FrameState frame, int id) {
        if (frame == null) { clear(); return; }
        FrameState.Snake me = frame.snakes().stream().filter(s -> s.id() == id).findFirst().orElse(null);
        identity.setText(me == null ? "正在找你的資料…" : "玩家 " + PlayerMarker.name(me));
        identity.setToolTipText(me == null ? null : PlayerMarker.name(me));
        phase.setText(me == null ? "正在讀取遊戲狀態…" : me.alive() ? "正在玩" : "已經出局");
        tick.setText("更新 #" + frame.tick() + " · " + frame.snakes().size() + " 人");
        if (me != null) {
            if (previousAlive == null) transition.setText("最近動態：" + (me.alive() ? "正在玩" : "已經出局"));
            else if (previousAlive != me.alive()) transition.setText(me.alive() ? "最近動態：再玩一次" : "最近動態：出局了");
            previousAlive = me.alive();
        }
        lastNotification = nanoTime.getAsLong();
        hasNotification = true;
        refreshAge();
        syncClock();
    }

    void refreshAge() {
        subscribers.setText("更新項目：" + listenerCount.getAsInt());
        age.setText(hasNotification ? Math.max(0, (nanoTime.getAsLong() - lastNotification) / 1_000_000) + " 毫秒前更新" : "還沒收到更新");
    }

    void clear() {
        clock.stop();
        hasNotification = false;
        previousAlive = null;
        identity.setText("正在找你的資料…");
        identity.setToolTipText(null);
        phase.setText("正在讀取遊戲狀態…");
        tick.setText("更新：—");
        transition.setText("最近動態：—");
        refreshAge();
    }

    void disconnected() {
        clear();
        phase.setText("連線中斷了");
        transition.setText("最近動態：已離線");
    }

    void visibilityChanged() { syncClock(); }

    private void syncClock() {
        if (isShowing() && hasNotification) clock.start(); else clock.stop();
    }
}
