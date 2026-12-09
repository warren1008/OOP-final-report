package arena;

import static arena.TestSupport.*;
import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/** Real HTTP gateway -> real loopback TCP game servers; never substitutes for external group testing. */
public final class InternetTests {
    static final String KEY = "fixture-only-key-20261209";
    static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    static URI url(InternetRoomServer server) { return URI.create("http://127.0.0.1:" + server.port() + "/"); }
    static char[] key() { return KEY.toCharArray(); }
    static HttpResponse<byte[]> raw(URI endpoint, String path, String token, byte[] body) throws Exception {
        var b = HttpRequest.newBuilder(endpoint.resolve(path)).timeout(Duration.ofSeconds(8)).POST(HttpRequest.BodyPublishers.ofByteArray(body));
        if (token != null) b.header("Authorization", "Bearer " + token);
        return HTTP.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
    }
    static InternetWire.Welcome rawCreate(URI endpoint, String name) throws Exception {
        byte[] body = InternetWire.bytes(out -> { InternetWire.header(out); out.writeUTF(name); out.writeUTF(KEY); });
        var reply = raw(endpoint, InternetWire.API + "create", null, body);
        check(reply.statusCode() == 200, "raw create succeeds"); return InternetWire.welcome(reply.body());
    }
    static FrameState rawFrame(URI endpoint, InternetWire.Welcome welcome) throws Exception {
        var reply = raw(endpoint, InternetWire.API + "frame", welcome.token(), InternetWire.bytes(out -> out.writeLong(-1)));
        check(reply.statusCode() == 200, "authenticated frame succeeds"); return ArenaWire.readFrame(InternetWire.input(reply.body()));
    }
    static ArenaWorld world(InternetRoomServer gateway, String code) {
        Object room = ((Map<?,?>)WorldFixture.get(gateway, "rooms")).get(code);
        return (ArenaWorld)WorldFixture.get(WorldFixture.get(room, "server"), "world");
    }
    static FrameState.Snake me(InternetClient client) { return client.frame().snakes().stream().filter(s -> s.id() == client.id()).findFirst().orElseThrow(); }
    static void safe(ArenaWorld world, int id) throws Exception {
        WorldFixture.place(world, id, 0, 0, 0, 20);
        @SuppressWarnings("unchecked") var food = (List<FrameState.Pellet>)WorldFixture.get(world, "food");
        food.clear();
        for (var kind : FrameState.Kind.values()) for (int i=0;i<10;i++) food.add(new FrameState.Pellet(-850,0,0,kind));
        while(food.size()<230)food.add(new FrameState.Pellet(-850,0,0,FrameState.Kind.NORMAL));
    }
    static ArenaWorld.Player player(ArenaWorld world, int id) {
        @SuppressWarnings("unchecked") var players=(Map<Integer,ArenaWorld.Player>)WorldFixture.get(world,"players"); return players.get(id);
    }
    public static void main(String[] args) throws Exception {
        int before=TestSupport.checks;
        System.out.println("START internet room checks "+java.time.OffsetDateTime.now());
        rejects(IOException.class,()->InternetWire.endpoint("http://example.com"),"non-loopback HTTP is refused");
        rejects(IOException.class,()->InternetWire.endpoint("https://user:password@example.com"),"credentials in endpoint are refused");
        rejects(IOException.class,()->InternetWire.endpoint("https://example.com/api"),"ambiguous API path is refused");
        rejects(IOException.class,()->InternetWire.endpoint("https://example.com/?key=x"),"query credentials are refused");
        check(InternetWire.endpoint("https://example.com").toString().equals("https://example.com/"),"HTTPS service origin accepted");
        rejects(IOException.class,()->InternetWire.code("invalid"),"invalid room code is refused");
        rejects(IOException.class,()->new InternetRoomServer(new InetSocketAddress("127.0.0.1",0),"short",4),"service requires a creation secret");
        service(); expiry(); duplicateInput(); boundedResponses();
        await(()->Thread.getAllStackTraces().keySet().stream().noneMatch(t->t.isAlive()&&(t.getName().startsWith("internet-")||t.getName().startsWith("arena-listener"))),"all room-service threads and game listeners stop");
        if(args.length>0&&args[0].equals("--gui")) InternetGuiTests.run(java.nio.file.Path.of(args[1]).resolve("internet"));
        System.out.println("RESULT Internet: "+(TestSupport.checks-before)+" checks passed; HTTP and existing TCP combined; public/physical scope recorded separately.");
    }
    static void service() throws Exception {
        int port;
        try(var gateway=new InternetRoomServer(new InetSocketAddress("127.0.0.1",0),KEY,2)) {
            port=gateway.port();URI endpoint=url(gateway);
            var health=HTTP.send(HttpRequest.newBuilder(endpoint.resolve("/healthz")).GET().build(),HttpResponse.BodyHandlers.ofString());
            check(health.statusCode()==200&&health.body().contains("game V5"),"health endpoint identifies the service without secrets");
            rejects(IOException.class,()->InternetClient.connect(endpoint.toString(),"wrong",true,"","wrong-secret-123".toCharArray()),"wrong creation secret rejected");
            byte[] wrongVersion=InternetWire.bytes(out->{out.writeInt(InternetWire.MAGIC);out.writeShort(99);out.writeShort(5);out.writeUTF("x");out.writeUTF(KEY);});
            check(raw(endpoint,InternetWire.API+"create",null,wrongVersion).statusCode()==400,"wrong envelope version rejected");
            check(raw(endpoint,InternetWire.API+"create",null,new byte[4097]).statusCode()==400,"oversized body rejected before decoding");
            check(raw(endpoint,InternetWire.API+"frame","not-a-token",new byte[8]).statusCode()==410,"unauthenticated frame rejected");
            List<InternetClient> clients=new ArrayList<>();
            try {
                InternetClient host=InternetClient.connect(endpoint.toString(),"房主🙂",true,"",key());clients.add(host);
                check(host.owner()&&host.roomCode().length()==10,"creator receives owner status and a 10-character code");
                for(int i=1;i<5;i++)clients.add(InternetClient.connect(endpoint.toString(),"訪客"+i,false,host.roomCode(),new char[0]));
                await(()->clients.stream().allMatch(c->c.frame()!=null&&c.frame().snakes().size()==5),"five HTTP clients display the same underlying TCP game room");
                check(clients.stream().map(InternetClient::id).distinct().count()==5,"remote player IDs are unique");
                check(clients.stream().skip(1).noneMatch(InternetClient::owner),"visitors cannot gain ownership");
                rejects(IOException.class,()->InternetClient.connect(endpoint.toString(),"sixth",false,host.roomCode(),new char[0]),"sixth remote client refused");
                check(gateway.sessionCount()==5,"rejected client leaves no session");
                InternetClient guest=clients.remove(4);guest.close();
                await(()->gateway.sessionCount()==4&&host.frame().snakes().size()==4,"guest leave frees HTTP and TCP membership");
                InternetClient replacement=InternetClient.connect(endpoint.toString(),"replacement",false,host.roomCode(),new char[0]);clients.add(replacement);
                await(()->host.frame().snakes().size()==5,"freed slot can be rejoined");
                check(replacement.id()!=guest.id(),"rejoining creates a new player identity");
                for(InternetClient other:new ArrayList<>(clients))if(other!=host){other.close();clients.remove(other);}
                await(()->gateway.sessionCount()==1&&host.frame().snakes().size()==1,"temporary guests clean up");
                ArenaWorld world=world(gateway,host.roomCode());
                synchronized(world){safe(world,host.id());}
                await(()->me(host).alive()&&me(host).length()==20,"controlled scene reaches remote frame");
                host.steer(Math.PI/2);
                await(()->Math.abs(me(host).angle()-Math.PI/2)<.01,"remote steering reaches authoritative game world");
                host.setBoost(true);await(()->me(host).boostHeld()&&me(host).boosting(),"remote Space press activates manual boost");
                host.setBoost(false);await(()->!me(host).boostHeld(),"remote Space release stops held input");
                synchronized(world){safe(world,host.id());player(world,host.id()).skills.add(FrameState.Kind.BOMB);}
                await(()->me(host).skills().contains(FrameState.Kind.BOMB),"remote skill inventory receives server data");
                host.useSkill(0);await(()->host.frame().bombs().stream().anyMatch(b->b.ownerId()==host.id()),"remote Q places a real authoritative bomb");
                synchronized(world){safe(world,host.id());var food=(List<FrameState.Pellet>)WorldFixture.get(world,"food");food.add(new FrameState.Pellet(0,0,0,FrameState.Kind.BOOST));food.add(new FrameState.Pellet(0,0,0,FrameState.Kind.GHOST_POWER));}
                await(()->me(host).boostUntilTick()>=host.frame().tick()&&me(host).isGhostAt(host.frame().tick()),"remote frame reflects automatic food effects");
                int id=host.id();int respawns=me(host).life().respawns();
                synchronized(world){player(world,id).eliminate();}
                await(()->!me(host).alive(),"remote death snapshot arrives");host.respawn();
                await(()->me(host).alive()&&me(host).life().respawns()==respawns+1,"remote respawn preserves ID and increments life count");
                check(host.id()==id,"respawn does not reconnect");
                try(InternetClient second=InternetClient.connect(endpoint.toString(),"other room",true,"",key())) {
                    await(()->second.frame()!=null&&second.frame().snakes().size()==1,"second room is isolated");
                    check(!second.roomCode().equals(host.roomCode()),"room codes are distinct");
                    rejects(IOException.class,()->InternetClient.connect(endpoint.toString(),"third",true,"",key()),"room capacity bounded");
                }
                await(()->gateway.roomCount()==1,"second room owner leave removes that room only");
                InternetClient finalGuest=InternetClient.connect(endpoint.toString(),"leave-check",false,host.roomCode(),new char[0]);clients.add(finalGuest);
                await(()->finalGuest.frame()!=null&&finalGuest.frame().snakes().size()==2,"guest ready before room close");host.close();
                await(()->finalGuest.error()!=null&&gateway.roomCount()==0&&gateway.sessionCount()==0,"owner leave closes room and disconnects guests");
                check(!finalGuest.error().contains("<html"),"disconnect is a readable game message");
            } finally {for(var client:clients)client.close();}
        }
        try(var socket=new ServerSocket()){socket.bind(new InetSocketAddress("127.0.0.1",port));check(socket.isBound(),"gateway port is released after stop");}
    }
    static void expiry() throws Exception {
        AtomicLong clock=new AtomicLong(100);
        try(var server=new InternetRoomServer(new InetSocketAddress("127.0.0.1",0),KEY,1,clock::get,1000)) {
            URI endpoint=url(server);var owner=rawCreate(endpoint,"idle owner");clock.set(600);
            byte[] body=InternetWire.bytes(out->{InternetWire.header(out);out.writeUTF("active guest");out.writeUTF(owner.code());});
            var guest=InternetWire.welcome(raw(endpoint,InternetWire.API+"join",null,body).body());
            clock.set(1000);rawFrame(endpoint,guest);clock.set(1101);server.expire();
            check(server.roomCount()==0&&server.sessionCount()==0,"expired owner closes room even while guest was active");
            check(raw(endpoint,InternetWire.API+"frame",guest.token(),InternetWire.bytes(out->out.writeLong(-1))).statusCode()==410,"expired room token cannot resume");
        }
    }
    static void duplicateInput() throws Exception {
        try(var server=new InternetRoomServer(new InetSocketAddress("127.0.0.1",0),KEY,1)) {
            URI endpoint=url(server);var owner=rawCreate(endpoint,"sequence owner");ArenaWorld world=world(server,owner.code());
            synchronized(world){safe(world,owner.id());player(world,owner.id()).eliminate();}
            byte[] action=InternetWire.bytes(out->{out.writeLong(1);out.writeBoolean(false);out.writeByte(1);out.writeByte(ArenaWire.RESPAWN);});
            check(raw(endpoint,InternetWire.API+"input",owner.token(),action).statusCode()==200,"valid input acknowledged");
            await(()->{synchronized(world){return player(world,owner.id()).isAlive();}},"first sequenced respawn applied");
            synchronized(world){player(world,owner.id()).eliminate();}
            check(raw(endpoint,InternetWire.API+"input",owner.token(),action).statusCode()==200,"duplicate input acknowledged without replay");
            Thread.sleep(120);synchronized(world){check(!player(world,owner.id()).isAlive(),"duplicate sequence cannot respawn a second time");}
            byte[] bad=InternetWire.bytes(out->{out.writeLong(2);out.writeBoolean(true);out.writeDouble(Double.NaN);out.writeByte(0);});
            check(raw(endpoint,InternetWire.API+"input",owner.token(),bad).statusCode()==400,"non-finite direction rejected");
            byte[] unknown=InternetWire.bytes(out->{out.writeLong(2);out.writeBoolean(false);out.writeByte(1);out.writeByte(255);});
            check(raw(endpoint,InternetWire.API+"input",owner.token(),unknown).statusCode()==400,"unknown action rejected");
            byte[] next=InternetWire.bytes(out->{out.writeLong(2);out.writeBoolean(false);out.writeByte(1);out.writeByte(ArenaWire.RESPAWN);});
            check(raw(endpoint,InternetWire.API+"input",owner.token(),next).statusCode()==200,"invalid payload did not consume the next sequence");
            await(()->{synchronized(world){return player(world,owner.id()).isAlive();}},"next valid sequence is applied");
        }
    }
    static void boundedResponses() throws Exception {
        HttpServer fake=HttpServer.create(new InetSocketAddress("127.0.0.1",0),8);
        var worker=Executors.newCachedThreadPool(job->ArenaWire.daemon("fixture-http",job));fake.setExecutor(worker);
        fake.createContext(InternetWire.API+"oversized",x->{try(x){x.getResponseHeaders().set("Content-Type","application/octet-stream");x.sendResponseHeaders(200,5000);x.getResponseBody().write(new byte[5000]);}});
        fake.createContext(InternetWire.API+"aborted",x->x.close());
        fake.createContext(InternetWire.API+"slow",x->{try(x){x.getResponseHeaders().set("Content-Type","application/octet-stream");x.sendResponseHeaders(200,0);x.getResponseBody().write(1);x.getResponseBody().flush();try{Thread.sleep(6500);}catch(InterruptedException e){Thread.currentThread().interrupt();}}});
        fake.start();URI endpoint=URI.create("http://127.0.0.1:"+fake.getAddress().getPort()+"/");
        try {
            rejects(IOException.class,()->InternetClient.request(HTTP,endpoint,"oversized",null,new byte[0],4096),"response body bound applies before allocating a huge body");
            try {
                InternetClient.request(HTTP,endpoint,"aborted",null,new byte[0],4096);
                throw new AssertionError("aborted response should fail");
            } catch (IOException ex) {
                check(ex.getMessage().equals("房間服務連線中斷，請回大廳重新加入。"),"abrupt transport failure has a readable message instead of an HTTP stream error");
            }
            long start=System.nanoTime();rejects(IOException.class,()->InternetClient.request(HTTP,endpoint,"slow",null,new byte[0],4096),"whole response deadline includes a body stalled after headers");
            long millis=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);check(millis>=4000&&millis<6500,"stalled response stopped around five seconds");
        } finally {fake.stop(0);worker.shutdownNow();}
    }
}
