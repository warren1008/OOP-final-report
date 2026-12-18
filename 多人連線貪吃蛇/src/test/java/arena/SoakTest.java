package arena;

import java.nio.file.*;
import java.time.OffsetDateTime;
import java.util.*;

/** Real local five-client endurance, not a replacement for two physical machines. */
public final class SoakTest {
    public static void main(String[] args) throws Exception {
        int seconds=Integer.parseInt(args[0]);
        if(seconds<1)throw new IllegalArgumentException("Positive duration required");
        Path evidence=Path.of(args[1]);Files.createDirectories(evidence);
        List<ArenaClient> clients=new ArrayList<>();int[] respawns=new int[5];long[] lastTick=new long[5];
        boolean[] holding=new boolean[5],observedHolding=new boolean[5];int[] boostOn=new int[5],boostOff=new int[5],heldAcks=new int[5];boolean released=false;
        long started=System.nanoTime(),nextReport=started;int samples=0;long maxUsed=0;int port;
        String startTime=OffsetDateTime.now().toString();boolean passed=false;
        System.out.println("SOAK START "+startTime+" seconds="+seconds+" pid="+ProcessHandle.current().pid());
        try(ArenaServer server=new ArenaServer(0)) {
            port=server.port();
            for(int i=0;i<5;i++)clients.add(new ArenaClient("127.0.0.1",port,"Soak-"+(i+1)));
            long readyDeadline=System.nanoTime()+3_000_000_000L;
            while(clients.stream().anyMatch(c->c.frame()==null||c.frame().snakes().size()!=5)&&System.nanoTime()<readyDeadline)Thread.sleep(10);
            if(clients.stream().anyMatch(c->c.frame()==null||c.frame().snakes().size()!=5))throw new AssertionError("Five clients did not join");
            started=System.nanoTime();nextReport=started;
            try(var csv=Files.newBufferedWriter(evidence.resolve("samples.csv"))) {
                csv.write("time,elapsed_ms,tick,connected,alive,held_players,respawn_commands,used_heap_bytes\n");
                while(System.nanoTime()-started<seconds*1_000_000_000L) {
                    long elapsed=(System.nanoTime()-started)/1_000_000;
                    for(int i=0;i<clients.size();i++) {
                        ArenaClient client=clients.get(i);FrameState frame=client.frame();
                        if(client.error()!=null)throw new AssertionError("Unexpected disconnect "+i+": "+client.error());
                        if(frame==null||frame.snakes().size()!=5||frame.tick()<lastTick[i])throw new AssertionError("Invalid membership/tick "+i);
                        lastTick[i]=frame.tick();int id=client.id();
                        FrameState.Snake me=frame.snakes().stream().filter(s->s.id()==id).findFirst().orElseThrow();
                        if(me.boostHeld()&&!observedHolding[i])heldAcks[i]++;
                        observedHolding[i]=me.boostHeld();
                        boolean nextHeld=me.alive()&&elapsed%8000<2000;
                        if(nextHeld!=holding[i]) {client.setBoost(nextHeld);holding[i]=nextHeld;if(nextHeld)boostOn[i]++;else boostOff[i]++;}
                        if(!me.alive()){client.respawn();respawns[i]++;continue;}
                        FrameState.Point head=me.body().get(0);double radius=Math.hypot(head.x(),head.y());
                        double heading=Math.atan2(head.y(),head.x())+Math.PI/2+Math.max(-.5,Math.min(.5,(radius-350)/350));
                        client.steer(heading);
                        if(samples%100==0&&!me.skills().isEmpty())client.useSkill(0);
                    }
                    if(System.nanoTime()>=nextReport) {
                        FrameState frame=clients.get(0).frame();long alive=frame.snakes().stream().filter(FrameState.Snake::alive).count();
                        long used=Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory();maxUsed=Math.max(maxUsed,used);
                        String row=OffsetDateTime.now()+","+elapsed+","+frame.tick()+",5,"+alive+","+frame.snakes().stream().filter(FrameState.Snake::boostHeld).count()+","+Arrays.stream(respawns).sum()+","+used;
                        csv.write(row+"\n");csv.flush();System.out.println("SOAK "+row);nextReport=System.nanoTime()+30_000_000_000L;
                    }
                    samples++;Thread.sleep(40);
                }
            }
            for(int i=0;i<clients.size();i++){clients.get(i).setBoost(false);boostOff[i]++;}
            long releaseDeadline=System.nanoTime()+2_000_000_000L;
            while(System.nanoTime()<releaseDeadline&&clients.stream().anyMatch(c->c.frame().snakes().stream().filter(s->s.id()==c.id()).anyMatch(FrameState.Snake::boostHeld)))Thread.sleep(10);
            released=clients.stream().allMatch(c->c.error()==null&&c.frame().snakes().stream().filter(s->s.id()==c.id()).noneMatch(FrameState.Snake::boostHeld));
            if(!released||Arrays.stream(heldAcks).anyMatch(n->n==0))throw new AssertionError("Held boost acknowledgement/release missing");
            passed=true;
        } finally {
            for(ArenaClient client:clients)client.close();
            String summary="start="+startTime+"\nend="+OffsetDateTime.now()+"\nrequested_seconds="+seconds+"\nelapsed_ms="+((System.nanoTime()-started)/1_000_000)+"\nclients=5\npulse_samples="+samples+"\nrespawn_commands="+Arrays.toString(respawns)+"\nmanual_on_commands="+Arrays.toString(boostOn)+"\nmanual_off_commands="+Arrays.toString(boostOff)+"\nmanual_held_acknowledgements="+Arrays.toString(heldAcks)+"\nfinal_manual_release_confirmed="+released+"\nmax_observed_used_heap="+maxUsed+"\nresult="+(passed?"PASS_LOCAL_TCP_ONLY":"FAIL")+"\nphysical_two_machine=NOT_TESTED\n";
            Files.writeString(evidence.resolve("summary.txt"),summary);System.out.print(summary);
        }
    }
}
