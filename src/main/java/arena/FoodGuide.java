package arena;

import java.awt.*;
import java.awt.geom.*;
import java.net.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

final class FoodGuide {
    private FoodGuide() {}

    static String name(FrameState.Kind kind) {
        return switch (kind) {
            case NORMAL -> "普通食物";
            case MEGA_GROWTH -> "成長";
            case DIET_FOOD -> "縮短";
            case BOMB -> "炸彈";
            case GHOST_POWER -> "穿透";
            case THIEF -> "偷取";
            case BOOST -> "加速";
        };
    }

    static void show(Component owner) {
        JPanel guide = Theme.clear(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        c.insets = new Insets(3, 2, 3, 2);
        guide.add(entry(FrameState.Kind.MEGA_GROWTH, "Mega Growth", "吃下後立刻增加 10 節。"), c);
        guide.add(entry(FrameState.Kind.DIET_FOOD, "Diet Food", "吃下後減少 10 節，最多減到剩 4 節。"), c);
        guide.add(entry(FrameState.Kind.BOMB, "Bomb", "放在蛇頭，10 秒後爆炸（半徑 " + FrameState.BOMB_RADIUS
                + "）；全身命中出局。"), c);
        guide.add(entry(FrameState.Kind.GHOST_POWER, "Ghost Power", "吃到立即穿透 10 秒；仍避開自身、邊界及敵人炸彈。"), c);
        guide.add(entry(FrameState.Kind.BOOST, "Speed Food", "吃到立即以 1.7 倍速前進 10 秒，不扣長度。"), c);
        guide.add(entry(FrameState.Kind.THIEF, "Thief", "從蛇頭距你 " + FrameState.THIEF_RADIUS
                + " 以內的每位對手偷取最多 2 節，對手保留 4 節。"), c);
        c.insets = new Insets(9, 2, 2, 2);
        guide.add(Theme.label("炸彈、偷取依序存入 Q／W／E；滿格替換最舊，使用後前移。",13,true,Theme.INK), c);
        guide.add(Theme.label("重吃刷新 10 秒，不疊加；死亡／重生清除加速與穿透。",13,false,Theme.MUTED), c);
        JOptionPane.showOptionDialog(owner, guide, "食物與技能", JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, new Object[]{"關閉"}, "關閉");
    }

    private static JPanel entry(FrameState.Kind kind, String english, String detail) {
        Theme.Card row = new Theme.Card(new BorderLayout(12, 0), Theme.PAPER, Theme.LINE, 12);
        row.setBorder(new EmptyBorder(6, 10, 6, 14));
        JComponent icon = new JComponent() {
            @Override protected void paintComponent(Graphics original) {
                Graphics2D g = (Graphics2D) original.create();
                Theme.smooth(g);
                ArenaView.paintFoodIcon(g, kind, getWidth() / 2.0, getHeight() / 2.0, 11);
                g.dispose();
            }
        };
        icon.setPreferredSize(new Dimension(30, 30));
        row.add(icon, BorderLayout.WEST);
        JPanel copy = Theme.clear(new BorderLayout(0, 2));
        copy.add(Theme.label(english + "  ·  " + name(kind), 15, true, Theme.INK),BorderLayout.NORTH);
        copy.add(Theme.label("<html><div style='width:320px'>"+detail+"</div></html>", 13, false, Theme.MUTED),BorderLayout.CENTER);
        row.add(copy, BorderLayout.CENTER);
        return row;
    }
}
