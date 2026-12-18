package arena;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.sound.sampled.*;

/** Optional sound Observer; no device is opened while muted. Never blocks the Swing EDT. */
final class GameAudio implements ArenaSnapshotListener,AutoCloseable {
    enum Cue { CLICK, DEATH, RESPAWN, SUCCESS }
    private final Consumer<Cue> output;
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(8),job->ArenaWire.daemon("arena-audio",job),new ThreadPoolExecutor.DiscardPolicy());
    private volatile boolean muted=true,closed,unavailable;
    private volatile Clip active;
    private Runnable statusChanged=()->{};
    private int previousId=-1,previousRespawns;
    private Boolean previousAlive;

    GameAudio() { output=this::playAsync; }
    GameAudio(Consumer<Cue> output) { this.output=output; }
    void onStatusChanged(Runnable callback) { statusChanged=callback; }
    boolean muted() { return muted; }
    boolean unavailable() { return unavailable; }
    void setMuted(boolean value) {
        muted=value;
        if(value) { worker.getQueue().clear();Clip clip=active;if(clip!=null)clip.close(); }
    }
    void cue(Cue cue) { if(!muted&&!closed&&!unavailable)output.accept(cue); }
    @Override public void onSnapshot(FrameState frame,int id) {
        if(frame==null) { previousId=-1;previousAlive=null;return; }
        FrameState.Snake me=frame.snakes().stream().filter(s->s.id()==id).findFirst().orElse(null);
        if(me==null)return;
        if(previousId==id&&previousAlive!=null) {
            if(me.life().respawns()>previousRespawns)cue(Cue.RESPAWN);
            else if(previousAlive&&!me.alive())cue(Cue.DEATH);
        }
        previousId=id;previousAlive=me.alive();previousRespawns=me.life().respawns();
    }
    static byte[] pcm(Cue cue) {
        int samples=cue==Cue.SUCCESS?6615:2205;
        byte[] data=new byte[samples*2];double hz=switch(cue){case CLICK->660;case DEATH->220;case RESPAWN->880;case SUCCESS->1046;};
        for(int i=0;i<samples;i++) {
            double envelope=Math.sin(Math.PI*i/samples)*.18;
            short sample=(short)(Math.sin(2*Math.PI*hz*i/22050)*envelope*32767);
            data[i*2]=(byte)sample;data[i*2+1]=(byte)(sample>>8);
        }
        return data;
    }
    private void playAsync(Cue cue) {
        if(closed||muted||unavailable)return;
        worker.execute(()->{
            if(closed||muted||unavailable)return;
            try(Clip clip=AudioSystem.getClip()) {
                active=clip;byte[] data=pcm(cue);
                clip.open(new AudioFormat(22050,16,1,true,false),data,0,data.length);
                if(closed||muted)return;
                clip.start();
                long stop=System.nanoTime()+500_000_000L;
                while(!closed&&!muted&&clip.getFramePosition()<clip.getFrameLength()&&System.nanoTime()<stop)Thread.sleep(10);
            } catch(InterruptedException ex) { Thread.currentThread().interrupt(); }
            catch(LineUnavailableException|RuntimeException ex) {
                if(!closed&&!muted) { unavailable=true;javax.swing.SwingUtilities.invokeLater(()->{if(!closed)statusChanged.run();}); }
            } finally { active=null; }
        });
    }
    @Override public void close() {
        closed=true;muted=true;worker.getQueue().clear();Clip clip=active;if(clip!=null)clip.close();worker.shutdownNow();
    }
}
