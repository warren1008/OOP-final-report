package arena;

import static arena.TestSupport.*;
import java.util.*;

final class WorldTests {
    static void near(double actual,double expected,String label) {check(Math.abs(actual-expected)<1e-7,label+": "+actual);}
    static void run() throws Exception {
        movement();food();skills();bombs();lifecycle();
        System.out.println("PASS P2 world: deterministic movement/contact, meals, boost, ghost/thief/bomb, inventory and lifecycle scenarios");
    }
    static void movement() throws Exception {
        WorldFixture f=new WorldFixture();int id=f.player("move",0,0,0,12);
        f.bareStep();near(f.snake(id).body().get(0).x(),4.5,"normal speed");
        f.world.steer(id,Math.PI);f.bareStep();near(f.snake(id).angle(),.17,"turn limited to .17");
        f=new WorldFixture();id=f.player("wall",1038,0,0,4);f.bareStep();check(!f.snake(id).alive(),"boundary contact kills");
        for(boolean reverse:new boolean[]{false,true}) {
            f=new WorldFixture();int a,b;
            if(reverse) {b=f.player("B",4.5,0,Math.PI,4);a=f.player("A",-4.5,0,0,4);}
            else {a=f.player("A",-4.5,0,0,4);b=f.player("B",4.5,0,Math.PI,4);}
            f.bareStep();check(!f.snake(a).alive()&&!f.snake(b).alive(),"simultaneous head collision independent of insertion order");
        }
        f=new WorldFixture();id=f.player("self",0,0,0,4);
        f.body(id,new FrameState.Point(0,0),new FrameState.Point(-9,0),new FrameState.Point(-18,0),new FrameState.Point(4.5,0));
        f.bareStep();check(!f.snake(id).alive(),"self contact uses body geometry");
    }
    static void food() throws Exception {
        for(FrameState.Kind kind:new FrameState.Kind[]{FrameState.Kind.NORMAL,FrameState.Kind.MEGA_GROWTH,FrameState.Kind.DIET_FOOD}) {
            WorldFixture f=new WorldFixture();int id=f.player("meal",0,0,0,12);f.meal(id,kind);f.step();
            int expected=kind==FrameState.Kind.NORMAL?13:kind==FrameState.Kind.MEGA_GROWTH?22:4;
            check(f.snake(id).length()==expected,"meal "+kind+" length");
            check(f.snake(id).body().stream().allMatch(p->Double.isFinite(p.x())&&Double.isFinite(p.y())&&Math.hypot(p.x(),p.y())<1050),"meal body legal");
        }
        for(int length:new int[]{1,3,4,5,13}) {
            WorldFixture f=new WorldFixture();int id=f.player("diet",0,0,0,length);f.meal(id,FrameState.Kind.DIET_FOOD);f.step();
            check(f.snake(id).length()==(length<=4?length:Math.max(4,length-10)),"diet never increases a short snake");
        }
        WorldFixture f=new WorldFixture();int a=f.player("A",-19,0,0,4),b=f.player("B",19,0,Math.PI,4);
        f.food().add(new FrameState.Pellet(0,0,0));f.step();
        check(f.snake(a).length()+f.snake(b).length()==9,"contested food credited once");
        f=new WorldFixture();a=f.player("dead",1038,0,0,4);f.meal(a,FrameState.Kind.MEGA_GROWTH);f.step();
        check(!f.snake(a).alive()&&f.snake(a).length()==4,"dead snake does not eat on death tick");
        check(f.world.snapshot().food().size()>=230,"food refilled to target");
        for(FrameState.Kind k:FrameState.Kind.values())if(k!=FrameState.Kind.NORMAL) {
            final FrameState.Kind kind=k;check(f.world.snapshot().food().stream().filter(p->p.kind()==kind).count()>=10,"special food floor "+kind);
        }
        f=new WorldFixture();a=f.player("boost",0,0,0,30);f.world.setBoost(a,true);
        double before=f.snake(a).body().get(0).x();f.bareStep();near(f.snake(a).body().get(0).x()-before,7.65,"1.7 speed");
        for(int i=1;i<25;i++)f.bareStep();check(f.snake(a).length()==29,"25 boost ticks consume one");
        f.world.setBoost(a,false);before=f.snake(a).body().get(0).x();f.bareStep();near(f.snake(a).body().get(0).x()-before,4.5,"released boost normal speed");
        check(!f.snake(a).boosting(),"release clears authoritative boost");
        f=new WorldFixture();a=f.player("min",0,0,0,4);f.world.setBoost(a,true);f.bareStep();check(f.snake(a).length()==4&&!f.snake(a).boosting(),"minimum length cannot boost");
        f=new WorldFixture();a=f.player("cumulative",0,0,0,20);f.world.setBoost(a,true);for(int i=0;i<12;i++)f.bareStep();
        f.world.setBoost(a,false);for(int i=0;i<5;i++)f.bareStep();f.world.setBoost(a,true);for(int i=0;i<13;i++)f.bareStep();
        check(f.snake(a).length()==19,"boost consumption accumulates across releases");
    }
    static void skills() throws Exception {
        WorldFixture f=new WorldFixture();int id=f.player("inventory",0,0,0,12);
        f.skill(id,FrameState.Kind.BOMB,FrameState.Kind.GHOST_POWER,FrameState.Kind.THIEF);
        f.meal(id,FrameState.Kind.BOMB);f.step();check(f.snake(id).skills().equals(List.of(FrameState.Kind.GHOST_POWER,FrameState.Kind.THIEF,FrameState.Kind.BOMB)),"full inventory drops oldest");
        f.world.useSkill(id,1);check(f.snake(id).skills().equals(List.of(FrameState.Kind.GHOST_POWER,FrameState.Kind.BOMB)),"W consumes current slot and shifts");
        f.world.useSkill(id,2);check(f.snake(id).skills().size()==2,"empty E ignored");
        f.world.useSkill(id,0);check(f.snake(id).ghostUntilTick()==f.world.snapshot().tick()+250,"ghost 250 ticks");
        check(f.snake(id).isGhostAt(251)&&!f.snake(id).isGhostAt(252),"ghost boundary inclusive until expiry");
        f=new WorldFixture();int a=f.player("ghost",-4.5,0,0,4),b=f.player("other",4.5,0,Math.PI,4);f.skill(a,FrameState.Kind.GHOST_POWER);f.world.useSkill(a,0);f.bareStep();
        check(f.snake(a).alive()&&f.snake(b).alive(),"ghost grants mutual passage with other snake");
        WorldFixture.set(f.player(a),"ghostUntilTick",1L);
        f.bareStep();check(!f.snake(a).alive()&&!f.snake(b).alive(),"ghost expires before next contact check");
        f=new WorldFixture();a=f.player("wall ghost",1038,0,0,4);f.skill(a,FrameState.Kind.GHOST_POWER);f.world.useSkill(a,0);f.bareStep();check(!f.snake(a).alive(),"ghost still hits wall");
        f=new WorldFixture();a=f.player("ghost self",0,0,0,4);f.body(a,new FrameState.Point(0,0),new FrameState.Point(-9,0),new FrameState.Point(-18,0),new FrameState.Point(4.5,0));f.skill(a,FrameState.Kind.GHOST_POWER);f.world.useSkill(a,0);f.bareStep();check(!f.snake(a).alive(),"ghost still hits self");
        f=new WorldFixture();a=f.player("thief",0,0,0,12);b=f.player("edge",180,0,0,6);int c=f.player("outside",181,30,0,20),d=f.player("short",0,150,0,5);
        f.skill(a,FrameState.Kind.THIEF);f.world.useSkill(a,0);
        check(f.snake(a).length()==15&&f.snake(b).length()==4&&f.snake(c).length()==20&&f.snake(d).length()==4,"thief inclusive distance, multiple targets and minimum");
        check(f.world.snapshot().snakes().stream().mapToInt(FrameState.Snake::length).sum()==43,"thief conserves total length");
        f=new WorldFixture();a=f.player("capped",0,0,0,99999);b=f.player("donor",100,0,0,10);f.skill(a,FrameState.Kind.THIEF);f.world.useSkill(a,0);
        check(f.snake(a).length()==100000&&f.snake(b).length()==9,"thief transfers only capacity without losing surplus");
    }
    static void bombs() throws Exception {
        WorldFixture f=new WorldFixture();int a=f.player("owner",0,0,0,4);f.skill(a,FrameState.Kind.BOMB);f.world.useSkill(a,0);
        check(f.world.snapshot().bombs().size()==1&&f.world.snapshot().bombs().get(0).explodeTick()==250,"bomb schedules 10 seconds");
        f.bomb(a,0,0,1);f.bareStep();check(f.snake(a).alive(),"own bomb immune");
        f=new WorldFixture();a=f.player("owner",-600,0,0,4);int b=f.player("victim",0,0,0,4);f.bomb(a,0,0,1);f.bareStep();check(!f.snake(b).alive(),"all body hit dies");
        f=new WorldFixture();a=f.player("owner",-600,0,0,4);b=f.player("partial",0,0,0,30);f.bomb(a,0,0,1);f.bomb(a,0,0,1);f.bareStep();
        check(f.snake(b).alive()&&f.snake(b).length()==15,"overlapping blasts count each bead once");
        f=new WorldFixture();a=f.player("owner",-600,0,0,4);b=f.player("ghost",0,0,0,4);f.skill(b,FrameState.Kind.GHOST_POWER);f.world.useSkill(b,0);f.bomb(a,0,0,1);f.bareStep();check(!f.snake(b).alive(),"ghost is not bomb immune");
        f.world.remove(a);check(f.world.snapshot().bombs().isEmpty(),"disconnect clears owned bombs");
        for(double distance:new double[]{130,130.001}) {
            f=new WorldFixture();a=f.player("owner",-600,0,0,4);b=f.player("edge",distance-4.5,0,0,1);f.bomb(a,0,0,1);f.bareStep();
            check(f.snake(b).alive()==(distance>130),"bomb inclusive radius "+distance);
        }
        f=new WorldFixture();a=f.player("owner",-600,0,0,4);b=f.player("delayed",0,0,0,4);f.bomb(a,0,0,2);f.bareStep();
        check(f.snake(b).alive(),"bomb does not explode early");f.bareStep();check(!f.snake(b).alive(),"bomb explodes on exact tick");
        WorldFixture.set(f.world,"tick",8L);f.bareStep();check(f.world.snapshot().bombs().size()==1,"blast retained through seven animation ticks");
        f.bareStep();check(f.world.snapshot().bombs().isEmpty(),"blast removed after eight animation ticks");
        f=new WorldFixture();a=f.player("owner",1038,0,0,4);f.skill(a,FrameState.Kind.BOMB);f.world.useSkill(a,0);f.bareStep();f.world.respawn(a);
        check(f.world.snapshot().bombs().size()==1,"baseline: an already placed bomb persists across own death/respawn");
    }
    static void lifecycle() throws Exception {
        WorldFixture f=new WorldFixture();int id=f.player("life",1038,0,0,4);f.skill(id,FrameState.Kind.GHOST_POWER,FrameState.Kind.BOMB);f.world.useSkill(id,0);f.world.setBoost(id,true);f.bareStep();
        check(!f.snake(id).alive()&&!f.snake(id).boosting()&&f.snake(id).ghostUntilTick()==0,"death clears active effects");
        long tick=f.world.snapshot().tick();f.world.respawn(id);
        check(f.snake(id).alive()&&f.snake(id).id()==id&&f.snake(id).length()==12&&f.snake(id).skills().isEmpty(),"respawn keeps id resets own length and inventory");
        check(f.world.snapshot().tick()==tick,"respawn does not reset global tick");
        FrameState before=f.world.snapshot();f.world.respawn(id);check(f.world.snapshot().equals(before),"living respawn ignored");
        ArenaWorld seededA=new ArenaWorld(new Random(7)),seededB=new ArenaWorld(new Random(7));
        seededA.add("seed");seededB.add("seed");check(seededA.snapshot().equals(seededB.snapshot()),"same seed gives repeatable spawn and food");
        for(int seed=0;seed<30;seed++) {
            ArenaWorld w=new ArenaWorld(new Random(seed));for(int i=0;i<5;i++)w.add("spawn-"+i);
            check(w.snapshot().snakes().stream().flatMap(s->s.body().stream()).allMatch(p->Math.hypot(p.x(),p.y())<1040),"seeded five-player spawn bodies inside boundary");
            for(int step=0;step<25;step++) {
                @SuppressWarnings("unchecked") List<FrameState.Pellet> food=(List<FrameState.Pellet>)WorldFixture.get(w,"food");food.clear();w.step();
            }
            check(w.snapshot().snakes().stream().allMatch(FrameState.Snake::alive),"seeded five-player spawn first second has no forced collision");
        }
    }
}
