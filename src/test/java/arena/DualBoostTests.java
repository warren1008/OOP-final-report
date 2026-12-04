package arena;

import static arena.TestSupport.*;
import java.io.IOException;
import java.util.List;

final class DualBoostTests {
    static void step(WorldFixture f,int id) { FoodEffectTests.safeStep(f,id); }
    static double moved(FrameState.Point p,WorldFixture f,int id){return FoodEffectTests.distance(p,f.snake(id).body().get(0));}
    static void roundtrip(WorldFixture f)throws Exception {
        FrameState frame=f.world.snapshot();check(ArenaWire.readFrame(ProtocolTests.input(ArenaWire.encode(frame))).equals(frame),"both boost sources survive V5 roundtrip");
    }
    static void run()throws Exception {
        WorldFixture f=new WorldFixture();int id=f.player("manual",0,0,0,12);f.world.setBoost(id,true);
        check(f.snake(id).boostHeld()&&f.snake(id).boosting()&&f.snake(id).boostUntilTick()==0,"Space starts manual boost without food timer");
        boolean speed=true;
        for(int i=0;i<24;i++){FrameState.Point p=f.snake(id).body().get(0);step(f,id);speed&=Math.abs(moved(p,f,id)-7.65)<1e-7;}
        check(speed&&f.snake(id).length()==12,"manual boost uses 1.7 speed and waits 25 active ticks before charge");
        step(f,id);check(f.snake(id).length()==11,"manual boost spends one length after one active second");roundtrip(f);
        f.world.setBoost(id,false);FrameState.Point p=f.snake(id).body().get(0);step(f,id);
        WorldTests.near(moved(p,f,id),4.5,"Space release returns to normal speed");
        check(!f.snake(id).boostHeld()&&!f.snake(id).boosting(),"release clears manual indicator");
        // Partial manual use is accumulated as in the original third edition.
        f.world.setBoost(id,true);step(f,id);f.world.setBoost(id,false);
        for(int i=0;i<30;i++)step(f,id);f.world.setBoost(id,true);for(int i=0;i<24;i++)step(f,id);
        check(f.snake(id).length()==10,"tapping Space cannot evade the original cumulative cost");
        for(int n:new int[]{1,3,4,5}) {
            f=new WorldFixture();id=f.player("short",0,0,0,n);f.world.setBoost(id,true);
            for(int i=0;i<25;i++)step(f,id);
            check(f.snake(id).length()==Math.min(n,4)&&!f.snake(id).boosting(),"manual boost stops at floor without increasing short length "+n);
            p=f.snake(id).body().get(0);step(f,id);WorldTests.near(moved(p,f,id),4.5,"short manual boost cannot continue");roundtrip(f);
        }
        f=new WorldFixture();id=f.player("priority",0,0,0,12);f.world.setBoost(id,true);for(int i=0;i<12;i++)step(f,id);
        f.meal(id,FrameState.Kind.BOOST);f.step();long expiry=f.snake(id).boostUntilTick();int length=f.snake(id).length();
        boolean free=true,notStacked=true;
        for(int i=0;i<250;i++) {p=f.snake(id).body().get(0);step(f,id);free&=f.snake(id).length()==length;notStacked&=Math.abs(moved(p,f,id)-7.65)<1e-7;}
        check(free&&notStacked&&f.snake(id).boostHeld(),"food takes priority for all 250 ticks with no cost or multiplied speed");roundtrip(f);
        for(int i=0;i<24;i++)step(f,id);
        check(f.snake(id).length()==length&&f.snake(id).boostUntilTick()==expiry&&f.snake(id).boosting(),"held Space resumes manual boost after food expiry with a fresh charge interval");
        step(f,id);check(f.snake(id).length()==length-1,"manual length charge restarts after food");roundtrip(f);
        f.meal(id,FrameState.Kind.BOOST);f.step();expiry=f.snake(id).boostUntilTick();f.world.setBoost(id,false);p=f.snake(id).body().get(0);step(f,id);
        WorldTests.near(moved(p,f,id),7.65,"releasing Space never cancels active food speed");
        check(!f.snake(id).boostHeld()&&f.snake(id).boostUntilTick()==expiry,"Space release never clears or refreshes food timer");
        f.world.setBoost(id,true);f.meal(id,FrameState.Kind.DIET_FOOD);f.step();
        check(f.snake(id).length()==4&&f.snake(id).boosting(),"free food still works below manual boost minimum after shrinking");roundtrip(f);
        f=new WorldFixture();id=f.player("growing",0,0,0,4);f.world.setBoost(id,true);f.meal(id,FrameState.Kind.NORMAL);f.step();
        check(f.snake(id).length()==5&&f.snake(id).boosting(),"growing above manual floor yields a consistent same-tick indicator");roundtrip(f);
        f.meal(id,FrameState.Kind.DIET_FOOD);f.step();check(!f.snake(id).boosting()&&f.snake(id).boostHeld(),"shrinking to manual floor stops speed while held intent remains");roundtrip(f);
        f=new WorldFixture();id=f.player("life",1038,0,0,12);f.world.setBoost(id,true);f.bareStep();
        check(!f.snake(id).alive()&&!f.snake(id).boostHeld()&&((Integer)WorldFixture.get(f.player(id),"boostTicks"))==0,"death clears held Space and cost accumulator");
        f.world.setBoost(id,true);check(!f.snake(id).boostHeld(),"eliminated State ignores held boost");f.world.respawn(id);
        check(!f.snake(id).boostHeld()&&!f.snake(id).boosting(),"respawn requires a fresh Space press");roundtrip(f);
        PracticeSession practice=new PracticeSession(PracticeLesson.BOOST);practice.start();practice.setBoost(true);practice.pause();
        check(!practice.frame().snakes().get(0).boostHeld(),"practice guide pause clears held Space");practice.start();practice.step();
        check(!practice.frame().snakes().get(0).boostHeld(),"practice resume cannot restore stale Space input");
        @SuppressWarnings("unchecked") var food=(java.util.List<FrameState.Pellet>)WorldFixture.get(practice.world,"food");food.clear();practice.setBoost(true);
        for(int i=0;i<30;i++)practice.step();
        check(!practice.complete(),"manual boost alone cannot pass the food lesson");
        var body=List.of(new FrameState.Point(0,0),new FrameState.Point(-9,0),new FrameState.Point(-18,0),new FrameState.Point(-27,0));
        for(var invalid:List.of(
            new FrameState.Snake(1,"bad",0,false,0,4,body,List.of(),0,0,false,true,new FrameState.LifeRecord(0,4,0,List.of())),
            new FrameState.Snake(1,"bad",0,true,0,4,body,List.of(),0,0,true,true,new FrameState.LifeRecord(0,4,0,List.of())))) {
            FrameState frame=new FrameState(1,1050,List.of(invalid),List.of());
            rejects(IOException.class,()->ArenaWire.readFrame(ProtocolTests.input(ArenaWire.encode(frame))),"invalid held/speed flags are rejected");
        }
        System.out.println("PASS dual boost: original manual cost/floor, free food priority, no stacking, expiry/release, lifetime and practice cleanup.");
    }
}
