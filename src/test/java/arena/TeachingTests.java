package arena;

import static arena.TestSupport.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.JLabel;
import javax.swing.Timer;

final class TeachingTests {
    static String text(Object target,String field) { return ((JLabel)WorldFixture.get(target,field)).getText(); }
    static FrameState frame(long tick,boolean alive,int id) {
        FrameState.Snake source=ObserverTests.frame(id,alive).snakes().get(0);
        return new FrameState(tick,1050,List.of(source),List.of());
    }
    static void run() throws Exception {
        ObserverTests.edt(()->{
            AtomicLong now=new AtomicLong(5_000_000_000L);
            TeachingPanel measured=new TeachingPanel(()->4,now::get);
            measured.onSnapshot(frame(41,true,17),17);
            now.addAndGet(125_000_000L); measured.refreshAge();
            check(text(measured,"age").equals("距通知 125 ms"),"notification age uses monotonic local clock, not Tick or ping");
            check(text(measured,"tick").contains("#41")&&text(measured,"phase").contains("AliveState"),"teaching uses actual snapshot tick and server alive flag");
            measured.onSnapshot(frame(42,false,17),17);
            check(text(measured,"phase").contains("EliminatedState")&&text(measured,"transition").contains("存活 → 出局"),"observed death updates State explanation");
            measured.onSnapshot(frame(43,true,17),17);
            check(text(measured,"transition").contains("出局 → 重生"),"observed same-id respawn updates transition");
            measured.disconnected();
            check(text(measured,"phase").equals("連線已中斷")&&text(measured,"tick").equals("更新：—")&&text(measured,"age").equals("距通知：—"),"disconnect clears stale identity/tick/age");
            check(!((Timer)WorldFixture.get(measured,"clock")).isRunning(),"disconnect stops teaching refresh timer");

            MatchPanel panel=new MatchPanel(v->{},v->{},v->{},()->{},()->{},()->{});
            ArenaModel model=(ArenaModel)WorldFixture.get(panel,"model");
            TeachingPanel actual=(TeachingPanel)WorldFixture.get(panel,"teaching");
            panel.open(false,5277); panel.update(frame(1,true,7),7);
            check(!panel.isTeachingVisible()&&model.listenerCount()==3,"teaching is opt-in with existing three real observers");
            for(int n=0;n<3;n++) {
                panel.setTeachingVisible(true); panel.setTeachingVisible(true);
                check(model.listenerCount()==4&&text(actual,"identity").contains("#7"),"show attaches exactly one real observer and reads latest identity");
                check(text(actual,"subscribers").endsWith("4"),"visible count includes actual teaching subscriber");
                panel.setTeachingVisible(false);
                check(model.listenerCount()==3&&!((Timer)WorldFixture.get(actual,"clock")).isRunning(),"hide detaches teaching and stops clock without removing game observers");
            }
            panel.setTeachingVisible(true);panel.lost("test EOF");
            check(panel.isTeachingVisible()&&model.listenerCount()==0&&text(actual,"subscribers").endsWith("0"),"visible disconnected teaching has zero subscriptions");
            check(text(actual,"phase").equals("連線已中斷"),"lost view never shows stale AliveState");
            panel.setTeachingVisible(false);panel.setTeachingVisible(true);
            check(model.listenerCount()==0,"toggling after loss cannot resubscribe a disconnected session");
            panel.open(false,5277);panel.update(frame(1,true,18),18);panel.setTeachingVisible(true);
            check(text(actual,"identity").contains("#18")&&!text(actual,"transition").contains("重生"),"reconnect clears prior identity and transition history");
            panel.close();
            check(model.listenerCount()==0&&!((Timer)WorldFixture.get(actual,"clock")).isRunning(),"close removes all observers and timer");

        });
        System.out.println("PASS teaching: real optional Observer, snapshot-based State, monotonic notification age, hide/loss/rejoin/close cleanup and consistent identity");
    }
}
