package arena;

import java.awt.*;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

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
