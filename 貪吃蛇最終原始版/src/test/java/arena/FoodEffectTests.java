package arena;

import static arena.TestSupport.*;

/** Exercises actual food collection and movement, not the manual skill path. */
final class FoodEffectTests {
    static void safeStep(WorldFixture f,int id) {
        f.world.steer(id,f.snake(id).angle()+.07);f.bareStep();
    }
    static double distance(FrameState.Point a,FrameState.Point b) { return Math.hypot(a.x()-b.x(),a.y()-b.y()); }
    static void run() throws Exception {
        WorldFixture f=new WorldFixture();int id=f.player("auto",0,0,0,12);
        f.meal(id,FrameState.Kind.BOOST);f.meal(id,FrameState.Kind.GHOST_POWER);f.step();
        long collected=f.world.snapshot().tick();
        check(f.snake(id).boosting()&&f.snake(id).isGhostAt(collected),"both food effects activate in collection snapshot without an input command");
        check(f.snake(id).boostUntilTick()==collected+250&&f.snake(id).ghostUntilTick()==collected+250,"both durations are ten simulated seconds");
        check(f.snake(id).skills().isEmpty(),"boost and ghost food bypass QWE inventory");
        boolean speed=true,length=true;
        for(int i=0;i<250;i++) {
            FrameState.Point before=f.snake(id).body().get(0);safeStep(f,id);
            speed &= Math.abs(distance(before,f.snake(id).body().get(0))-7.65)<1e-7;
            length &= f.snake(id).length()==12;
        }
        check(speed&&f.snake(id).alive(),"all 250 movement ticks use 1.7 speed without self-hit");
        check(length,"food boost consumes no body length over the complete duration");
        check(f.snake(id).boosting()&&f.snake(id).isGhostAt(f.world.snapshot().tick()),"effects include their last scheduled movement tick");
        FrameState.Point before=f.snake(id).body().get(0);safeStep(f,id);
        WorldTests.near(distance(before,f.snake(id).body().get(0)),4.5,"expiry restores normal speed");
        check(!f.snake(id).boosting()&&!f.snake(id).isGhostAt(f.world.snapshot().tick()),"both effects end after the final scheduled tick");

        f=new WorldFixture();id=f.player("refresh",0,0,0,12);
        f.meal(id,FrameState.Kind.BOOST);f.meal(id,FrameState.Kind.GHOST_POWER);f.step();
        for(int i=0;i<25;i++)safeStep(f,id);
        long old=f.snake(id).boostUntilTick();
        f.meal(id,FrameState.Kind.BOOST);f.meal(id,FrameState.Kind.BOOST);f.meal(id,FrameState.Kind.GHOST_POWER);f.step();
        check(f.snake(id).boostUntilTick()==f.world.snapshot().tick()+250&&f.snake(id).boostUntilTick()<old+250,"repeat boost food refreshes, not accumulates, expiry");
        check(f.snake(id).ghostUntilTick()==f.world.snapshot().tick()+250,"repeat ghost food refreshes expiry");
        before=f.snake(id).body().get(0);safeStep(f,id);
        WorldTests.near(distance(before,f.snake(id).body().get(0)),7.65,"repeated boost food does not multiply speed");

        for(int n:new int[]{1,3,4}) {
            f=new WorldFixture();id=f.player("short",0,0,0,n);f.meal(id,FrameState.Kind.BOOST);f.step();
            safeStep(f,id);check(f.snake(id).boosting()&&f.snake(id).length()==n,"short snakes can use free food boost at length "+n);
        }
        f=new WorldFixture();id=f.player("life",0,0,0,4);f.meal(id,FrameState.Kind.BOOST);f.meal(id,FrameState.Kind.GHOST_POWER);f.step();
        WorldFixture.set(f.player(id),"angle",0.0);WorldFixture.set(f.player(id),"targetAngle",0.0);
        f.body(id,new FrameState.Point(1038,0),new FrameState.Point(1029,0),new FrameState.Point(1020,0),new FrameState.Point(1011,0));f.bareStep();
        check(!f.snake(id).alive()&&f.snake(id).boostUntilTick()==0&&f.snake(id).ghostUntilTick()==0,"death clears both automatic effect clocks");
        f.world.respawn(id);check(f.snake(id).id()==id&&!f.snake(id).boosting()&&f.snake(id).boostUntilTick()==0&&f.snake(id).ghostUntilTick()==0,"same-id respawn has no old food effects");
        System.out.println("PASS automatic food: pickup, ten seconds, refresh/no stacking, no length cost, short snakes, expiry and lifecycle cleanup");
    }
}
