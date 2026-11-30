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
        guide.add(entry(FrameState.Kind.BOMB, "Bomb", "在蛇頭放置炸彈，10 秒後炸掉半徑 " + FrameState.BOMB_RADIUS
                + " 內的敵蛇節數。全身被炸中就會出局。"), c);
        guide.add(entry(FrameState.Kind.GHOST_POWER, "Ghost Power", "啟用後 10 秒內可和其他蛇互相穿過，仍要避開自己和邊界。"), c);
        guide.add(entry(FrameState.Kind.THIEF, "Thief", "從蛇頭距你 " + FrameState.THIEF_RADIUS
                + " 以內的每位對手偷取最多 2 節，對手保留 4 節。"), c);
        c.insets = new Insets(9, 2, 2, 2);
        guide.add(Theme.label("炸彈、穿透、偷取會依序存入 Q／W／E。滿三格時，最舊的技能會被取代。",13,true,Theme.INK), c);
        guide.add(Theme.label("按住空白鍵以 1.7 倍速前進，每加速 1 秒消耗 1 節，剩 4 節時停止加速。",13,false,Theme.MUTED), c);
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
        JPanel copy = Theme.clear(new GridLayout(2, 1));
        copy.add(Theme.label(english + "  ·  " + name(kind), 15, true, Theme.INK));
        copy.add(Theme.label(detail, 13, false, Theme.MUTED));
        row.add(copy, BorderLayout.CENTER);
        return row;
    }
}
