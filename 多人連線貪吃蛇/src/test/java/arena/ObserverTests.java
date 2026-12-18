package arena;

import static arena.TestSupport.*;
import java.awt.event.*;
import java.util.*;
import java.util.concurrent.FutureTask;
import javax.swing.*;

final class ObserverTests {
    static void edt(Checked task) throws Exception {
        FutureTask<Void> future=new FutureTask<>(()->{task.run();return null;});
        SwingUtilities.invokeAndWait(future);future.get();
    }
    static FrameState frame(int id,boolean alive) {
        return new FrameState(alive ? 1 : 2,1050,List.of(new FrameState.Snake(id,"UI",0,alive,0,4,
                List.of(new FrameState.Point(0,0),new FrameState.Point(-9,0),new FrameState.Point(-18,0),new FrameState.Point(-27,0)),
                List.of(FrameState.Kind.BOMB,FrameState.Kind.THIEF),0,0,false)),List.of(),List.of());
    }
    static void key(ArenaView view,int key,boolean released) {
        KeyStroke stroke=KeyStroke.getKeyStroke(key,0,released);
        Object binding=view.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(stroke);
        view.getActionMap().get(binding).actionPerformed(new ActionEvent(view,ActionEvent.ACTION_PERFORMED,"test-binding"));
    }
    static void run() throws Exception {
        ArenaModel offEdt=new ArenaModel();
        rejects(IllegalStateException.class,()->offEdt.publish(null,-1),"Subject rejects non-EDT publication");
        edt(()->{
            ArenaModel model=new ArenaModel();List<FrameState> board=new ArrayList<>(),rank=new ArrayList<>();
            ArenaModel.Subscription a=model.subscribe((f,id)->{check(SwingUtilities.isEventDispatchThread(),"board callback EDT");board.add(f);});
            ArenaModel.Subscription b=model.subscribe((f,id)->rank.add(f));
            FrameState snapshot=frame(1,true);model.publish(snapshot,1);
            check(board.get(1)==snapshot&&rank.get(1)==snapshot,"both independent observers see identical immutable snapshot");
            model.publish(snapshot,1);check(board.size()==2&&rank.size()==2,"duplicate snapshot not rebroadcast");
            a.close();a.close();model.publish(null,-1);
            check(board.size()==2&&rank.size()==3&&rank.get(2)==null,"remove is idempotent and reset broadcasts");
            b.close();check(model.listenerCount()==0,"all observers removed");
            ArenaModel.Subscription[] self=new ArenaModel.Subscription[1];
            self[0]=model.subscribe((f,id)->{if(f!=null)self[0].close();});model.publish(snapshot,1);
            check(model.listenerCount()==0,"observer can detach during broadcast");model.close();
            rejects(IllegalStateException.class,()->model.subscribe((f,id)->{}),"closed model rejects new subscription");

            MatchPanel panel=new MatchPanel(v->{},v->{},()->{},()->{},()->{});
            ArenaModel actual=(ArenaModel)WorldFixture.get(panel,"model");
            ArenaView view=(ArenaView)WorldFixture.get(panel,"view");Object scores=WorldFixture.get(panel,"scores");
            check(view instanceof ArenaSnapshotListener&&scores instanceof ArenaSnapshotListener,"actual board and scoreboard implement common Observer interface");
            for(int session=0;session<3;session++) {
                panel.open(false,5277);check(actual.listenerCount()==4,"four real subscribers on open");
                FrameState f=frame(session+1,true);panel.update(f,session+1);
                check(WorldFixture.get(view,"current")==f&&WorldFixture.get(scores,"frame")==f,"real view and scoreboard updated through Subject");
                panel.reset();check(actual.listenerCount()==0&&WorldFixture.get(view,"current")==null&&WorldFixture.get(scores,"frame")==null,"reset clears both and detaches");
            }
            panel.open(false,5277);panel.update(frame(5,true),5);panel.lost("test EOF");
            check(actual.listenerCount()==0&&WorldFixture.get(view,"current")==null&&WorldFixture.get(scores,"frame")==null,"disconnect removes observers and stale board/rank");panel.close();

            List<Integer> slots=new ArrayList<>();List<Double> angles=new ArrayList<>();List<Boolean> boosts=new ArrayList<>();
            ArenaView controls=new ArenaView(angles::add,boosts::add,slots::add);controls.showFrame(frame(9,true),9);
            check(controls.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE,0,false))!=null,"space has a game action binding");
            key(controls,KeyEvent.VK_SPACE,false);key(controls,KeyEvent.VK_SPACE,false);key(controls,KeyEvent.VK_SPACE,true);key(controls,KeyEvent.VK_SPACE,true);
            check(boosts.equals(List.of(true,false)),"Space repeat sends only one press and one release");
            key(controls,KeyEvent.VK_SPACE,false);
            for(var listener:controls.getFocusListeners())listener.focusLost(new FocusEvent(controls,FocusEvent.FOCUS_LOST));
            check(boosts.equals(List.of(true,false,true,false)),"focus loss releases held Space exactly once");
            key(controls,KeyEvent.VK_Q,false);key(controls,KeyEvent.VK_Q,true);key(controls,KeyEvent.VK_W,false);key(controls,KeyEvent.VK_W,true);key(controls,KeyEvent.VK_E,false);key(controls,KeyEvent.VK_E,true);
            check(slots.equals(List.of(0,1,2)),"Q/W/E map to three correct slots");
            key(controls,KeyEvent.VK_UP,false);key(controls,KeyEvent.VK_UP,true);check(!angles.isEmpty()&&angles.get(0)==-Math.PI/2,"arrow binding angle");
            key(controls,KeyEvent.VK_SPACE,false);
            controls.showFrame(frame(9,false),9);
            check(boosts.equals(List.of(true,false,true,false,true,false)),"death clears held Space before spectating");key(controls,KeyEvent.VK_Q,false);
            check(slots.size()==3,"dead UI ignores game controls");
            key(controls,KeyEvent.VK_SPACE,false);check(boosts.size()==6,"dead UI cannot start boosting");
            controls.showFrame(frame(10,true),10);key(controls,KeyEvent.VK_SPACE,false);controls.reset();
            check(boosts.size()==8&&!boosts.get(7),"reset or leaving releases Space");
        });
        System.out.println("PASS P4 Observer/EDT: actual board+rank, remove/reset/reconnect/close and Swing input bindings/focus cleanup; no physical key-hold claim");
    }
}
