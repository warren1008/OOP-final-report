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
            case BOOST -> "加速食物";
        };
    }

    static void show(Component owner) {
        JPanel guide = Theme.clear(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        c.insets = new Insets(3, 2, 3, 2);
        guide.add(entry(FrameState.Kind.BOOST,"空白鍵加速", "按住就以 1.7 倍速前進，放開就停。加速累計 1 秒扣 1 節，剩 4 節時不能用。"), c);
        guide.add(entry(FrameState.Kind.MEGA_GROWTH, "吃到就長大 10 節。"), c);
        guide.add(entry(FrameState.Kind.DIET_FOOD, "吃到會短 10 節，通常至少留 4 節；原本更短也不會變長。"), c);
        guide.add(entry(FrameState.Kind.BOMB, "按技能鍵放下，10 秒後爆炸。對手只被炸到一部分會變短，整條都被炸到才會出局。"), c);
        guide.add(entry(FrameState.Kind.GHOST_POWER, "吃到後，10 秒內可以穿過其他蛇。還是要避開自己、邊界和別人的炸彈喔。"), c);
        guide.add(entry(FrameState.Kind.BOOST, "吃到速度就變成 1.7 倍，持續 10 秒，不會扣長度，也不用按空白鍵。"), c);
        guide.add(entry(FrameState.Kind.THIEF, "從附近每位對手各偷最多 2 節，對方至少會剩 4 節。"), c);
        c.insets = new Insets(9, 2, 2, 2);
        guide.add(Theme.label("炸彈、偷取看下方格子按 Q／W／E；用掉後，後面的會往前補。",13,true,Theme.INK), c);
        guide.add(Theme.label("三格放滿會換掉最舊的技能；自己的炸彈不會炸傷自己。",13,false,Theme.MUTED), c);
        guide.add(Theme.label("重吃加速、穿透會重新算 10 秒，不會累加；出局或再玩就會消失。",13,false,Theme.MUTED), c);
        guide.add(Theme.label("食物加速期間不扣長度，按空白也不會更快；到期後才恢復扣長度。",13,false,Theme.MUTED), c);
        JOptionPane.showOptionDialog(owner, guide, "食物與技能", JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, new Object[]{"關閉"}, "關閉");
    }

    private static JPanel entry(FrameState.Kind kind, String detail) {
        return entry(kind,name(kind),detail);
    }

    private static JPanel entry(FrameState.Kind kind,String title, String detail) {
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
        copy.add(Theme.label(title, 15, true, Theme.INK),BorderLayout.NORTH);
        copy.add(Theme.label("<html><div style='width:320px'>"+detail+"</div></html>", 13, false, Theme.MUTED),BorderLayout.CENTER);
        row.add(copy, BorderLayout.CENTER);
        return row;
    }
}
