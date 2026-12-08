// Snake Arena：A1143349 第三版為基礎，WARREN1008 整理與擴充。
// 客戶端入口、連線與 Swing 遊戲畫面。
package arena;

import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import javax.sound.sampled.*;
import javax.swing.*;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

public final class Client implements AutoCloseable {
    public static void main(String[] args) {
        openLobby();
    }

    /** 啟動玩家大廳，可選擇加入房間或在本機開房。 */
    public static void openLobby() {
        SwingUtilities.invokeLater(SnakeArena::new);
    }

    private final Socket socket = new Socket();
    private final ScheduledExecutorService sender = Executors.newSingleThreadScheduledExecutor(
            job -> ArenaWire.daemon("arena-input", job));
    private final AtomicReference<Double> angle = new AtomicReference<>();
    private final ArenaWire.Actions actions = new ArenaWire.Actions();
    private final int id;
    private volatile FrameState latest;
    private volatile String error;
    private volatile boolean closed;
    private long lastSend;

    public Client(String host, int port, String name) throws IOException {
        String playerName = name == null ? "" : name.strip();
        if (!ArenaWire.validName(playerName)) throw new IOException(ArenaWire.NAME_HINT);
        if (host == null || host.isBlank()) throw new IOException("請填朋友給你的 IP。");
        if (port < 1 || port > 65535) throw new IOException("連線埠請填 1 到 65535，不確定就用 5277。");

        try {
            try {
                socket.connect(new InetSocketAddress(host.strip(), port), 5000);
            } catch (UnknownHostException ex) {
                throw new IOException("找不到這個房主，請看看 IP 有沒有打錯。", ex);
            } catch (IOException ex) {
                throw new IOException("連不上房間，請確認房主已開房、IP 和連線埠都填對了。", ex);
            }
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(5000);
            var out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            var deadline = new SocketReadDeadline(socket);
            var in = new DataInputStream(new BufferedInputStream(deadline));
            out.writeInt(ArenaWire.MAGIC);
            out.writeShort(ArenaWire.VERSION);
            out.writeUTF(playerName);
            out.flush();
            deadline.begin(5000);
            int status = in.readUnsignedByte();
            switch (status) {
                case ArenaWire.JOINED -> id = in.readInt();
                case ArenaWire.ROOM_FULL -> throw new IOException("房間已經有 5 人囉，等有人離開再試。");
                case ArenaWire.BAD_NAME -> throw new IOException(ArenaWire.NAME_HINT);
                default -> throw new IOException("你和房主的版本不一樣，請下載同一份遊戲再加入。");
            }
            socket.setSoTimeout(8000);
            lastSend = System.nanoTime();
            sender.scheduleWithFixedDelay(() -> send(out), 0, 40, TimeUnit.MILLISECONDS);
            ArenaWire.daemon("arena-snapshots", () -> receive(in, deadline)).start();
        } catch (SocketTimeoutException | EOFException ex) {
            close();
            throw new IOException("房間一直沒有回應，請問問房主是不是已經開房。", ex);
        } catch (IOException ex) {
            close();
            throw ex;
        }
    }

    public int id() {
        return id;
    }

    public FrameState frame() {
        return latest;
    }

    public String error() {
        return error;
    }

    public void steer(double heading) {
        if (Double.isFinite(heading)) angle.set(heading);
    }

    public void respawn() {
        enqueue(ArenaWire.RESPAWN);
    }

    public void setBoost(boolean held) { enqueue(held ? ArenaWire.BOOST_ON : ArenaWire.BOOST_OFF); }

    public void useSkill(int slot) {
        if (slot >= 0 && slot < FrameState.SKILL_SLOTS) enqueue(ArenaWire.FIRST_SKILL + slot);
    }

    private void enqueue(int action) {
        if (!closed && !actions.add(action)) terminate("剛剛的操作來不及送出，請回大廳重新加入。");
    }

    private void send(DataOutputStream out) {
        try {
            Double heading = angle.getAndSet(null);
            byte[] pending = actions.take();
            long now = System.nanoTime();
            if (pending.length > 0) ArenaWire.writeActions(out, pending);
            if (heading != null) {
                out.writeByte(ArenaWire.STEER);
                out.writeDouble(heading);
            }
            if (pending.length == 0 && heading == null) {
                if (now - lastSend < TimeUnit.SECONDS.toNanos(3)) return;
                out.writeByte(ArenaWire.HEARTBEAT);
            }
            out.flush();
            lastSend = now;
        } catch (IOException ex) {
            terminate("和房主斷線了，請回大廳重新加入。");
        }
    }

    private void receive(DataInputStream in, SocketReadDeadline deadline) {
        try {
            while (!closed) {
                deadline.begin(8000);
                FrameState next = ArenaWire.readFrame(in);
                if (latest != null && next.tick() < latest.tick()) throw new IOException("過期的房間狀態。");
                latest = next;
            }
        } catch (SocketTimeoutException ex) {
            terminate("等太久沒收到房間回應，請回大廳重新加入。");
        } catch (IOException ex) {
            terminate("和房主斷線了，請回大廳重新加入。");
        }
    }

    private synchronized void terminate(String message) {
        if (closed) return;
        closed = true;
        error = message;
        sender.shutdownNow();
        try {
            socket.close();
        } catch (IOException ignored) {}
    }

    @Override
    public void close() {
        terminate(null);
    }
}

final class SnakeArena {
    private final JFrame window = new JFrame("Snake Arena");
    private final CardLayout screens = new CardLayout();
    private final JPanel pages = new JPanel(screens);
    private final JLabel status = Theme.label("遊戲大廳",13,true,Theme.PAPER);
    private final Theme.Button teachingToggle = new Theme.Button("遊戲狀態",false);
    private final GameAudio audio=new GameAudio();
    private final Theme.Button soundToggle=new Theme.Button("音效：關",false),practiceButton=new Theme.Button("練習場",false);
    private final LobbyPanel lobby = new LobbyPanel(this::connect);
    private final MatchPanel match = new MatchPanel(this::steer, this::setBoost,this::useSkill,
            this::respawn, this::roomDialog, this::leave,audio);
    private final PracticePanel practice=new PracticePanel(audio,this::leavePractice);
    private final Timer refresh = new Timer(16,e->refresh());
    private Room room;
    private FrameState previous;

    SnakeArena() {
        window.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        window.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                if(confirmExit()) { practice.close();closeRoom(); match.close(); window.dispose(); }
            }
        });
        window.setIconImages(List.of(Theme.logo(32),Theme.logo(48),Theme.logo(128)));
        window.add(header(),BorderLayout.NORTH);
        pages.add(lobby,"lobby"); pages.add(match,"match");pages.add(practice,"practice"); window.add(pages,BorderLayout.CENTER);
        Rectangle screen=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        window.setMinimumSize(new Dimension(Math.min(screen.width,830),Math.min(screen.height,540)));
        window.setSize(Math.min(screen.width,1140),Math.min(screen.height,720));
        window.setLocationRelativeTo(null); window.setVisible(true);
        refresh.setCoalesce(true);
    }
    private JPanel header() {
        JPanel bar=new JPanel(new BorderLayout());
        bar.setBackground(Theme.INK); bar.setBorder(new EmptyBorder(10,24,10,24));
        JPanel brand=Theme.clear(new FlowLayout(FlowLayout.LEFT,0,0));
        brand.add(new JLabel(new ImageIcon(Theme.logo(43))));
        JLabel title = new JLabel("SNAKE ARENA");
        title.setFont(Theme.latin(23, true));
        title.setForeground(Theme.PAPER);
        title.setBorder(new EmptyBorder(0, 12, 0, 0));
        brand.add(title);
        bar.add(brand,BorderLayout.WEST);
        JPanel end=Theme.clear(new FlowLayout(FlowLayout.RIGHT,8,6));
        teachingToggle.setEnabled(false);
        teachingToggle.setFont(Theme.font(13,true));
        teachingToggle.setToolTipText("看看目前狀態，以及畫面上次更新的時間。");
        teachingToggle.addActionListener(e -> match.setTeachingVisible(!match.isTeachingVisible()));
        match.addPropertyChangeListener("teachingVisible",e -> teachingToggle.setText(Boolean.TRUE.equals(e.getNewValue()) ? "收起狀態" : "遊戲狀態"));
        end.add(teachingToggle);
        soundToggle.setFont(Theme.font(13,true));soundToggle.setToolTipText("想聽提示音就點一下，預設不會出聲。");
        soundToggle.addActionListener(e->{audio.setMuted(!audio.muted());refreshAudioButton();audio.cue(GameAudio.Cue.CLICK);match.focusField();});
        audio.onStatusChanged(this::refreshAudioButton);end.add(soundToggle);
        practiceButton.setFont(Theme.font(13,true));practiceButton.addActionListener(e->{
            if(room!=null)return;audio.cue(GameAudio.Cue.CLICK);practiceButton.setEnabled(false);practice.open();screens.show(pages,"practice");status.setText("練習中");
        });end.add(practiceButton);
        JButton guide = new JButton("食物與技能");
        guide.setFont(Theme.font(13,true));
        guide.setForeground(Theme.PAPER);
        guide.setContentAreaFilled(false);
        guide.setBorder(new EmptyBorder(2,10,2,10));
        guide.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        guide.addActionListener(e -> {
            if(practice.isShowing())practice.showGuide(window);else FoodGuide.show(window);
            match.focusField();
        });
        end.add(guide);
        Theme.Card pill=new Theme.Card(new FlowLayout(FlowLayout.CENTER,9,2),new Color(0x295044),new Color(0x537263),24);
        JLabel dot=new JLabel("●"); dot.setFont(Theme.latin(12,true)); dot.setForeground(Theme.GOLD);
        pill.add(dot); pill.add(status); end.add(pill); bar.add(end,BorderLayout.EAST); return bar;
    }
    private record Room(Server server,Client client,String address,int port,List<String> localAddresses) implements AutoCloseable {
        @Override public void close() {
            client.close();
            if(server!=null) server.close();
        }
    }
    private void connect(boolean hosting,String name,String address,int port) {
        practiceButton.setEnabled(false);audio.cue(GameAudio.Cue.CLICK);
        new SwingWorker<Room,Void>() {
            @Override protected Room doInBackground() throws IOException {
                Server server=hosting ? new Server(port) : null;
                String destination=hosting ? "127.0.0.1" : address;
                try {
                    List<String> addresses=hosting ? lanAddresses() : List.of();
                    Client client=new Client(destination,port,name);
                    return new Room(server,client,destination,port,addresses);
                } catch(IOException | RuntimeException ex) {
                    if(server!=null) server.close();
                    throw ex;
                }
            }
            @Override protected void done() {
                lobby.busy(false);
                try {
                    Room result=get();
                    if(!window.isDisplayable()) { result.close(); return; }
                    room=result; previous=null;
                    match.open(hosting,port);
                    teachingToggle.setEnabled(true);
                    status.setText("正在對戰"); screens.show(pages,"match"); match.focusField(); refresh.start();
                } catch(ExecutionException ex) {
                    practiceButton.setEnabled(true);
                    Throwable cause=ex.getCause();
                    lobby.error(cause instanceof IOException ? cause.getMessage() : "連不上房間，請確認網路後再試一次。");
                } catch(InterruptedException ex) {
                    practiceButton.setEnabled(true);
                    Thread.currentThread().interrupt(); lobby.error("這次沒有連上，想玩可以再試一次。");
                }
            }
        }.execute();
    }
    private static List<String> lanAddresses() {
        List<InetAddress> addresses=new ArrayList<>();
        try {
            var interfaces=NetworkInterface.getNetworkInterfaces();
            while(interfaces!=null && interfaces.hasMoreElements()) {
                NetworkInterface nic=interfaces.nextElement();
                if(!nic.isUp() || nic.isLoopback()) continue;
                nic.inetAddresses().filter(a->a instanceof Inet4Address && !a.isLinkLocalAddress()).forEach(addresses::add);
            }
        } catch(SocketException ignored) { }
        return addresses.stream().sorted(Comparator.comparing(a->!a.isSiteLocalAddress())).map(InetAddress::getHostAddress).distinct().toList();
    }
    private void refresh() {
        if(room==null) return;
        String issue=room.client().error();
        if(issue!=null) {
            match.lost(issue); status.setText("已離線"); refresh.stop(); return;
        }
        FrameState frame=room.client().frame();
        if(frame!=null && frame!=previous) {
            previous=frame; match.update(frame,room.client().id());
        }
    }
    private void steer(double angle) { if(room!=null) room.client().steer(angle); }
    private void setBoost(boolean held) { if(room!=null)room.client().setBoost(held); }
    private void useSkill(int slot) {
        if(room==null)return;
        FrameState frame=room.client().frame();
        if(frame!=null&&frame.snakes().stream().anyMatch(s->s.id()==room.client().id()&&s.alive()&&slot>=0&&slot<s.skills().size()))audio.cue(GameAudio.Cue.CLICK);
        room.client().useSkill(slot);
    }
    private void respawn() { if(room!=null) room.client().respawn(); }
    private void leave() {
        if(confirmExit()) {
            closeRoom(); screens.show(pages,"lobby"); status.setText("遊戲大廳");
        }
    }
    private boolean confirmExit() {
        if(room==null || room.server()==null || previous==null || previous.snakes().size()<2) return true;
        return JOptionPane.showOptionDialog(window,"你是房主，離開後大家都會斷線。要關房嗎？","關閉房間",
                JOptionPane.YES_NO_OPTION,JOptionPane.QUESTION_MESSAGE,null,
                new Object[]{"關閉房間","繼續玩"},"繼續玩")==0;
    }
    private void closeRoom() {
        refresh.stop(); match.reset(); previous=null;
        teachingToggle.setEnabled(false);
        practiceButton.setEnabled(true);
        if(room!=null) { room.close(); room=null; }
    }
    private void leavePractice(){screens.show(pages,"lobby");status.setText("遊戲大廳");practiceButton.setEnabled(true);}
    private void refreshAudioButton(){soundToggle.setText(audio.muted()?"音效：關":audio.unavailable()?"音效開不了":"音效：開");}
    private void roomDialog() {
        if(room==null) return;
        boolean hosting=room.server()!=null;
        JPanel details=Theme.clear(new GridBagLayout());
        GridBagConstraints c=new GridBagConstraints();
        c.gridx=0; c.gridy=0; c.fill=GridBagConstraints.HORIZONTAL; c.weightx=1; c.insets=new Insets(3,0,3,0);
        details.add(Theme.label(hosting ? "把這個 IP 傳給朋友" : "房主 IP",14,true,Theme.INK),c);
        List<String> addresses=hosting ? room.localAddresses() : List.of(room.address());
        JComboBox<String> choice=new JComboBox<>((addresses.isEmpty()?List.of("127.0.0.1"):addresses).toArray(String[]::new));
        choice.setFont(Theme.font(15,false)); choice.getAccessibleContext().setAccessibleName("房主 IP"); c.gridy++; details.add(choice,c);
        c.gridy++; details.add(Theme.label("連線埠　"+room.port(),14,true,Theme.INK),c);
        if(hosting) {
            c.gridy++; details.add(Theme.label(addresses.isEmpty() ? "目前只能在這台電腦上加入。" : "朋友要和你連到同一個區網，再填這個 IP。",13,false,Theme.MUTED),c);
        }
        int action=JOptionPane.showOptionDialog(window,details,"房間資訊",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,
                null,new Object[]{"複製連線資訊","關閉"},"關閉");
        if(action==0 && room!=null) {
            String info="房主 IP "+choice.getSelectedItem()+"  /  連線埠 "+room.port();
            try { Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(info),null); }
            catch(IllegalStateException ex) { JOptionPane.showMessageDialog(window,info,"連線資訊",JOptionPane.INFORMATION_MESSAGE); }
        }
    }
}

final class LobbyPanel extends JPanel {
    interface Start { void connect(boolean hosting, String name, String host, int port); }
    private final Start start;
    private final ArenaPoster poster = new ArenaPoster();
    private final Theme.Field name = new Theme.Field("輸入你的名字", "");
    private final Theme.Field host = new Theme.Field("輸入朋友給你的 IP", "");
    private final Theme.Field port = new Theme.Field("5277", "5277");
    private final Theme.Button enter = new Theme.Button("建立房間並開始　→",true);
    private final JLabel message = Theme.label(" ",12,false,Theme.MUTED);
    private final JLabel hint = Theme.label("開房後，把「房間資訊」傳給朋友。",13,false,Theme.MUTED);
    private final JToggleButton hostMode = mode("建立房間"), joinMode = mode("加入房間");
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
        JLabel title=Theme.label("一起來玩吧",26,true,Theme.INK);
        addRow(form,row,title,0);
        ButtonGroup group=new ButtonGroup(); group.add(hostMode); group.add(joinMode);
        hostMode.setSelected(true);
        Theme.Card tabs=new Theme.Card(new GridLayout(1,2,3,0),Theme.SOFT,null,13);
        tabs.setBorder(new EmptyBorder(3,3,3,3)); tabs.add(hostMode); tabs.add(joinMode);
        tabs.setPreferredSize(new Dimension(0,42)); addRow(form,row,tabs,17);
        name.getAccessibleContext().setAccessibleName("你的名字");
        host.getAccessibleContext().setAccessibleName("房主 IP");
        port.getAccessibleContext().setAccessibleName("連線埠");
        addRow(form,row,field("你的名字",name),18);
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
        ActionListener submit=e->submit();
        enter.addActionListener(submit); name.addActionListener(submit);
        host.addActionListener(submit); port.addActionListener(submit);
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
        hint.setText(hosting ? "開房後，把「房間資訊」傳給朋友。" : "填朋友給你的 IP，連線埠也要一樣。");
    }
    private void configureEndpoint() {
        endpoint.removeAll();
        JPanel portBox=field("連線埠",port);
        if (hosting) endpoint.add(portBox,BorderLayout.CENTER);
        else {
            endpoint.add(field("房主 IP",host),BorderLayout.CENTER);
            portBox.setPreferredSize(new Dimension(76,64)); endpoint.add(portBox,BorderLayout.EAST);
        }
        endpoint.revalidate(); endpoint.repaint();
    }
    private void submit() {
        if (!enter.isEnabled()) return;
        String nickname=name.getText().strip(), address=host.getText().strip();
        if (nickname.isEmpty() || nickname.codePointCount(0,nickname.length())>20) {
            error("先取個 1 到 20 字的名字吧。"); name.requestFocusInWindow(); return;
        }
        if (!hosting && address.isEmpty()) { error("請填朋友給你的 IP。"); host.requestFocusInWindow(); return; }
        int number;
        try { number=Integer.parseInt(port.getText().strip()); if(number<1 || number>65535) throw new NumberFormatException(); }
        catch(NumberFormatException ex) { error("連線埠請填 1 到 65535，不確定就用 5277。"); port.requestFocusInWindow(); return; }
        busy(true); start.connect(hosting,nickname,address,number);
    }
    void busy(boolean value) {
        for (JComponent c : new JComponent[]{enter,name,host,port,hostMode,joinMode}) c.setEnabled(!value);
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

final class MatchPanel extends JPanel implements ArenaSnapshotListener, AutoCloseable {
    private final ArenaModel model = new ArenaModel();
    private final GameAudio audio;
    private final TeachingPanel teaching = new TeachingPanel(model::listenerCount);
    private ArenaModel.Subscription teachingSubscription;
    private final List<ArenaModel.Subscription> subscriptions = new java.util.ArrayList<>();
    private final ArenaView view;
    private final SkillBar skillBar = new SkillBar();
    private final Scoreboard scores=new Scoreboard();
    private final JLabel roomLabel=Theme.label("",13,true,Theme.MUTED);
    private final JLabel resultTitle=new JLabel("",SwingConstants.CENTER);
    private final JLabel resultText=Theme.label("",15,false,Theme.MUTED);
    private final JPanel shade;
    private final Theme.Button retry=new Theme.Button("再玩一次",true);
    private final Theme.Button leaveOverlay=new Theme.Button("返回大廳",false);
    private final Theme.Button roomInfo=new Theme.Button("房間資訊",false);
    private final Theme.Button watch=new Theme.Button("觀戰",false);
    private final JPanel watchBar=Theme.clear(new FlowLayout(FlowLayout.LEFT,6,0));
    private final JComboBox<WatchTarget> watchTargets=new JComboBox<>();
    private boolean spectating,updatingWatch;
    private boolean disconnected;
    private boolean opened;

    MatchPanel(DoubleConsumer steer, java.util.function.IntConsumer skill,
               Runnable restart, Runnable room, Runnable leave) {
        this(steer,skill,restart,room,leave,new GameAudio());
    }
    MatchPanel(DoubleConsumer steer, java.util.function.IntConsumer skill,
               Runnable restart, Runnable room, Runnable leave,GameAudio audio) {
        this(steer,held->{},skill,restart,room,leave,audio);
    }
    MatchPanel(DoubleConsumer steer,java.util.function.Consumer<Boolean> boost, java.util.function.IntConsumer skill,
               Runnable restart, Runnable room, Runnable leave,GameAudio audio) {
        super(new BorderLayout(0,11));
        this.audio=audio;
        setBackground(Theme.CANVAS);
        setBorder(new EmptyBorder(14,20,11,20));
        view=new ArenaView(steer, boost,skill);
        JPanel field=new JPanel() {
            @Override public void doLayout() {
                for(Component child:getComponents()) child.setBounds(0,0,getWidth(),getHeight());
            }
            @Override public boolean isOptimizedDrawingEnabled() { return false; }
            @Override protected void paintChildren(Graphics original) {
                Graphics2D g=(Graphics2D)original.create(); Theme.smooth(g);
                Shape border=new RoundRectangle2D.Double(.5,.5,getWidth()-1,getHeight()-1,20,20);
                g.clip(border); super.paintChildren(g); g.setClip(null);
                g.setColor(Theme.LINE); g.draw(border); g.dispose();
            }
        };
        field.setLayout(null); field.setOpaque(false);
        shade=new JPanel(new GridBagLayout()) {
            @Override protected void paintComponent(Graphics original) {
                Graphics2D g=(Graphics2D)original.create();
                g.setColor(new Color(23,53,40,100)); g.fillRect(0,0,getWidth(),getHeight()); g.dispose();
            }
        };
        shade.setOpaque(false); shade.setVisible(false);
        Theme.Card box=new Theme.Card(new GridBagLayout(),Theme.PAPER,Theme.LINE,23);
        box.setBorder(new EmptyBorder(22,25,24,25));
        GridBagConstraints row=new GridBagConstraints(); row.gridx=0; row.fill=GridBagConstraints.HORIZONTAL;
        resultTitle.setForeground(Theme.INK);
        row.gridy=0; box.add(resultTitle,row);
        resultText.setHorizontalAlignment(SwingConstants.CENTER);
        row.gridy++; row.insets=new Insets(5,0,18,0); box.add(resultText,row);
        JPanel actions=Theme.clear(new FlowLayout(FlowLayout.CENTER,7,0));
        actions.add(retry); actions.add(watch);actions.add(leaveOverlay);
        row.gridy++; row.insets=new Insets(0,0,0,0); box.add(actions,row); shade.add(box);
        field.add(shade); field.add(view);
        JPanel boardColumn=Theme.clear(new BorderLayout(0,8));
        boardColumn.add(teaching,BorderLayout.NORTH); boardColumn.add(field,BorderLayout.CENTER);
        Theme.Button backResult=new Theme.Button("回看紀錄",false),watchRetry=new Theme.Button("再玩",true);
        watchTargets.setFont(Theme.font(13,false));watchTargets.setPreferredSize(new Dimension(170,30));
        watchTargets.getAccessibleContext().setAccessibleName("選擇觀戰玩家");
        watchBar.add(Theme.label("觀戰",13,true,Theme.INK));watchBar.add(watchTargets);watchBar.add(backResult);watchBar.add(watchRetry);
        watchBar.setVisible(false);boardColumn.add(watchBar,BorderLayout.SOUTH);
        watch.addActionListener(e->{audio.cue(GameAudio.Cue.CLICK);spectating=true;shade.setVisible(false);watchBar.setVisible(true);revalidate();updateWatch();});
        backResult.addActionListener(e->{audio.cue(GameAudio.Cue.CLICK);stopWatch();shade.setVisible(true);});
        watchRetry.addActionListener(e->{audio.cue(GameAudio.Cue.CLICK);restart.run();});
        watchTargets.addActionListener(e->{if(!updatingWatch&&spectating){WatchTarget target=(WatchTarget)watchTargets.getSelectedItem();view.watch(target==null?null:target.id());}});
        JPanel stage=Theme.clear(new BorderLayout(14,0));
        stage.add(boardColumn,BorderLayout.CENTER); stage.add(scores,BorderLayout.EAST);
        add(stage,BorderLayout.CENTER);
        JPanel toolbar=Theme.clear(new BorderLayout(8,0));
        toolbar.add(skillBar,BorderLayout.WEST);
        toolbar.add(roomLabel,BorderLayout.CENTER);
        JPanel tools=Theme.clear(new FlowLayout(FlowLayout.RIGHT,6,0));
        Theme.Button exit=new Theme.Button("離開房間",false);
        tools.add(roomInfo); tools.add(exit); toolbar.add(tools,BorderLayout.EAST);
        add(toolbar,BorderLayout.SOUTH);
        retry.addActionListener(e->{ audio.cue(GameAudio.Cue.CLICK);retry.setEnabled(false); restart.run(); });
        roomInfo.addActionListener(e->{ room.run(); focusField(); });
        exit.addActionListener(e->{ leave.run(); focusField(); });
        leaveOverlay.addActionListener(e->leave.run());
    }
    void focusField() { if (view.isShowing() && !shade.isVisible()) view.requestFocusInWindow(); }
    void open(boolean hosting,int port) {
        reset();
        opened=true;
        subscriptions.add(model.subscribe(view));
        subscriptions.add(model.subscribe(scores));
        subscriptions.add(model.subscribe(this));
        subscriptions.add(model.subscribe(audio));
        roomLabel.setText((hosting ? "房主" : "已加入房間")+" · "+port);
    }
    boolean isTeachingVisible() { return teaching.isVisible(); }
    void setTeachingVisible(boolean visible) {
        boolean old=teaching.isVisible();
        teaching.setVisible(visible);
        if(visible && opened && teachingSubscription==null) teachingSubscription=model.subscribe(teaching);
        if(!visible && teachingSubscription!=null) { teachingSubscription.close(); teachingSubscription=null; }
        if(!visible) teaching.clear();
        teaching.refreshAge(); teaching.visibilityChanged();
        firePropertyChange("teachingVisible",old,visible);
        revalidate(); repaint(); focusField();
    }
    void update(FrameState frame,int id) {
        if(disconnected) return;
        model.publish(frame,id);
    }
    @Override public void onSnapshot(FrameState frame,int id) {
        if (frame == null) { skillBar.update(List.of(), false,0); return; }
        FrameState.Snake me=frame.snakes().stream().filter(s->s.id()==id).findFirst().orElse(null);
        if(me==null) return;
        boolean foodBoost=me.alive()&&me.boostUntilTick()>0&&me.boostUntilTick()>=frame.tick();
        skillBar.update(me.alive() ? me.skills() : List.of(), me.alive() && me.boosting(),
                foodBoost ? Math.max(1,(me.boostUntilTick()-frame.tick()+24)/FrameState.TICKS_PER_SECOND) : 0,
                me.alive()&&me.boostHeld()&&!me.boosting());
        if(!me.alive()) {
            resultText.setText("<html><div style='text-align:center;width:260px'>出局原因："+me.life().reason()+"<br>這次撐了 "+String.format(java.util.Locale.ROOT,"%.2f",me.life().elapsedTicks()/25.0)
                    +" 秒 · 最長 "+me.life().peakLength()+" 節<br>結束時 "+me.length()+" 節 · 進房後再玩 "+me.life().respawns()+" 次</div></html>");
        }
        if(!me.alive() && !shade.isVisible()&&!spectating) {
            resultTitle.setFont(Theme.font(30,true)); resultTitle.setText("這次出局了");
            retry.setVisible(true);watch.setVisible(true);retry.setEnabled(true); shade.setVisible(true);
            retry.requestFocusInWindow();
        } else if(me.alive() && (shade.isVisible()||spectating)) {
            stopWatch();
            shade.setVisible(false); view.requestFocusInWindow();
        }
        if(spectating)updateWatch();
    }
    private record WatchTarget(Integer id,String label) { @Override public String toString(){return label;} }
    private void updateWatch() {
        FrameState current=(FrameState)model.current();
        if(current==null)return;
        java.util.List<WatchTarget> targets=current.snakes().stream().filter(FrameState.Snake::alive)
                .map(s->new WatchTarget(s.id(),PlayerMarker.name(s))).toList();
        if(targets.isEmpty())targets=List.of(new WatchTarget(null,"看看全場（大家都出局了）"));
        WatchTarget selected=(WatchTarget)watchTargets.getSelectedItem();
        boolean same=watchTargets.getItemCount()==targets.size();
        for(int i=0;same&&i<targets.size();i++)same=targets.get(i).equals(watchTargets.getItemAt(i));
        if(!same) {
            updatingWatch=true;watchTargets.removeAllItems();for(WatchTarget target:targets)watchTargets.addItem(target);
            if(selected!=null)for(WatchTarget target:targets)if(java.util.Objects.equals(target.id(),selected.id()))watchTargets.setSelectedItem(target);
            updatingWatch=false;
        }
        WatchTarget target=(WatchTarget)watchTargets.getSelectedItem();view.watch(target==null?null:target.id());
    }
    private void stopWatch() {spectating=false;watchBar.setVisible(false);view.stopWatching();revalidate();}
    void lost(String reason) {
        boolean observed=teaching.isVisible();
        reset(); disconnected=true;
        teaching.disconnected();
        if(observed) setTeachingVisible(true);
        resultTitle.setFont(Theme.font(24,true)); resultTitle.setText("連線中斷了");
        String safe=reason.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;");
        resultText.setText("<html><div style='text-align:center;width:260px'>"+safe+"</div></html>"); retry.setVisible(false);watch.setVisible(false); shade.setVisible(true); roomInfo.setEnabled(false);
        roomLabel.setText("●  已離線"); leaveOverlay.requestFocusInWindow();
    }
    void reset() {
        opened=false;
        stopWatch();updatingWatch=true;watchTargets.removeAllItems();updatingWatch=false;
        setTeachingVisible(false);
        model.publish(null,-1);
        for (ArenaModel.Subscription subscription : subscriptions) subscription.close();
        subscriptions.clear();
        teaching.clear();
        view.reset(); scores.update(null,-1); skillBar.update(List.of(), false,0); disconnected=false;
        roomInfo.setEnabled(true); shade.setVisible(false);
    }
    @Override public void close() { reset(); model.close();audio.close(); }
    private static final class SkillBar extends JPanel {
        private List<FrameState.Kind> inventory = List.of();
        private boolean boosting;
        private long boostSeconds;
        private boolean boostBlocked;

        SkillBar() {
            setOpaque(false);
            setPreferredSize(new Dimension(363, 40));
            setToolTipText("按住空白鍵加速會消耗長度；吃閃電有 10 秒免費加速。兩種都是 1.7 倍，食物期間不扣長度。");
            getAccessibleContext().setAccessibleName("技能欄與加速狀態");
        }
        void update(List<FrameState.Kind> skills, boolean active,long seconds) {
            update(skills,active,seconds,false);
        }
        void update(List<FrameState.Kind> skills, boolean active,long seconds,boolean blocked) {
            if (skills.equals(inventory) && active == boosting && seconds == boostSeconds && blocked==boostBlocked) return;
            inventory = skills;
            boosting = active;
            boostSeconds = seconds;
            boostBlocked=blocked;
            getAccessibleContext().setAccessibleDescription(
                    String.join("、", skills.stream().map(FoodGuide::name).toList()));
            repaint();
        }
        @Override protected void paintComponent(Graphics original) {
            super.paintComponent(original);
            Graphics2D g = (Graphics2D) original.create();
            Theme.smooth(g);
            int y = (getHeight() - 32) / 2;
            for (int i = 0; i < 3; i++) {
                int x = i * 82;
                boolean filled = i < inventory.size();
                g.setColor(filled ? Theme.PAPER : Theme.SOFT);
                g.fillRoundRect(x, y, 77, 32, 10, 10);
                g.setColor(Theme.LINE);
                g.drawRoundRect(x, y, 77, 32, 10, 10);
                g.setColor(filled ? Theme.INK : Theme.MUTED);
                g.setFont(Theme.latin(14, true));
                g.drawString("QWE".substring(i, i + 1), x + 8, y + 21);
                if (filled) {
                    FrameState.Kind kind = inventory.get(i);
                    ArenaView.paintFoodIcon(g, kind, x + 33, y + 16, 8);
                    g.setColor(Theme.INK);
                    g.setFont(Theme.font(12,true));
                    g.drawString(FoodGuide.name(kind), x + 46, y + 21);
                } else {
                    g.setColor(Theme.MUTED);
                    g.drawLine(x + 43, y + 16, x + 51, y + 16);
                }
            }
            g.setColor(boosting ? Theme.INK : Theme.PAPER);
            g.fillRoundRect(251, y, 108, 32, 10, 10);
            g.setColor(boosting ? Theme.GOLD : Theme.LINE);
            g.drawRoundRect(251, y, 108, 32, 10, 10);
            g.setColor(boosting ? Theme.GOLD : Theme.MUTED);
            g.setFont(Theme.font(12,true));
            g.drawString(boosting ? (boostSeconds>0 ? "食物加速 "+boostSeconds+" 秒" : "空白鍵加速中") : boostBlocked ? "長度不夠加速" : "按住空白加速", 258, y + 21);
            g.dispose();
        }
    }
    private static final class Scoreboard extends JPanel implements ArenaSnapshotListener {
        private FrameState frame;
        private int myId;
        private List<FrameState.Snake> ranks=List.of();
        Scoreboard() {
            setPreferredSize(new Dimension(240,400)); setOpaque(false);
            getAccessibleContext().setAccessibleName("即時長度排行榜與大家在哪裡");
        }
        void update(FrameState value,int id) {
            frame=value; myId=id;
            ranks=frame==null ? List.of() : frame.snakes().stream().filter(FrameState.Snake::alive)
                    .sorted(Comparator.comparingInt(FrameState.Snake::length).reversed().thenComparingInt(FrameState.Snake::id)).toList();
            repaint();
        }
        @Override public void onSnapshot(FrameState frame,int id) { update(frame,id); }
        @Override protected void paintComponent(Graphics original) {
            Graphics2D g=(Graphics2D)original.create(); Theme.smooth(g);
            int w=getWidth(),h=getHeight();
            g.setColor(Theme.PAPER); g.fillRoundRect(0,0,w-1,h-1,20,20);
            g.setColor(Theme.LINE); g.drawRoundRect(0,0,w-1,h-1,20,20);
            FrameState.Snake me=frame==null ? null : frame.snakes().stream().filter(s->s.id()==myId).findFirst().orElse(null);
            boolean compact=h<490;
            int scoreHeight=compact ? 46 : 90;
            g.setColor(Theme.INK); g.fillRoundRect(10,10,w-20,scoreHeight,15,15);
            Shape old=g.getClip(); g.clip(new RoundRectangle2D.Double(10,10,w-20,scoreHeight,15,15));
            g.setColor(new Color(255,255,255,22));
            for(int r:new int[]{22,37,52,67}) g.drawOval(w-35-r,75-r,2*r,2*r);
            g.setClip(old);
            g.setFont(Theme.font(13,true)); g.setColor(new Color(0xC8DECB)); g.drawString("我的長度",23,compact ? 29 : 35);
            g.setColor(Color.WHITE); g.setFont(Theme.latin(compact ? 28 : 44,true));
            String length=me==null ? "—" : Integer.toString(me.length());
            int scoreX=compact ? 119 : 22;
            g.drawString(length,scoreX,scoreHeight-9); int scoreWidth=g.getFontMetrics().stringWidth(length);
            g.setColor(Theme.GOLD); g.setFont(Theme.font(14,true)); g.drawString("節",scoreX+8+scoreWidth,scoreHeight-10);
            int titleY=scoreHeight+(compact ? 31 : 43);
            g.setColor(Theme.INK); g.setFont(Theme.font(19,true)); g.drawString("長度排行榜",16,titleY);
            String live=(frame==null ? 0 : frame.snakes().size())+" / 5";
            g.setFont(Theme.latin(14,true)); g.setColor(Theme.MUTED); g.drawString(live,w-16-g.getFontMetrics().stringWidth(live),titleY-1);
            int y=titleY+12, rh=compact ? Math.min(30,Math.max(21,(h-235)/5)) : 36;
            for (int i=0;i<ranks.size();i++) {
                FrameState.Snake s=ranks.get(i); int mid=y+rh/2;
                if(s.id()==myId) { g.setColor(Theme.SOFT); g.fillRoundRect(9,y,w-18,rh-2,10,10); }
                g.setFont(Theme.latin(14,true)); g.setColor(Theme.MUTED); g.drawString(""+(i+1),19,mid+5);
                g.setColor(Theme.snake(s.colorIndex())); g.fillOval(39,mid-8,17,17);
                g.setColor(Color.WHITE); g.fillOval(46,mid-7,7,7); g.fillOval(50,mid-1,7,7);
                g.setColor(Theme.INK); g.fillOval(49,mid-5,3,3); g.fillOval(53,mid+1,3,3);
                g.setFont(Theme.font(compact ? 13 : 14,s.id()==myId)); g.drawString(Theme.fit(PlayerMarker.name(s),g.getFontMetrics(),w-131),65,mid+5);
                String number=Integer.toString(s.length()); g.setFont(Theme.latin(16,true));
                g.drawString(number,w-20-g.getFontMetrics().stringWidth(number),mid+6); y+=rh;
            }
            if(ranks.isEmpty()) { g.setFont(Theme.font(13,false)); g.setColor(Theme.MUTED); g.drawString("等其他人加入…",17,y+18); }
            int divider=Math.max(compact ? 142 : 189,y+10);
            g.setColor(Theme.LINE); g.drawLine(16,divider,w-16,divider);
            g.setColor(Theme.INK); g.setFont(Theme.font(16,true)); g.drawString("大家在哪裡",16,divider+27);
            g.setColor(Theme.MUTED); g.setFont(Theme.font(11,false));
            g.drawString("雙圈就是你",w-16-g.getFontMetrics().stringWidth("雙圈就是你"),divider+26);
            g.drawString("看編號就知道是誰",16,divider+43);
            double top=divider+46, size=Math.min(Math.min(w-48,h-top-14),175);
            if(size>30) radar(g,w/2.0,top+(h-top-8)/2.0,size/2.0);
            g.dispose();
        }
        private void radar(Graphics2D g,double cx,double cy,double r) {
            Ellipse2D circle=new Ellipse2D.Double(cx-r,cy-r,r*2,r*2);
            g.setColor(new Color(0xEBF2E7)); g.fill(circle);
            g.setColor(new Color(0xCAD9C8));
            for(double f:new double[]{.36,.69,1.0}) g.draw(new Ellipse2D.Double(cx-r*f,cy-r*f,2*r*f,2*r*f));
            g.draw(new Line2D.Double(cx-r,cy,cx+r,cy)); g.draw(new Line2D.Double(cx,cy-r,cx,cy+r));
            if(frame==null) return;
            List<FrameState.Snake> visible=frame.snakes().stream().filter(s->s.alive()&&!s.body().isEmpty()).toList();
            for(FrameState.Snake s:visible) {
                FrameState.Point head=s.body().get(0);
                double x=cx+r*head.x()/frame.radius(),y=cy+r*head.y()/frame.radius();
                if(s.id()==myId) { g.setColor(Theme.INK); g.draw(new Ellipse2D.Double(x-6,y-6,12,12)); }
                g.setColor(Theme.snake(s.colorIndex())); g.fill(new Ellipse2D.Double(x-3.5,y-3.5,7,7));
            }
            List<Rectangle2D> occupied=new java.util.ArrayList<>();
            for(FrameState.Snake s:visible) {
                FrameState.Point head=s.body().get(0);
                double x=cx+r*head.x()/frame.radius(),y=cy+r*head.y()/frame.radius();
                String label=PlayerMarker.label(s);
                g.setFont(Theme.latin(11,true));
                double width=g.getFontMetrics().stringWidth(label)+6;
                Rectangle2D best=null; double bestCost=Double.POSITIVE_INFINITY;
                for(double[] offset:new double[][]{{8,-17},{-width-8,-17},{8,6},{-width-8,6},{-width/2,-28},{-width/2,17},{18,-7},{-width-18,-7}}) {
                    double lx=Math.max(cx-r,Math.min(cx+r-width,x+offset[0]));
                    double ly=Math.max(cy-r,Math.min(cy+r-15,y+offset[1]));
                    Rectangle2D box=new Rectangle2D.Double(lx,ly,width,15);
                    double cost=0;
                    for(Rectangle2D used:occupied) {
                        Rectangle2D overlap=box.createIntersection(new Rectangle2D.Double(used.getX()-2,used.getY()-2,used.getWidth()+4,used.getHeight()+4));
                        if(!overlap.isEmpty()) cost+=overlap.getWidth()*overlap.getHeight();
                    }
                    for(FrameState.Snake other:visible) {
                        FrameState.Point p=other.body().get(0);
                        if(box.intersects(cx+r*p.x()/frame.radius()-5,cy+r*p.y()/frame.radius()-5,10,10)) cost+=500;
                    }
                    if(cost<bestCost) { best=box; bestCost=cost; }
                    if(cost==0) break;
                }
                occupied.add(best);
                g.setColor(Theme.MUTED);g.draw(new Line2D.Double(x,y,best.getCenterX(),best.getCenterY()));
                g.setColor(Theme.PAPER);g.fill(best);
                g.setColor(Theme.INK);g.drawString(label,(float)best.getX()+3,(float)best.getY()+11);
            }
        }
    }
}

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

final class ArenaPoster extends JPanel {
    private final List<Point2D.Double> trail = new ArrayList<>();
    private String nickname = "";
    ArenaPoster() {
        setOpaque(false);
        Path2D curve = new Path2D.Double();
        curve.moveTo(-57, 458);
        curve.curveTo(48, 457, 162, 419, 140, 350);
        curve.curveTo(117, 286, 171, 244, 222, 264);
        curve.curveTo(287, 287, 291, 360, 373, 360);
        curve.curveTo(470, 360, 482, 279, 416, 211);
        PathIterator it = curve.getPathIterator(null, 0.3);
        double[] pos = new double[6];
        double lastX = 0, lastY = 0, gap = 0;
        while (!it.isDone()) {
            int type = it.currentSegment(pos);
            if (type == PathIterator.SEG_MOVETO) trail.add(new Point2D.Double(pos[0], pos[1]));
            else {
                double length = Point2D.distance(lastX,lastY,pos[0],pos[1]);
                for (double d = 17 - gap; d <= length; d += 17)
                    trail.add(new Point2D.Double(lastX + (pos[0]-lastX)*d/length, lastY+(pos[1]-lastY)*d/length));
                gap = (gap + length) % 17;
            }
            lastX=pos[0]; lastY=pos[1]; it.next();
        }
        trail.add(new Point2D.Double(lastX,lastY));
    }
    void setNickname(String name) { nickname=name.strip(); repaint(); }
    @Override protected void paintComponent(Graphics original) {
        Graphics2D g = (Graphics2D) original.create();
        Theme.smooth(g);
        int w = getWidth(), h = getHeight();
        Shape card = new RoundRectangle2D.Double(0.5,0.5,w-1,h-1,26,26);
        g.clip(card);
        g.setPaint(new GradientPaint(0,0,new Color(0xF1F6E8),w,h,new Color(0xDCEEDC)));
        g.fillRect(0,0,w,h);
        double scale = Math.min(w/580.0, h/465.0);
        double ox = (w - 580*scale) * 0.5, oy = (h - 465*scale) * 0.58;
        int step = Math.max(20,(int)Math.round(31*scale));
        g.setColor(new Color(74,121,87,25));
        for (int x = 12; x < w; x += step) g.drawLine(x,0,x,h);
        for (int y = 12; y < h; y += step) g.drawLine(0,y,w,y);
        Graphics2D a = (Graphics2D) g.create();
        a.translate(ox,oy); a.scale(scale,scale);
        // The edge of the circular playfield sweeps through the far corner.
        a.setStroke(new BasicStroke(2f,0,0,1,new float[]{7,8},0));
        a.setColor(new Color(95,143,110,70));
        a.draw(new Ellipse2D.Double(-385,-150,1040,1040));
        for (int[] cross : new int[][]{{87,174},{338,143},{39,354},{260,411},{544,245}}) {
            a.setColor(new Color(122,157,124,110)); a.setStroke(new BasicStroke(1.5f));
            a.drawLine(cross[0]-4,cross[1],cross[0]+4,cross[1]);
            a.drawLine(cross[0],cross[1]-4,cross[0],cross[1]+4);
        }
        double[][] dots={{62,238,5,1},{101,208,8,3},{291,192,5,2},{540,105,6,4},
                {330,244,8,3},{505,300,7,1},{232,349,6,4},{70,328,6,0},{334,416,5,2},
                {517,388,8,3},{463,439,4,0},{28,112,4,2},{546,190,5,2}};
        for (double[] dot : dots) {
            double x=dot[0],y=dot[1],r=dot[2];
            a.setColor(new Color(42,81,58,20)); a.fill(new Ellipse2D.Double(x-r,y-r+2,2*r,2*r));
            a.setColor(Theme.snake((int)dot[3])); a.fill(new Ellipse2D.Double(x-r,y-r,2*r,2*r));
            a.setColor(new Color(255,255,255,145)); a.fill(new Ellipse2D.Double(x-r*.48,y-r*.6,r*.65,r*.42));
        }
        for (int i=0;i<trail.size();i++) {
            Point2D p=trail.get(i); double r=radius(i);
            a.setColor(new Color(48,85,57,29));
            a.fill(new Ellipse2D.Double(p.getX()-r+2,p.getY()-r+6,r*2,r*2));
        }
        for (int i=0;i<trail.size();i++) {
            Point2D p=trail.get(i); float x=(float)p.getX(), y=(float)p.getY(), r=(float)radius(i);
            a.setPaint(new RadialGradientPaint(x-r*.31f,y-r*.43f,r*1.55f,
                    new float[]{0,.62f,1},new Color[]{new Color(0xFF8766),new Color(0xEF684B),new Color(0xC64633)}));
            a.fill(new Ellipse2D.Double(x-r,y-r,r*2,r*2));
            if (i%3==0 && i<trail.size()-2) {
                a.setColor(new Color(255,209,170,125));
                a.fill(new Ellipse2D.Double(x-r*.30,y-r*.70,5,3));
            }
        }
        Graphics2D face=(Graphics2D)a.create();
        face.translate(416,211); face.rotate(-2.32);
        for(int side : new int[]{-1,1}) {
            face.setColor(new Color(130,66,45,75)); face.fillOval(2,side*16-11,26,24);
            face.setColor(Theme.PAPER); face.fillOval(3,side*16-13,25,24);
            face.setColor(new Color(0x263C32)); face.fillOval(15,side*16-8,11,13);
            face.setColor(Color.WHITE); face.fillOval(20,side*16-6,4,4);
        }
        face.dispose();
        String tag=nickname.isEmpty() ? "你的名字" : nickname;
        a.setFont(Theme.font(14,true));
        FontMetrics fm=a.getFontMetrics(); tag=Theme.fit(tag,fm,145);
        int tw=fm.stringWidth(tag)+24;
        a.setColor(Theme.INK); a.fillRoundRect(412-tw/2,139,tw,29,16,16);
        a.fillPolygon(new int[]{407,417,412},new int[]{166,166,173},3);
        a.setColor(Color.WHITE); a.drawString(tag,412-fm.stringWidth(tag)/2,159);
        a.dispose();
        int inset = Math.max(21,Math.min(40,w/15));
        g.setFont(Theme.font(13,true)); g.setColor(Theme.MUTED);
        g.drawString("場 地 預 覽",inset, inset+6);
        g.setFont(Theme.font(Math.min(44,Math.max(30,w/13)),true)); g.setColor(Theme.INK);
        g.drawString("圓形競技場",inset,inset+59);
        // Compact occupancy tag, styled like a printed ticket.
        int by = h-45;
        g.setColor(new Color(255,254,249,240)); g.fillRoundRect(w-127,by,107,29,29,29);
        g.setColor(Theme.LINE); g.drawRoundRect(w-127,by,107,29,29,29);
        g.setColor(new Color(0x368261)); g.fillOval(w-115,by+10,8,8);
        g.setFont(Theme.font(12,true)); g.setColor(Theme.INK); g.drawString("1–5 人同場",w-100,by+19);
        g.setClip(null); g.setColor(Theme.LINE); g.draw(card);
        g.dispose();
    }
    private double radius(int i) {
        return i==trail.size()-1 ? 30 : 16+11.0*i/(trail.size()-1);
    }
}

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

final class PracticePanel extends JPanel implements ArenaSnapshotListener,AutoCloseable {
    private final GameAudio audio;
    private final ArenaModel model=new ArenaModel();
    private final List<ArenaModel.Subscription> subscriptions=new ArrayList<>();
    private final ArenaView view;
    private final JComboBox<PracticeLesson> lessons=new JComboBox<>(PracticeLesson.values());
    private final Theme.Button start=new Theme.Button("開始練習",true),retry=new Theme.Button("再試一次",false),next=new Theme.Button("下一題",false);
    private final JLabel instruction=Theme.label("",13,false,Theme.MUTED),progress=Theme.label("",15,true,Theme.INK),facts=Theme.label("",13,false,Theme.MUTED);
    private final EnumSet<PracticeLesson> completed=EnumSet.noneOf(PracticeLesson.class);
    private final Timer timer=new Timer(40,e->step());
    private PracticeSession session;
    private boolean opened;

    PracticePanel(GameAudio audio,Runnable leave) {
        super(new BorderLayout(0,10));this.audio=audio;
        setBackground(Theme.CANVAS);setBorder(new EmptyBorder(14,20,14,20));
        view=new ArenaView(a->{if(session!=null)session.steer(a);},held->{if(session!=null)session.setBoost(held);},slot->{if(session!=null)session.skill(slot);});
        Theme.Card top=new Theme.Card(new BorderLayout(0,7),Theme.PAPER,Theme.LINE,16);top.setBorder(new EmptyBorder(10,12,10,12));
        JPanel buttons=Theme.clear(new FlowLayout(FlowLayout.LEFT,7,0));
        lessons.setFont(Theme.font(14,true));lessons.getAccessibleContext().setAccessibleName("選擇練習題目");
        Theme.Button exit=new Theme.Button("返回大廳",false);
        buttons.add(lessons);buttons.add(start);buttons.add(retry);buttons.add(next);buttons.add(exit);
        top.add(buttons,BorderLayout.NORTH);top.add(instruction,BorderLayout.CENTER);add(top,BorderLayout.NORTH);
        add(view,BorderLayout.CENTER);
        JPanel bottom=Theme.clear(new GridLayout(2,1,0,4));bottom.add(progress);bottom.add(facts);add(bottom,BorderLayout.SOUTH);
        lessons.addActionListener(e->{if(opened)load();});
        start.addActionListener(e->{if(session!=null){audio.cue(GameAudio.Cue.CLICK);session.start();start.setEnabled(false);timer.start();view.requestFocusInWindow();}});
        retry.addActionListener(e->{audio.cue(GameAudio.Cue.CLICK);load();});
        next.addActionListener(e->{int index=lessons.getSelectedIndex();lessons.setSelectedIndex((index+1)%PracticeLesson.values().length);});
        exit.addActionListener(e->{audio.cue(GameAudio.Cue.CLICK);close();leave.run();});
        timer.setCoalesce(true);
    }
    void open(){
        if(opened)return;opened=true;
        subscriptions.add(model.subscribe(view));subscriptions.add(model.subscribe(this));subscriptions.add(model.subscribe(audio));load();
    }
    private void load(){
        timer.stop();model.publish(null,-1);session=new PracticeSession((PracticeLesson)lessons.getSelectedItem());
        instruction.setText("<html>這裡可以自己練，不用開房。"+session.lesson.instruction+"</html>");
        start.setEnabled(true);next.setEnabled(false);model.publish(session.frame(),1);view.practiceGoal(session.lesson.goal);
    }
    private void step(){
        if(!opened||session==null)return;
        session.step();model.publish(session.frame(),1);
        if(session.complete()||session.failed()) {
            timer.stop();
            if(session.complete()){completed.add(session.lesson);next.setEnabled(true);audio.cue(GameAudio.Cue.SUCCESS);}
            refreshProgress();
        }
    }
    @Override public void onSnapshot(FrameState frame,int id){
        if(frame==null)return;
        FrameState.Snake me=frame.snakes().get(0);
        facts.setText("<html>長度 "+me.length()+" 節 · 這次玩了 "+String.format(java.util.Locale.ROOT,"%.2f",me.life().elapsedTicks()/25.0)+" 秒 · 按住空白鍵加速會變短<br>食物加速不扣長度；炸彈、偷取按 Q／W／E</html>");
        refreshProgress();
    }
    private void refreshProgress(){
        if(session==null)return;
        String message=session.complete()?"成功了！來試試下一題吧。":session.failed()?"哎呀，"+session.frame().snakes().get(0).life().reason()+"，再試一次吧。":session.running()?"照著上面的提示試試看！":"先看看說明，再按「開始練習」。";
        progress.setText(message+"　已完成 "+completed.size()+" / "+PracticeLesson.values().length+" 題");
    }
    void showGuide(java.awt.Component owner){
        boolean resume=session!=null&&session.running();timer.stop();if(session!=null)session.pause();
        FoodGuide.show(owner);
        if(resume&&opened){session.start();timer.start();view.requestFocusInWindow();}
    }
    @Override public void close(){
        timer.stop();opened=false;model.publish(null,-1);for(var sub:subscriptions)sub.close();subscriptions.clear();
        session=null;view.reset();
    }
}

final class Theme {
    static final Color INK = new Color(0x193E34), MUTED = new Color(0x526C60),
            CANVAS = new Color(0xF6F6EE), PAPER = new Color(0xFFFEF9),
            LINE = new Color(0xD2DBCD), SOFT = new Color(0xE9EFE3), GOLD = new Color(0xF6D36C);
    static final Color[] SNAKES = {new Color(0xE95D43), new Color(0x327DDB),
            new Color(0x4CA982), new Color(0xE5A629), new Color(0x9A74D1)};
    private static final Set<String> FAMILIES = new HashSet<>(Arrays.asList(
            GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
    private static final String UI = first("Microsoft JhengHei UI", "Microsoft JhengHei", "PingFang TC",
            "Noto Sans CJK TC", "Dialog");
    private static final String LATIN = first("Bahnschrift", "Inter", "Arial", "Dialog");
    private Theme() {}

    private static String first(String... options) {
        return Arrays.stream(options).filter(FAMILIES::contains).findFirst().orElse("Dialog");
    }
    static Font font(int size, boolean bold) { return new Font(UI, bold ? Font.BOLD : Font.PLAIN, size); }
    static Font latin(int size, boolean bold) { return new Font(LATIN, bold ? Font.BOLD : Font.PLAIN, size); }
    static Color snake(int index) { return SNAKES[Math.floorMod(index, SNAKES.length)]; }
    static void smooth(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }
    static JPanel clear(LayoutManager layout) {
        JPanel p = new JPanel(layout);
        p.setOpaque(false);
        return p;
    }
    static JLabel label(String text, int size, boolean bold, Color color) {
        JLabel label = new JLabel(text);
        label.setFont(font(size, bold));
        label.setForeground(color);
        return label;
    }
    static class Card extends JPanel {
        final Color fill, outline;
        final int arc;
        Card(LayoutManager layout, Color fill, Color outline, int arc) {
            super(layout);
            this.fill = fill; this.outline = outline; this.arc = arc;
            setOpaque(false);
        }
        @Override protected void paintComponent(Graphics original) {
            Graphics2D g = (Graphics2D) original.create();
            smooth(g);
            g.setColor(fill);
            g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            if (outline != null) {
                g.setColor(outline);
                g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            }
            g.dispose();
            super.paintComponent(original);
        }
    }
    static final class Button extends JButton {
        private final boolean primary;
        Button(String text, boolean primary) {
            super(text);
            this.primary = primary;
            setOpaque(false);
            setBorder(new EmptyBorder(8, 14, 8, 14));
            setFocusPainted(false);
            setContentAreaFilled(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setFont(font(15, true));
            setForeground(primary ? Color.WHITE : INK);
        }
        @Override protected void paintComponent(Graphics original) {
            Graphics2D g = (Graphics2D) original.create();
            smooth(g);
            Color c = primary ? INK : PAPER;
            if (!isEnabled()) c = primary ? MUTED : SOFT;
            else if (getModel().isPressed()) c = primary ? INK.darker() : LINE;
            else if (getModel().isRollover()) c = primary ? new Color(0x285C4C) : SOFT;
            g.setColor(c);
            g.fillRoundRect(1, 1, getWidth()-3, getHeight()-3, 13, 13);
            g.setColor(isFocusOwner() ? new Color(0xC28A21) : primary ? INK : LINE);
            g.setStroke(new BasicStroke(isFocusOwner() ? 2f : 1f));
            g.drawRoundRect(1, 1, getWidth()-3, getHeight()-3, 13, 13);
            g.dispose();
            super.paintComponent(original);
        }
    }
    static final class Field extends JTextField {
        private final String placeholder;
        Field(String placeholder, String value) {
            super(value);
            this.placeholder = placeholder;
            setOpaque(false);
            setBorder(new EmptyBorder(7, 12, 7, 12));
            setFont(font(15, false)); setForeground(INK); setCaretColor(INK);
            setSelectionColor(new Color(0xCEE5D4));
            setPreferredSize(new Dimension(100, 42));
            addFocusListener(new java.awt.event.FocusAdapter() {
                @Override public void focusGained(java.awt.event.FocusEvent e) { repaint(); }
                @Override public void focusLost(java.awt.event.FocusEvent e) { repaint(); }
            });
        }
        @Override protected void paintComponent(Graphics original) {
            Graphics2D g = (Graphics2D) original.create();
            smooth(g); g.setColor(PAPER);
            g.fillRoundRect(1, 1, getWidth()-3, getHeight()-3, 12, 12);
            g.setColor(isFocusOwner() ? new Color(0x438567) : LINE);
            g.setStroke(new BasicStroke(isFocusOwner() ? 1.7f : 1f));
            g.drawRoundRect(1, 1, getWidth()-3, getHeight()-3, 12, 12);
            if (getText().isEmpty()) {
                g.setFont(getFont()); g.setColor(MUTED);
                g.drawString(placeholder, 13, (getHeight()-g.getFontMetrics().getHeight())/2+g.getFontMetrics().getAscent());
            }
            g.dispose();
            super.paintComponent(original);
        }
    }
    static BufferedImage logo(int size) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        smooth(g); g.scale(size/48.0,size/48.0);
        g.setColor(GOLD); g.fillRoundRect(0,0,48,48,14,14);
        Path2D s = new Path2D.Double();
        s.moveTo(9,33); s.curveTo(13,41,25,37,23,30); s.curveTo(21,25,14,27,15,21);
        s.curveTo(16,14,25,16,30,17);
        g.setStroke(new BasicStroke(6.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(INK); g.draw(s); g.fillOval(24,9,16,16);
        g.setColor(PAPER); g.fillOval(30,9,7,7); g.fillOval(34,14,7,7);
        g.setColor(INK); g.fillOval(34,11,3,3); g.fillOval(38,16,3,3);
        g.dispose();
        return image;
    }
    static String fit(String value, FontMetrics fm, int maxWidth) {
        if (fm.stringWidth(value) <= maxWidth) return value;
        int end = value.length();
        while (end > 0 && fm.stringWidth(value.substring(0,end) + "…") > maxWidth)
            end = value.offsetByCodePoints(end, -1);
        return value.substring(0,end) + "…";
    }
}

/** Same connection identity on the board, scoreboard and radar; independent of colour/rank. */
final class PlayerMarker {
    private PlayerMarker() {}
    static String label(FrameState.Snake snake) { return "#" + snake.id(); }
    static String name(FrameState.Snake snake) { return label(snake) + " " + snake.name(); }
}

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

/** Shared Observer contract; null frame clears the current session. Always called on EDT. */
interface ArenaSnapshotListener {
    void onSnapshot(FrameState frame, int myId);
}

/** Optional sound Observer; no device is opened while muted. Never blocks the Swing EDT. */
final class GameAudio implements ArenaSnapshotListener,AutoCloseable {
    enum Cue { CLICK, DEATH, RESPAWN, SUCCESS }
    private final Consumer<Cue> output;
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(8),job->ArenaWire.daemon("arena-audio",job),new ThreadPoolExecutor.DiscardPolicy());
    private volatile boolean muted=true,closed,unavailable;
    private volatile Clip active;
    private Runnable statusChanged=()->{};
    private int previousId=-1,previousRespawns;
    private Boolean previousAlive;

    GameAudio() { output=this::playAsync; }
    GameAudio(Consumer<Cue> output) { this.output=output; }
    void onStatusChanged(Runnable callback) { statusChanged=callback; }
    boolean muted() { return muted; }
    boolean unavailable() { return unavailable; }
    void setMuted(boolean value) {
        muted=value;
        if(value) { worker.getQueue().clear();Clip clip=active;if(clip!=null)clip.close(); }
    }
    void cue(Cue cue) { if(!muted&&!closed&&!unavailable)output.accept(cue); }
    @Override public void onSnapshot(FrameState frame,int id) {
        if(frame==null) { previousId=-1;previousAlive=null;return; }
        FrameState.Snake me=frame.snakes().stream().filter(s->s.id()==id).findFirst().orElse(null);
        if(me==null)return;
        if(previousId==id&&previousAlive!=null) {
            if(me.life().respawns()>previousRespawns)cue(Cue.RESPAWN);
            else if(previousAlive&&!me.alive())cue(Cue.DEATH);
        }
        previousId=id;previousAlive=me.alive();previousRespawns=me.life().respawns();
    }
    static byte[] pcm(Cue cue) {
        int samples=cue==Cue.SUCCESS?6615:2205;
        byte[] data=new byte[samples*2];double hz=switch(cue){case CLICK->660;case DEATH->220;case RESPAWN->880;case SUCCESS->1046;};
        for(int i=0;i<samples;i++) {
            double envelope=Math.sin(Math.PI*i/samples)*.18;
            short sample=(short)(Math.sin(2*Math.PI*hz*i/22050)*envelope*32767);
            data[i*2]=(byte)sample;data[i*2+1]=(byte)(sample>>8);
        }
        return data;
    }
    private void playAsync(Cue cue) {
        if(closed||muted||unavailable)return;
        worker.execute(()->{
            if(closed||muted||unavailable)return;
            try(Clip clip=AudioSystem.getClip()) {
                active=clip;byte[] data=pcm(cue);
                clip.open(new AudioFormat(22050,16,1,true,false),data,0,data.length);
                if(closed||muted)return;
                clip.start();
                long stop=System.nanoTime()+500_000_000L;
                while(!closed&&!muted&&clip.getFramePosition()<clip.getFrameLength()&&System.nanoTime()<stop)Thread.sleep(10);
            } catch(InterruptedException ex) { Thread.currentThread().interrupt(); }
            catch(LineUnavailableException|RuntimeException ex) {
                if(!closed&&!muted) { unavailable=true;javax.swing.SwingUtilities.invokeLater(()->{if(!closed)statusChanged.run();}); }
            } finally { active=null; }
        });
    }
    @Override public void close() {
        closed=true;muted=true;worker.getQueue().clear();Clip clip=active;if(clip!=null)clip.close();worker.shutdownNow();
    }
}
