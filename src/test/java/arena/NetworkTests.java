package arena;

import static arena.TestSupport.*;
import java.io.*;
import java.net.*;
import java.util.*;

final class NetworkTests {
    static Socket socket(int port) throws IOException {
        Socket socket=new Socket(); socket.connect(new InetSocketAddress("127.0.0.1",port),1000); socket.setSoTimeout(3000); return socket;
    }
    static void rejection(int port,int magic,int version,String name,int status) throws Exception {
        try(Socket socket=socket(port)) {
            var out=new DataOutputStream(socket.getOutputStream());
            out.writeInt(magic); out.writeShort(version); out.writeUTF(name); out.flush();
            var in=new DataInputStream(socket.getInputStream());
            check(in.readUnsignedByte()==status,"handshake rejection status "+status);
            check(in.read()==-1,"rejected peer closed");
        }
    }
    static void run() throws Exception {
        int port;
        try (ArenaServer server=new ArenaServer(0)) {
            port=server.port();
            rejection(port,ArenaWire.MAGIC,1,"V2",ArenaWire.INCOMPATIBLE);
            rejection(port,0,2,"magic",ArenaWire.INCOMPATIBLE);
            rejection(port,ArenaWire.MAGIC,2," \n ",ArenaWire.BAD_NAME);
            List<ArenaClient> clients=new ArrayList<>();
            try {
                for(int i=0;i<5;i++) clients.add(new ArenaClient("127.0.0.1",port,"P1-"+i));
                await(()->clients.stream().allMatch(c->c.frame()!=null&&c.frame().snakes().size()==5),"5 real clients share version-2 snapshots");
                check(clients.stream().map(ArenaClient::id).distinct().count()==5,"unique server-assigned ids");
                rejection(port,ArenaWire.MAGIC,2,"sixth",ArenaWire.ROOM_FULL);
                ArenaClient first=clients.get(0); long tick=first.frame().tick();
                first.setBoost(true);
                await(()->first.frame().snakes().stream().anyMatch(s->s.id()==first.id()&&s.boosting()),"BOOST_ON real TCP");
                first.setBoost(false);
                await(()->first.frame().snakes().stream().anyMatch(s->s.id()==first.id()&&!s.boosting()),"BOOST_OFF real TCP");
                check(first.frame().tick()>tick,"authoritative tick advances");
                clients.remove(4).close();
                await(()->first.frame().snakes().size()==4,"EOF removes slot");
            } finally { for(ArenaClient client:clients) client.close(); }
            // Fragment a genuine join and STEER packet, then coalesce commands in the same TCP stream.
            try(Socket raw=socket(port)) {
                byte[] hello=ProtocolTests.bytes(out->{out.writeInt(ArenaWire.MAGIC);out.writeShort(2);out.writeUTF("碎包😀");});
                for(byte b:hello) {raw.getOutputStream().write(b);raw.getOutputStream().flush();Thread.sleep(2);}
                var in=new DataInputStream(raw.getInputStream());
                check(in.readUnsignedByte()==ArenaWire.JOINED,"fragmented handshake"); int id=in.readInt();
                byte[] steer=ProtocolTests.bytes(out->{out.writeByte(1);out.writeDouble(.25);});
                for(byte b:steer) {raw.getOutputStream().write(b);raw.getOutputStream().flush();Thread.sleep(2);}
                raw.getOutputStream().write(new byte[]{3,2,2,1,2,3}); raw.getOutputStream().flush();
                FrameState frame; int tries=0;
                do { frame=ArenaWire.readFrame(in); tries++; }
                while(frame.snakes().stream().noneMatch(s->s.id()==id && Math.abs(s.angle()-.25)<.001)&&tries<80);
                check(frame.snakes().stream().anyMatch(s->s.id()==id && Math.abs(s.angle()-.25)<.001),"fragmented steer and coalesced actions accepted");
                raw.getOutputStream().write(99); raw.getOutputStream().flush();
                boolean eof=false;
                try { for(int i=0;i<20;i++) ArenaWire.readFrame(in); }
                catch(EOFException expected) {eof=true;}
                check(eof,"unknown command closes peer");
            }
        }
        try(ServerSocket released=new ServerSocket()) {
            released.setReuseAddress(true); released.bind(new InetSocketAddress(port));
            check(released.isBound(),"server closes and releases listener");
        }
        System.out.println("PASS P1 TCP: version/magic/name rejection, 5+1 clients, boost, EOF, fragmented and coalesced commands, cleanup");
    }
}
