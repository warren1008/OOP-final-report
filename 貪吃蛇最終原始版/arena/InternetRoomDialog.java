package arena;

import java.awt.*;
import java.util.Arrays;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** Small remote-room form; gameplay continues in the existing MatchPanel. */
final class InternetRoomDialog extends JDialog {
    interface Start { void connect(InternetRoomDialog dialog, boolean create, String url, String name, String code, char[] key); }
    private final Theme.Field address = new Theme.Field("https://主機管理者提供的網址", System.getenv().getOrDefault("ARENA_ROOM_URL", ""));
    private final Theme.Field nickname = new Theme.Field("輸入你的名字", "");
    private final Theme.Field code = new Theme.Field("貼上朋友給的 10 碼房號", "");
    private final JPasswordField key = new JPasswordField(System.getenv().getOrDefault("ARENA_CREATE_KEY", ""));
    private final JRadioButton create = new JRadioButton("我要開房", true), join = new JRadioButton("加入朋友房間");
    private final Theme.Button enter = new Theme.Button("建立跨網路房間", true);
    private final JLabel message = Theme.label(" ", 12, false, Theme.MUTED);
    private final JPanel codeRow, keyRow;

    InternetRoomDialog(JFrame owner, Start start) {
        super(owner, "不同地點也能一起玩", true);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel box = new JPanel(new GridBagLayout()); box.setBackground(Theme.CANVAS); box.setBorder(new EmptyBorder(18, 22, 18, 22));
        GridBagConstraints row = new GridBagConstraints(); row.gridx = 0; row.gridy = 0; row.weightx = 1; row.fill = GridBagConstraints.HORIZONTAL; row.insets = new Insets(0, 0, 10, 0);
        add(box); addRow(box, row, Theme.label("貼上同一個服務網址，再用房號集合。", 15, true, Theme.INK));
        addRow(box, row, field("房間服務網址", address)); addRow(box, row, field("你的名字", nickname));
        ButtonGroup group = new ButtonGroup(); group.add(create); group.add(join);
        JPanel choices = Theme.clear(new FlowLayout(FlowLayout.LEFT, 12, 0)); create.setOpaque(false); join.setOpaque(false); choices.add(create); choices.add(join); addRow(box, row, choices);
        codeRow = field("朋友給的房號", code); keyRow = field("開房密碼（向主機管理者取得）", key);
        addRow(box, row, codeRow); addRow(box, row, keyRow); addRow(box, row, enter);
        message.setPreferredSize(new Dimension(440, 45)); addRow(box, row, message);
        addRow(box, row, Theme.label("不用學校 VPN；服務主機仍需先啟動。", 12, false, Theme.MUTED));
        create.addActionListener(e -> mode()); join.addActionListener(e -> mode()); mode();
        enter.addActionListener(e -> {
            if (!enter.isEnabled()) return;
            char[] password = key.getPassword();
            try {
                InternetWire.endpoint(address.getText());
                if (!ArenaWire.validName(nickname.getText().strip())) throw new java.io.IOException(ArenaWire.NAME_HINT);
                if (create.isSelected() && (password.length < 12 || password.length > 128)) throw new java.io.IOException("請填主機管理者提供的開房密碼（12 到 128 字）。");
                if (!create.isSelected()) InternetWire.code(code.getText());
                busy(true); start.connect(this, create.isSelected(), address.getText().strip(), nickname.getText().strip(), code.getText().strip(), password);
            } catch (java.io.IOException ex) { Arrays.fill(password, '\0'); error(ex.getMessage()); }
        });
        getRootPane().setDefaultButton(enter); pack(); setMinimumSize(new Dimension(500, getHeight())); setLocationRelativeTo(owner);
    }
    private static JPanel field(String label, JComponent input) {
        JPanel p = Theme.clear(new BorderLayout(0, 5)); JLabel caption = Theme.label(label, 13, true, Theme.INK); caption.setLabelFor(input);
        input.getAccessibleContext().setAccessibleName(label); p.add(caption, BorderLayout.NORTH); p.add(input, BorderLayout.CENTER); return p;
    }
    private static void addRow(JPanel box, GridBagConstraints row, JComponent value) { box.add(value, row); row.gridy++; }
    private void mode() { codeRow.setVisible(!create.isSelected()); keyRow.setVisible(create.isSelected()); enter.setText(create.isSelected() ? "建立跨網路房間" : "加入這個房間"); message.setText(" "); pack(); }
    void busy(boolean value) {
        for (JComponent component : new JComponent[]{address, nickname, code, key, create, join, enter}) component.setEnabled(!value);
        message.setForeground(Theme.MUTED); message.setText(value ? "正在連到共用房間，請稍等…" : " ");
    }
    void error(String text) {
        String safe = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        message.setForeground(new Color(0xA43B2D)); message.setText("<html>" + safe + "</html>");
    }
}
