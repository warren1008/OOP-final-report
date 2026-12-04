package arena;

import static arena.TestSupport.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

final class IntegrationTests {
    static long elapsed(long start){return (System.nanoTime()-start)/1_000_000;}
    static void timing(long start,long minimum,long maximum,String label) {
        long ms=elapsed(start);check(ms>=minimum&&ms<maximum,label+" "+ms+"ms");System.out.println("TIMING "+label+" "+ms+"ms");
    }
    static DataInputStream join(Socket socket,String name) throws Exception {
        var out=new DataOutputStream(socket.getOutputStream());out.writeInt(ArenaWire.MAGIC);out.writeShort(ArenaWire.VERSION);out.writeUTF(name);out.flush();
        var in=new DataInputStream(socket.getInputStream());check(in.readUnsignedByte()==1,"raw peer joined");in.readInt();return in;
    }
    static void eofFrames(DataInputStream input) throws Exception {
        try {while(true)ArenaWire.readFrame(input);}catch(EOFException expected){check(true,"peer ended with EOF");}
    }
    static void run() throws Exception {
        malformedFrames(); boundedActionsAndReset(); slowReader(); snapshotOrder(); serverDeadlines(); clientDeadlines();
        System.out.println("PASS P5 integration: malformed states, queue overflow, RST, slow reader, formal 5/8/12-second total deadlines");
    }
    static void malformedFrames() throws Exception {
        var point=List.of(new FrameState.Point(0,0));
        FrameState.Snake valid=new FrameState.Snake(1,"one",0,true,0,1,point,List.of(),0,0,false);
        List<FrameState> invalid=new ArrayList<>();
        invalid.add(new FrameState(-1,1050,List.of(),List.of()));
        for(var s:List.of(
                new FrameState.Snake(0,"zero",0,true,0,1,point),
                new FrameState.Snake(1,"color",5,true,0,1,point),
                new FrameState.Snake(1,"length",0,true,0,2,point),
                new FrameState.Snake(1,"nan",0,true,Double.NaN,1,point),
                new FrameState.Snake(1,"ghost",0,true,0,1,point,List.of(),-1,0,false),
                new FrameState.Snake(1,"skill",0,true,0,1,point,List.of(FrameState.Kind.NORMAL),0,0,false),
                new FrameState.Snake(1,"ghost inventory",0,true,0,1,point,List.of(FrameState.Kind.GHOST_POWER),0,0,false),
                new FrameState.Snake(1,"boost expiry",0,true,0,1,point,List.of(),0,-1,false),
                new FrameState.Snake(1,"boost flag",0,true,0,1,point,List.of(),0,0,true))) {
            invalid.add(new FrameState(0,1050,List.of(s),List.of()));
        }
        invalid.add(new FrameState(0,1050,List.of(valid,valid),List.of()));
        invalid.add(new FrameState(0,1050,List.of(valid),List.of(new FrameState.Pellet(0,0,5))));
        invalid.add(new FrameState(0,1050,List.of(valid),List.of(),List.of(new FrameState.Bomb(9,0,0,250))));
        invalid.add(new FrameState(0,1050,List.of(valid),List.of(),List.of(new FrameState.Bomb(1,0,0,-1))));
        for(FrameState f:invalid)rejects(IOException.class,()->ArenaWire.readFrame(ProtocolTests.input(ArenaWire.encode(f))),"malformed snapshot rejected");
    }
    static void boundedActionsAndReset() throws Exception {
        try(ArenaServer server=new ArenaServer(0);ArenaClient watcher=new ArenaClient("127.0.0.1",server.port(),"watcher")) {
            Object world=WorldFixture.get(server,"world");
            try(Socket peer=NetworkTests.socket(server.port())) {
                DataInputStream input=join(peer,"queue");await(()->watcher.frame()!=null&&watcher.frame().snakes().size()==2,"queued peer visible");
                synchronized(world) {
                    var out=new DataOutputStream(peer.getOutputStream());byte[] batch=new byte[128];Arrays.fill(batch,(byte)3);
                    ArenaWire.writeActions(out,batch);ArenaWire.writeActions(out,batch);out.flush();eofFrames(input);
                }
            }
            await(()->watcher.frame().snakes().size()==1,"overflow disconnect frees slot");
            try(Socket reset=NetworkTests.socket(server.port())) {
                join(reset,"RST");await(()->watcher.frame().snakes().size()==2,"RST peer visible");reset.setSoLinger(true,0);
            }
            await(()->watcher.frame().snakes().size()==1&&watcher.error()==null,"RST leaves remaining client connected without winner");
            try(Socket bad=NetworkTests.socket(server.port())) {
                DataInputStream input=join(bad,"bad action");bad.getOutputStream().write(new byte[]{2,1,6});bad.getOutputStream().flush();eofFrames(input);
            }
            try(Socket bad=NetworkTests.socket(server.port())) {
                DataInputStream input=join(bad,"bad angle");var out=new DataOutputStream(bad.getOutputStream());out.writeByte(1);out.writeDouble(Double.NaN);out.flush();eofFrames(input);
            }
            try(Socket bad=NetworkTests.socket(server.port())) {
                var out=new DataOutputStream(bad.getOutputStream());out.writeInt(ArenaWire.MAGIC);out.writeShort(ArenaWire.VERSION);out.writeShort(1);out.writeByte(255);out.flush();
                check(bad.getInputStream().read()==-1,"malformed modified UTF handshake closed");
            }
        }
    }
    static void snapshotOrder() throws Exception {
        try(ServerSocket fake=new ServerSocket(0)) {
            Thread peer=ArenaWire.daemon("test-regressing-room",()->{
                try(Socket socket=fake.accept()) {
                    var in=new DataInputStream(socket.getInputStream());in.readInt();in.readUnsignedShort();in.readUTF();
                    var out=new DataOutputStream(socket.getOutputStream());out.writeByte(1);out.writeInt(1);
                    out.write(ArenaWire.encode(new FrameState(2,1050,List.of(),List.of())));
                    out.write(ArenaWire.encode(new FrameState(1,1050,List.of(),List.of())));out.flush();Thread.sleep(200);
                }catch(Exception ignored){}
            });peer.start();
            try(ArenaClient client=new ArenaClient("127.0.0.1",fake.getLocalPort(),"ordered")) {
                await(()->client.error()!=null,"regressing server snapshot terminates client");
                check(client.frame()!=null&&client.frame().tick()==2,"regressing snapshot never replaces latest valid state");
            }finally{peer.join(1000);}
        }
    }
    static void slowReader() throws Exception {
        try(ArenaServer server=new ArenaServer(0);Socket slow=new Socket()) {
            slow.setReceiveBufferSize(1024);slow.connect(new InetSocketAddress("127.0.0.1",server.port()));slow.setSoTimeout(3000);
            var out=new DataOutputStream(slow.getOutputStream());out.writeInt(ArenaWire.MAGIC);out.writeShort(ArenaWire.VERSION);out.writeUTF("slow");out.flush();
            var input=new DataInputStream(slow.getInputStream());check(input.readUnsignedByte()==1,"slow peer joined");int id=input.readInt();
            try(ArenaClient fast=new ArenaClient("127.0.0.1",server.port(),"fast")) {
                ArenaWorld world=(ArenaWorld)WorldFixture.get(server,"world");
                synchronized(world) {
                    @SuppressWarnings("unchecked") Map<Integer,ArenaWorld.Player> players=(Map<Integer,ArenaWorld.Player>)WorldFixture.get(world,"players");
                    players.get(id).setLength(5000);
                }
                await(()->fast.frame()!=null&&fast.frame().snakes().size()==2,"fast receives while slow never reads snapshots");
                long tick=fast.frame().tick();await(()->fast.frame().tick()>=tick+40,"slow writer does not block simulation or fast client");
                @SuppressWarnings("unchecked") Set<Object> peers=(Set<Object>)WorldFixture.get(server,"peers");
                Object slowPeer=peers.stream().filter(p->(Integer)WorldFixture.get(p,"id")==id).findFirst().orElseThrow();
                synchronized(slowPeer) {check(WorldFixture.get(slowPeer,"latest") instanceof byte[] packet&&packet.length>=80000,"slow writer pending state is a single coalesced full packet");}
            }
        }
    }
    static void serverDeadlines() throws Exception {
        try(ArenaServer server=new ArenaServer(0);Socket slow=NetworkTests.socket(server.port())) {
            slow.setSoTimeout(7000);AtomicBoolean stop=new AtomicBoolean();long start=System.nanoTime();
            Thread drip=ArenaWire.daemon("test-handshake-drip",()->{
                try {var out=new DataOutputStream(slow.getOutputStream());out.writeInt(ArenaWire.MAGIC);out.writeShort(ArenaWire.VERSION);out.writeShort(100);out.flush();
                    while(!stop.get()){out.writeByte('A');out.flush();Thread.sleep(400);}}
                catch(Exception ignored){}
            });drip.start();
            try {check(slow.getInputStream().read()==-1,"dribbling incomplete hello closed");timing(start,4500,6500,"server whole handshake");}
            finally {stop.set(true);drip.join(1000);}
        }
        try(ArenaServer server=new ArenaServer(0);Socket idle=NetworkTests.socket(server.port())) {
            idle.setSoTimeout(15000);DataInputStream in=join(idle,"idle");long start=System.nanoTime();
            // A partial double arriving every second must not extend the 12-second command deadline.
            AtomicBoolean stop=new AtomicBoolean();Thread drip=ArenaWire.daemon("test-command-drip",()->{
                try{idle.getOutputStream().write(1);idle.getOutputStream().flush();
                    for(int i=0;i<7&&!stop.get();i++){Thread.sleep(2000);idle.getOutputStream().write(0);idle.getOutputStream().flush();}}
                catch(Exception ignored){}
            });drip.start();
            try{eofFrames(in);timing(start,11200,14500,"server whole command");}finally{stop.set(true);idle.close();drip.join(2500);}
        }
    }
    static Thread fake(ServerSocket listener,int mode,AtomicBoolean stop) {
        Thread thread=ArenaWire.daemon("test-fake-room",()->{
            try(Socket peer=listener.accept()) {
                var input=new DataInputStream(peer.getInputStream());input.readInt();input.readUnsignedShort();input.readUTF();
                var out=new DataOutputStream(peer.getOutputStream());
                if(mode==0){Thread.sleep(3000);out.writeByte(1);out.writeByte(0);out.flush();Thread.sleep(1800);out.writeByte(0);out.flush();Thread.sleep(1800);}
                else {
                    out.writeByte(1);out.writeInt(1);out.flush();
                    byte[] frame=ArenaWire.encode(new FrameState(1,1050,List.of(),List.of()));
                    for(byte b:frame){if(stop.get())break;out.writeByte(b);out.flush();Thread.sleep(600);}
                }
            }catch(Exception ignored){}
        });thread.start();return thread;
    }
    static void clientDeadlines() throws Exception {
        AtomicBoolean stop=new AtomicBoolean();
        try(ServerSocket fake=new ServerSocket(0)) {
            Thread peer=fake(fake,0,stop);long start=System.nanoTime();
            rejects(IOException.class,()->{try(ArenaClient ignored=new ArenaClient("127.0.0.1",fake.getLocalPort(),"handshake")){}},"client rejects slowly incomplete handshake");
            timing(start,4500,6500,"client whole handshake");stop.set(true);peer.join(2000);
        }
        stop=new AtomicBoolean();
        try(ServerSocket fake=new ServerSocket(0)) {
            Thread peer=fake(fake,1,stop);
            try(ArenaClient client=new ArenaClient("127.0.0.1",fake.getLocalPort(),"frame")) {
                long start=System.nanoTime();long end=start+10_000_000_000L;
                while(client.error()==null&&System.nanoTime()<end)Thread.sleep(20);
                check(client.error()!=null&&client.error().contains("等太久"),"client times out dribbling incomplete frame");
                timing(start,7200,10000,"client whole frame");
            }finally{stop.set(true);peer.join(1500);}
        }
    }
}
