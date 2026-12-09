package arena;

import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.*;
import java.io.IOException;
import java.net.*;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutionException;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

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
    private record Room(ArenaServer server,ArenaClient client,boolean hosting,String address,int port,List<String> localAddresses) implements AutoCloseable {
        @Override public void close() {
            client.close();
            if(server!=null) server.close();
        }
    }
    private void connect(LobbyPanel.Connection request) {
        practiceButton.setEnabled(false);audio.cue(GameAudio.Cue.CLICK);
        new SwingWorker<Room,Void>() {
            @Override protected Room doInBackground() throws IOException {
                boolean hosting=request.hosting();
                int port=request.port();
                ArenaServer server=hosting && !request.online() ? new ArenaServer(port) : null;
                String destination=server!=null ? "127.0.0.1" : request.address();
                try {
                    List<String> addresses=server!=null ? lanAddresses() : List.of();
                    ArenaClient client=request.online()
                            ? ArenaClient.online(destination,port,request.name(),hosting,request.roomCode())
                            : new ArenaClient(destination,port,request.name());
                    return new Room(server,client,hosting,destination,port,addresses);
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
                    match.open(result.hosting(),result.port());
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
        if(room==null || !room.hosting() || previous==null || previous.snakes().size()<2) return true;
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
        boolean localHost=room.server()!=null;
        String code=room.client().roomCode();
        boolean online=code!=null;
        JPanel details=Theme.clear(new GridBagLayout());
        GridBagConstraints c=new GridBagConstraints();
        c.gridx=0; c.gridy=0; c.fill=GridBagConstraints.HORIZONTAL; c.weightx=1; c.insets=new Insets(3,0,3,0);
        String addressLabel=online ? "線上伺服器位址" : localHost ? "把這個 IP 傳給朋友" : "房主 IP";
        details.add(Theme.label(addressLabel,14,true,Theme.INK),c);
        List<String> addresses=localHost ? room.localAddresses() : List.of(room.address());
        JComboBox<String> choice=new JComboBox<>((addresses.isEmpty()?List.of("127.0.0.1"):addresses).toArray(String[]::new));
        choice.setFont(Theme.font(15,false)); choice.getAccessibleContext().setAccessibleName(addressLabel); c.gridy++; details.add(choice,c);
        c.gridy++; details.add(Theme.label("連線埠　"+room.port(),14,true,Theme.INK),c);
        if(online) {
            c.gridy++; details.add(Theme.label("房間代碼　"+code,16,true,Theme.INK),c);
        } else if(localHost) {
            c.gridy++; details.add(Theme.label(addresses.isEmpty() ? "目前只能在這台電腦上加入。" : "朋友要和你連到同一個區網，再填這個 IP。",13,false,Theme.MUTED),c);
        }
        int action=JOptionPane.showOptionDialog(window,details,"房間資訊",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,
                null,new Object[]{"複製連線資訊","關閉"},"關閉");
        if(action==0 && room!=null) {
            String info=(online ? "線上伺服器 " : "房主 IP ")+choice.getSelectedItem()+"  /  連線埠 "+room.port();
            if(online) info+="  /  房間代碼 "+code;
            try { Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(info),null); }
            catch(IllegalStateException ex) { JOptionPane.showMessageDialog(window,info,"連線資訊",JOptionPane.INFORMATION_MESSAGE); }
        }
    }
}
