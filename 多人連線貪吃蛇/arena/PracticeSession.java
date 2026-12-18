package arena;

/** One isolated local world. No room, Socket, reflection or normal-game state is used. */
final class PracticeSession {
    final PracticeLesson lesson;
    final ArenaWorld world;
    private boolean running,complete,failed;
    PracticeSession(PracticeLesson lesson){this.lesson=lesson;world=ArenaWorld.practice(lesson);}
    void start(){if(!complete&&!failed)running=true;}
    void pause(){world.setBoost(1,false);running=false;}
    boolean running(){return running;}
    boolean complete(){return complete;}
    boolean failed(){return failed;}
    FrameState frame(){return world.snapshot();}
    void steer(double angle){if(running)world.steer(1,angle);}
    void setBoost(boolean held){if(running||!held)world.setBoost(1,held);}
    void skill(int slot){if(running)world.useSkill(1,slot);}
    void step(){
        if(!running)return;
        world.step();FrameState f=frame();FrameState.Snake me=f.snakes().get(0);
        if(!me.alive()){failed=true;running=false;return;}
        complete=switch(lesson){
            case BOOST->me.boostUntilTick()>0&&me.boostUntilTick()>=f.tick()&&me.body().get(0).x()>=0;
            case GHOST->me.isGhostAt(f.tick())&&me.body().get(0).x()>=140&&f.snakes().get(1).alive();
            case BOMB->!f.snakes().get(1).alive()&&f.snakes().get(1).life().causes().contains(FrameState.DeathCause.BOMB);
            case THIEF->me.length()>=14&&f.snakes().get(1).length()==6;
        };
        if(complete)running=false;
    }
}
