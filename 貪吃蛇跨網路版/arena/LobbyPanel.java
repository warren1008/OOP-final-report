package arena;

import java.awt.*;
import java.awt.event.ActionListener;
import java.awt.geom.*;
import java.net.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

final class LobbyPanel extends JPanel {
    record Connection(boolean hosting, boolean online, String name, String address, int port, String roomCode) {}
    interface Start { void connect(Connection request); }
    private final Start start;
    private final ArenaPoster poster = new ArenaPoster();
    private final Theme.Field name = new Theme.Field("輸入你的名字", "");
    private final Theme.Field host = new Theme.Field("輸入朋友給你的 IP", "");
    private final Theme.Field onlineHost = new Theme.Field("伺服器 IP 或網域", "");
    private final Theme.Field roomCode = new Theme.Field("8 碼", "");
    private final Theme.Field port = new Theme.Field("5277", "5277");
    private final Theme.Button enter = new Theme.Button("建立房間並開始　→",true);
    private final JLabel message = Theme.label(" ",12,false,Theme.MUTED);
    private final JLabel hint = Theme.label("開房後，把「房間資訊」傳給朋友。",13,false,Theme.MUTED);
    private final JToggleButton hostMode = mode("建立房間"), joinMode = mode("加入房間");
    private final JCheckBox onlineMode = new JCheckBox("跨網路");
    private final JPanel identity = Theme.clear(new BorderLayout(10,0));
    private final JPanel endpoint = Theme.clear(new BorderLayout(10,0));
    private final JPanel instructions = guide();
    private boolean hosting = true;

    LobbyPanel(Start start) {
        super(new BorderLayout(0,16));
        this.start=start;
        setBackground(Theme.CANVAS);
        setBorder(new EmptyBorder(22,24,16,24));
        JPanel main=Theme.clear(new BorderLayout(18,0));
        main.add(poster,BorderLayout.CENTER);
        Theme.Card card=new Theme.Card(new GridBagLayout(),Theme.PAPER,Theme.LINE,26);
        card.setPreferredSize(new Dimension(328,400));
        JPanel form=Theme.clear(new GridBagLayout());
        GridBagConstraints row=new GridBagConstraints();
        row.gridx=0; row.gridy=0; row.weightx=1; row.fill=GridBagConstraints.HORIZONTAL;
        JPanel heading=Theme.clear(new BorderLayout(10,0));
        heading.add(Theme.label("一起來玩吧",26,true,Theme.INK), BorderLayout.CENTER);
        onlineMode.setOpaque(false);
        onlineMode.setFont(Theme.font(13,true));
        onlineMode.setForeground(Theme.INK);
        onlineMode.setToolTipText("使用兩邊都能連到的線上伺服器。");
        heading.add(onlineMode, BorderLayout.EAST);
        addRow(form,row,heading,0);
        ButtonGroup group=new ButtonGroup(); group.add(hostMode); group.add(joinMode);
        hostMode.setSelected(true);
        Theme.Card tabs=new Theme.Card(new GridLayout(1,2,3,0),Theme.SOFT,null,13);
        tabs.setBorder(new EmptyBorder(3,3,3,3)); tabs.add(hostMode); tabs.add(joinMode);
        tabs.setPreferredSize(new Dimension(0,42)); addRow(form,row,tabs,17);
        name.getAccessibleContext().setAccessibleName("你的名字");
        host.getAccessibleContext().setAccessibleName("房主 IP");
        onlineHost.getAccessibleContext().setAccessibleName("伺服器位址");
        roomCode.getAccessibleContext().setAccessibleName("房間代碼");
        port.getAccessibleContext().setAccessibleName("連線埠");
        addRow(form,row,identity,18);
        addRow(form,row,endpoint,13);
        addRow(form,row,hint,7);
        enter.setPreferredSize(new Dimension(0,47)); addRow(form,row,enter,19);
        message.setPreferredSize(new Dimension(0,34)); addRow(form,row,message,4);
        GridBagConstraints full=new GridBagConstraints();
        full.weightx=1; full.fill=GridBagConstraints.HORIZONTAL; full.insets=new Insets(14,21,5,21);
        card.add(form,full); main.add(card,BorderLayout.EAST);
        add(main,BorderLayout.CENTER); add(instructions,BorderLayout.SOUTH);
        configureEndpoint();
        hostMode.addActionListener(e->changeMode(true)); joinMode.addActionListener(e->changeMode(false));
        onlineMode.addActionListener(e->changeMode(hosting));
        ActionListener submit=e->submit();
        enter.addActionListener(submit); name.addActionListener(submit);
        host.addActionListener(submit); port.addActionListener(submit);
        onlineHost.addActionListener(submit); roomCode.addActionListener(submit);
        name.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { preview(); }
            public void removeUpdate(DocumentEvent e) { preview(); }
            public void changedUpdate(DocumentEvent e) { preview(); }
            private void preview() { poster.setNickname(name.getText()); }
        });
    }
    @Override public void doLayout() {
        instructions.setVisible(getHeight() >= 490);
        super.doLayout();
    }
    private static JToggleButton mode(String text) {
        JToggleButton b=new JToggleButton(text) {
            @Override protected void paintComponent(Graphics original) {
                Graphics2D g=(Graphics2D)original.create(); Theme.smooth(g);
                if (isSelected()) { g.setColor(Theme.PAPER); g.fillRoundRect(1,1,getWidth()-2,getHeight()-2,9,9); }
                if (isFocusOwner()) { g.setColor(Theme.MUTED); g.drawRoundRect(1,1,getWidth()-3,getHeight()-3,9,9); }
                g.dispose(); super.paintComponent(original);
            }
        };
        b.setOpaque(false); b.setContentAreaFilled(false); b.setBorderPainted(false); b.setFocusPainted(false);
        b.setFont(Theme.font(14,true)); b.setForeground(Theme.INK);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)); return b;
    }
    private static void addRow(JPanel box,GridBagConstraints c,JComponent comp,int top) {
        c.insets=new Insets(top,0,0,0); box.add(comp,c); c.gridy++;
    }
    private static JPanel field(String caption, JTextField input) {
        JPanel box=Theme.clear(new BorderLayout(0,5));
        JLabel label=Theme.label(caption,13,true,Theme.INK); label.setLabelFor(input);
        box.add(label,BorderLayout.NORTH); box.add(input,BorderLayout.CENTER); return box;
    }
    private void changeMode(boolean create) {
        hosting=create; message.setText(" "); configureEndpoint();
        enter.setText(hosting ? "建立房間並開始　→" : "加入對戰　→");
        String joinHint=onlineMode.isSelected() ? "填線上伺服器位址、埠號和房間代碼。"
                : "填朋友給你的 IP，連線埠也要一樣。";
        hint.setText(hosting ? "開房後，把「房間資訊」傳給朋友。" : joinHint);
    }
    private void configureEndpoint() {
        boolean online=onlineMode.isSelected();
        identity.removeAll();
        identity.add(field("你的名字",name),BorderLayout.CENTER);
        if (online && !hosting) {
            JPanel codeBox=field("房間代碼",roomCode);
            codeBox.setPreferredSize(new Dimension(100,64));
            identity.add(codeBox,BorderLayout.EAST);
        }
        identity.revalidate(); identity.repaint();

        endpoint.removeAll();
        JPanel portBox=field("連線埠",port);
        if (hosting && !online) endpoint.add(portBox,BorderLayout.CENTER);
        else {
            endpoint.add(online ? field("伺服器位址",onlineHost) : field("房主 IP",host),BorderLayout.CENTER);
            portBox.setPreferredSize(new Dimension(76,64)); endpoint.add(portBox,BorderLayout.EAST);
        }
        endpoint.revalidate(); endpoint.repaint();
    }
    private void submit() {
        if (!enter.isEnabled()) return;
        boolean online=onlineMode.isSelected();
        Theme.Field addressInput=online ? onlineHost : host;
        String nickname=name.getText().strip(), address=addressInput.getText().strip();
        if (nickname.isEmpty() || nickname.codePointCount(0,nickname.length())>20) {
            error("先取個 1 到 20 字的名字吧。"); name.requestFocusInWindow(); return;
        }
        if ((online || !hosting) && address.isEmpty()) {
            error(online ? "請填線上伺服器的 IP 或網域。" : "請填朋友給你的 IP。");
            addressInput.requestFocusInWindow(); return;
        }
        String code=online && !hosting ? ArenaWire.normalizeRoomCode(roomCode.getText()) : "";
        if (online && !hosting && !ArenaWire.validRoomCode(code)) {
            error(ArenaWire.ROOM_CODE_HINT); roomCode.requestFocusInWindow(); return;
        }
        int number;
        try { number=Integer.parseInt(port.getText().strip()); if(number<1 || number>65535) throw new NumberFormatException(); }
        catch(NumberFormatException ex) { error("連線埠請填 1 到 65535，不確定就用 5277。"); port.requestFocusInWindow(); return; }
        busy(true); start.connect(new Connection(hosting,online,nickname,address,number,code));
    }
    void busy(boolean value) {
        for (JComponent c : new JComponent[]{enter,name,host,onlineHost,roomCode,port,hostMode,joinMode,onlineMode}) c.setEnabled(!value);
        message.setForeground(Theme.MUTED); message.setText(value ? "正在幫你連進房間…" : " ");
    }
    void error(String text) {
        message.setForeground(new Color(0xA43B2D));
        String safe=text.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;");
        message.setText("<html>"+safe+"</html>"); message.setToolTipText(text);
    }
    private static JPanel guide() {
        Theme.Card strip=new Theme.Card(new GridLayout(1,3,0,0),Theme.PAPER,Theme.LINE,16);
        strip.setPreferredSize(new Dimension(0,64));
        strip.add(tip(0,"控制方向","滑鼠／方向鍵，空白鍵加速"));
        strip.add(tip(1,"吃到就生效","加速、穿透各持續 10 秒"));
        strip.add(tip(2,"使用技能","炸彈、偷取用 Q／W／E"));
        return strip;
    }
    private static JPanel tip(int kind,String title,String detail) {
        JPanel box=Theme.clear(new FlowLayout(FlowLayout.LEFT,12,10));
        box.setBorder(new EmptyBorder(0,8,0,0));
        JComponent icon=new JComponent() {
            @Override protected void paintComponent(Graphics original) {
                Graphics2D g=(Graphics2D)original.create(); Theme.smooth(g);
                Color[] colors={new Color(0xE5EEE0),new Color(0xF8ECCB),new Color(0xFAE6DA)};
                g.setColor(colors[kind]); g.fillRoundRect(0,2,37,37,11,11); g.setColor(Theme.INK); g.setStroke(new BasicStroke(1.7f));
                if(kind==0) {
                    g.drawRoundRect(12,9,13,23,10,10); g.drawLine(18,10,18,17); g.drawLine(13,18,24,18);
                } else if(kind==1) {
                    g.setColor(Theme.snake(3)); g.fillOval(11,15,11,11); g.setColor(Theme.snake(0)); g.fillOval(23,9,6,6);
                    g.setColor(Theme.snake(2)); g.fillOval(21,27,5,5);
                } else {
                    g.drawOval(8,10,21,21); g.drawOval(15,17,7,7); g.drawLine(24,12,27,9);
                }
                g.dispose();
            }
        };
        icon.setPreferredSize(new Dimension(37,40)); box.add(icon);
        JPanel copy=Theme.clear(new GridLayout(2,1));
        copy.add(Theme.label(title,13,true,Theme.INK)); copy.add(Theme.label(detail,12,false,Theme.MUTED));
        box.add(copy); return box;
    }
}
