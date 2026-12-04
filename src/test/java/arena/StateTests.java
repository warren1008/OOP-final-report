package arena;

import static arena.TestSupport.*;

final class StateTests {
    static void run() throws Exception {
        WorldFixture f=new WorldFixture();int id=f.player("state",1038,0,0,4);
        check(WorldFixture.get(f.player(id),"state") instanceof AliveState,"player holds concrete alive State");
        f.skill(id,FrameState.Kind.BOMB);WorldFixture.set(f.player(id),"boostUntilTick",250L);f.bareStep();
        check(WorldFixture.get(f.player(id),"state") instanceof EliminatedState,"crash changes concrete State");
        FrameState.Snake dead=f.snake(id);
        f.world.setBoost(id,true);f.world.steer(id,1.23);f.world.useSkill(id,0);f.bareStep();
        check(f.snake(id).body().equals(dead.body())&&f.snake(id).angle()==dead.angle(),"dead State blocks movement and steering");
        check(!f.snake(id).boostHeld()&&!f.snake(id).boosting()&&f.snake(id).skills().equals(dead.skills())&&f.world.snapshot().bombs().isEmpty(),"dead State blocks boost and skill activation");
        f.world.respawn(id);
        check(WorldFixture.get(f.player(id),"state") instanceof AliveState&&f.snake(id).length()==12,"dead State handles respawn and transitions alive");
        FrameState.Snake alive=f.snake(id);f.world.respawn(id);check(f.snake(id).equals(alive),"alive State ignores respawn");
        for(int cycle=0;cycle<3;cycle++) {
            int steps=0;long before=f.world.snapshot().tick();
            while(f.snake(id).alive()&&steps++<2000)f.bareStep();
            check(!f.snake(id).alive(),"cycle "+cycle+" naturally eliminates");f.world.respawn(id);
            check(f.snake(id).alive()&&f.snake(id).skills().isEmpty()&&f.world.snapshot().tick()>before,"cycle "+cycle+" preserves identity and global time");
        }
        // A substitute behavior object proves the Context dispatches actions through PlayerState.
        final class RecordingState implements PlayerState {
            int advances,steers,boosts,skills,respawns;
            public boolean isAlive(){return false;}
            public void advance(ArenaWorld.Player player){advances++;}
            public void steer(ArenaWorld.Player player,double angle){steers++;}
            public void setBoost(ArenaWorld.Player player,boolean held){boosts++;}
            public void useSkill(ArenaWorld world,ArenaWorld.Player player,int slot){skills++;}
            public void respawn(ArenaWorld world,ArenaWorld.Player player){respawns++;}
        }
        RecordingState behavior=new RecordingState();WorldFixture.set(f.player(id),"state",behavior);
        f.world.setBoost(id,true);f.world.steer(id,0);f.world.useSkill(id,0);f.world.respawn(id);f.bareStep();
        check(behavior.advances==1&&behavior.steers==1&&behavior.boosts==1&&behavior.skills==1&&behavior.respawns==1,"Context delegates every action to installed State object");
        System.out.println("PASS P3 State: concrete transitions, inactive behavior, delegation and three personal lifecycles (not shared matches)");
    }
}
