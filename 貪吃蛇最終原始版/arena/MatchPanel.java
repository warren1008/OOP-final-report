package arena;

import java.awt.*;
import java.awt.geom.*;
import java.net.*;
import java.util.Comparator;
import java.util.List;
import java.util.function.DoubleConsumer;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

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
    void openInternet(boolean owner, String code) {
        open(false, 0);
        roomLabel.setText((owner ? "你開的房間" : "已加入房間") + " · 房號 " + code);
    }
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
