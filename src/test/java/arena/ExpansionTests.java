package arena;

import static arena.TestSupport.*;
import java.util.*;
import javax.swing.*;

final class ExpansionTests {
    static FrameState observed(long tick,boolean alive,int respawns) {
        return new FrameState(tick,1050,List.of(new FrameState.Snake(9,"音效",0,alive,0,1,List.of(new FrameState.Point(0,0)),List.of(),0,0,false,
                new FrameState.LifeRecord(tick,12,respawns,alive?List.of():List.of(FrameState.DeathCause.WALL)))),List.of());
    }
    static void run() throws Exception {
        WorldFixture f=new WorldFixture();int id=f.player("life",0,0,0,12);f.meal(id,FrameState.Kind.MEGA_GROWTH);f.step();
        check(f.snake(id).life().peakLength()==22,"server records highest length after growth");
        f.meal(id,FrameState.Kind.DIET_FOOD);f.step();check(f.snake(id).life().peakLength()==22&&f.snake(id).length()==12,"shrinking does not erase lifetime peak");
        WorldFixture.set(f.player(id),"angle",0.0);WorldFixture.set(f.player(id),"targetAngle",0.0);
        f.body(id,new FrameState.Point(1038,0),new FrameState.Point(1029,0),new FrameState.Point(1020,0),new FrameState.Point(1011,0));f.bareStep();
        check(f.snake(id).life().causes().contains(FrameState.DeathCause.WALL),"actual collision records wall cause");
        FrameState.LifeRecord dead=f.snake(id).life();for(int i=0;i<8;i++)f.bareStep();
        check(f.snake(id).life().equals(dead),"death freezes server lifetime record while world keeps running");
        f.world.respawn(id);check(f.snake(id).life().respawns()==1&&f.snake(id).life().elapsedTicks()==0&&f.snake(id).life().peakLength()==12&&f.snake(id).life().causes().isEmpty(),"same-id respawn resets life and increments connection count");

        f=new WorldFixture();int owner=f.player("owner",-600,0,0,4),victim=f.player("multi",1038,0,0,1);f.bomb(owner,1042.5,0,1);f.bareStep();
        check(f.snake(victim).life().causes().equals(List.of(FrameState.DeathCause.WALL,FrameState.DeathCause.BOMB)),"same tick preserves both bomb and wall causes");
        FrameState snapshot=f.world.snapshot();check(ArenaWire.readFrame(ProtocolTests.input(ArenaWire.encode(snapshot))).equals(snapshot),"V5 transports complete death record over codec");
        f=new WorldFixture();id=f.player("self",0,0,0,4);f.body(id,new FrameState.Point(0,0),new FrameState.Point(-9,0),new FrameState.Point(-18,0),new FrameState.Point(4.5,0));f.bareStep();
        check(f.snake(id).life().causes().contains(FrameState.DeathCause.SELF),"self collision has distinct cause");
        f=new WorldFixture();int one=f.player("one",-4.5,0,0,4),two=f.player("two",4.5,0,Math.PI,4);f.bareStep();
        check(f.snake(one).life().causes().contains(FrameState.DeathCause.OTHER)&&f.snake(two).life().causes().contains(FrameState.DeathCause.OTHER),"simultaneous other-snake collisions retain symmetric causes");
        for(FrameState.LifeRecord bad:List.of(new FrameState.LifeRecord(-1,12,0,List.of()),new FrameState.LifeRecord(100,12,0,List.of()),
                new FrameState.LifeRecord(0,0,0,List.of()),new FrameState.LifeRecord(0,12,-1,List.of()),
                new FrameState.LifeRecord(0,12,0,List.of(FrameState.DeathCause.WALL,FrameState.DeathCause.WALL)),
                new FrameState.LifeRecord(0,12,0,List.of(FrameState.DeathCause.SELF)))) {
            FrameState malformed=new FrameState(1,1050,List.of(new FrameState.Snake(1,"bad",0,true,0,1,List.of(new FrameState.Point(0,0)),List.of(),0,0,false,bad)),List.of());
            rejects(java.io.IOException.class,()->ArenaWire.readFrame(ProtocolTests.input(ArenaWire.encode(malformed))),"invalid lifetime metadata rejected");
        }

        List<GameAudio.Cue> sounds=new ArrayList<>();GameAudio audio=new GameAudio(sounds::add);
        audio.onSnapshot(observed(1,true,0),9);audio.onSnapshot(observed(2,false,0),9);check(sounds.isEmpty(),"audio is muted by default without opening a device");
        audio.setMuted(false);audio.onSnapshot(null,-1);audio.onSnapshot(observed(3,true,0),9);audio.onSnapshot(observed(4,false,0),9);audio.onSnapshot(observed(4,false,0),9);
        audio.onSnapshot(observed(5,true,1),9);audio.onSnapshot(observed(5,true,1),9);
        check(sounds.equals(List.of(GameAudio.Cue.DEATH,GameAudio.Cue.RESPAWN)),"death and respawn sounds fire once across duplicate snapshots");
        audio.setMuted(true);audio.cue(GameAudio.Cue.CLICK);audio.close();audio.setMuted(false);audio.cue(GameAudio.Cue.SUCCESS);
        check(sounds.size()==2,"mute and close suppress later sound events");
        byte[] pcm=GameAudio.pcm(GameAudio.Cue.SUCCESS);check(pcm.length==13230&&!Arrays.equals(pcm,new byte[pcm.length]),"generated short PCM cue has non-silent samples and bounded duration");

        for(PracticeLesson lesson:PracticeLesson.values()) {
            PracticeSession practice=new PracticeSession(lesson);long preview=practice.frame().tick();practice.step();
            check(practice.frame().tick()==preview,"practice preview stays paused for "+lesson);
            practice.start();
            if(lesson==PracticeLesson.BOMB){for(int i=0;i<40;i++)practice.step();practice.skill(0);check(!practice.complete(),"placing bomb is not immediate lesson success");}
            if(lesson==PracticeLesson.THIEF)practice.skill(0);
            int steps=0;while(!practice.complete()&&!practice.failed()&&steps++<600)practice.step();
            check(practice.complete()&&!practice.failed(),"actual isolated world completes "+lesson);
            long done=practice.frame().tick();practice.step();check(practice.frame().tick()==done,"completed practice stops simulation "+lesson);
        }
        ObserverTests.edt(()->{
            MatchPanel panel=new MatchPanel(v->{},v->{},()->{},()->{},()->{});panel.open(false,5277);
            FrameState.Snake deadMe=observed(10,false,0).snakes().get(0);
            FrameState.Snake a=new FrameState.Snake(1,"A",1,true,0,1,List.of(new FrameState.Point(300,0)));
            FrameState.Snake b=new FrameState.Snake(2,"B",2,true,0,1,List.of(new FrameState.Point(-300,0)));
            panel.update(new FrameState(10,1050,List.of(deadMe,a,b),List.of()),9);
            ((JButton)WorldFixture.get(panel,"watch")).doClick();ArenaView view=(ArenaView)WorldFixture.get(panel,"view");
            check((boolean)WorldFixture.get(panel,"spectating")&&WorldFixture.get(view,"watchedId").equals(1),"dead player can spectate existing live player");
            panel.update(new FrameState(11,1050,List.of(deadMe,b),List.of()),9);
            check(WorldFixture.get(view,"watchedId").equals(2),"departed watch target falls back to another live player");
            panel.update(new FrameState(12,1050,List.of(deadMe),List.of()),9);
            check(WorldFixture.get(view,"watchedId")==null,"no living targets gives full-map overview");
            panel.update(observed(13,true,1),9);
            check(!(boolean)WorldFixture.get(panel,"spectating")&&!(boolean)WorldFixture.get(view,"watching"),"respawn exits spectator mode and restores own camera");panel.close();
        });
        System.out.println("PASS expansion: authoritative life/death, simultaneous causes, spectator fallback, sound deduplication and four real-world practice lessons");
    }
}
