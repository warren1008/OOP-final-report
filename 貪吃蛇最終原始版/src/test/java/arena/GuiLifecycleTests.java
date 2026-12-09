package arena;

import static arena.TestSupport.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import java.net.*;
import java.nio.file.*;
import java.util.concurrent.FutureTask;
import java.util.function.Supplier;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Live Swing + real TCP tests. Component actions are not physical keyboard/OS automation. */
final class GuiLifecycleTests {
    static <T> T ui(Supplier<T> task) {
        FutureTask<T> f=new FutureTask<>(task::get);
        try {SwingUtilities.invokeAndWait(f);return f.get();}
        catch(Exception e){throw new AssertionError(e);}
    }
    static Object get(Object target,String field){return WorldFixture.get(target,field);}
    static ArenaClient client(SnakeArena arena){Object room=get(arena,"room");return room==null?null:(ArenaClient)get(room,"client");}
    static JFrame window(SnakeArena arena){return (JFrame)get(arena,"window");}
    static MatchPanel panel(SnakeArena arena){return (MatchPanel)get(arena,"match");}
    static ArenaView view(SnakeArena arena){return (ArenaView)get(panel(arena),"view");}
    static void form(SnakeArena arena,String name,int port,boolean host) {
        Object lobby=get(arena,"lobby");
        if(!host)((JToggleButton)get(lobby,"joinMode")).doClick();
        ((JTextField)get(lobby,"name")).setText(name);
        ((JTextField)get(lobby,"port")).setText(Integer.toString(port));
        if(!host)((JTextField)get(lobby,"host")).setText("127.0.0.1");
        ((JButton)get(lobby,"enter")).doClick();
    }
    static void capture(SnakeArena arena,Path output) {
        ui(()->{
            JFrame frame=window(arena);BufferedImage image=new BufferedImage(frame.getWidth(),frame.getHeight(),BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics=image.createGraphics();frame.printAll(graphics);graphics.dispose();
            try {ImageIO.write(image,"png",output.toFile());}catch(Exception e){throw new AssertionError(e);}return null;
        });
    }
    static JButton button(Container root,String label) {
        for(Component child:root.getComponents()) {
            if(child instanceof JButton b && b.getText().equals(label))return b;
            if(child instanceof Container c){JButton found=button(c,label);if(found!=null)return found;}
        }
        return null;
    }
    static void cleanup(SnakeArena arena) {
        if(arena==null)return;
        ui(()->{try {
            if(window(arena).isDisplayable()){
                ((PracticePanel)get(arena,"practice")).close();
                Method close=SnakeArena.class.getDeclaredMethod("closeRoom");close.setAccessible(true);close.invoke(arena);
                panel(arena).close();window(arena).dispose();
            }
        }catch(Exception e){throw new AssertionError(e);}return null;});
    }
    static void run(Path output) throws Exception {
        Files.createDirectories(output);int port;
        try(ServerSocket free=new ServerSocket(0)){port=free.getLocalPort();}
        SnakeArena host=ui(SnakeArena::new),guest=null;
        try {
            ui(()->{form(host,"GUI-Host",port,true);return null;});
            await(()->ui(()->client(host)!=null&&client(host).frame()!=null),"live host lobby creates room");
            guest=ui(SnakeArena::new);final SnakeArena visitor=guest;
            ui(()->{form(visitor,"GUI-Guest",port,false);return null;});
            await(()->ui(()->client(visitor)!=null&&get(visitor,"previous") instanceof FrameState f&&f.snakes().size()==2),"two live standard lobbies display shared TCP room");
            capture(host,output.resolve("host-two-players.png"));capture(visitor,output.resolve("guest-two-players.png"));
            ui(()->{button(window(visitor).getContentPane(),"遊戲狀態").doClick();return null;});
            check(ui(()->((ArenaModel)get(panel(visitor),"model")).listenerCount()==5
                    &&((Timer)get(get(panel(visitor),"teaching"),"clock")).isRunning()),"live teaching toggle adds fifth Observer and starts visible clock");
            capture(visitor,output.resolve("guest-teaching.png"));
            try(ArenaClient extraA=new ArenaClient("127.0.0.1",port,"同名玩家");
                ArenaClient extraB=new ArenaClient("127.0.0.1",port,"同名玩家");
                ArenaClient extraC=new ArenaClient("127.0.0.1",port,"中文名字測試中文名字測試中文名字測試甲乙")) {
                await(()->ui(()->get(visitor,"previous") instanceof FrameState f&&f.snakes().size()==5),"five real TCP players reach displayed snapshot, including duplicate names");
                ui(()->{window(visitor).setSize(830,540);return null;});
                capture(visitor,output.resolve("guest-teaching-small-five.png"));
            }
            await(()->ui(()->get(visitor,"previous") instanceof FrameState f&&f.snakes().size()==2),"temporary identity/size clients release their room slots");
            ui(()->{window(visitor).setSize(1140,720);button(window(visitor).getContentPane(),"收起狀態").doClick();return null;});
            check(ui(()->((ArenaModel)get(panel(visitor),"model")).listenerCount()==4
                    &&!((Timer)get(get(panel(visitor),"teaching"),"clock")).isRunning()),"live hide returns to four observers and stops clock");
            ArenaClient guestClient=ui(()->client(visitor));
            ArenaServer liveServer=ui(()->(ArenaServer)get(get(host,"room"),"server"));
            ArenaWorld liveWorld=(ArenaWorld)get(liveServer,"world");
            synchronized(liveWorld) {
                WorldFixture.place(liveWorld,guestClient.id(),0,0,0,12);
                WorldFixture.place(liveWorld,client(host).id(),-400,0,Math.PI/2,12);
                @SuppressWarnings("unchecked") java.util.List<FrameState.Pellet> manualMeals=(java.util.List<FrameState.Pellet>)get(liveWorld,"food");
                manualMeals.clear();
                for(FrameState.Kind kind:FrameState.Kind.values())for(int n=0;n<10;n++)manualMeals.add(new FrameState.Pellet(-850,0,0,kind));
                while(manualMeals.size()<230)manualMeals.add(new FrameState.Pellet(-850,0,0,FrameState.Kind.NORMAL));
            }
            await(()->ui(()->get(visitor,"previous") instanceof FrameState f&&f.snakes().stream().anyMatch(x->x.id()==guestClient.id()&&x.alive()&&x.length()>=12)),"manual input fixture reaches displayed client");
            ui(()->{ObserverTests.key(view(visitor),KeyEvent.VK_SPACE,false);return null;});
            await(()->ui(()->get(visitor,"previous") instanceof FrameState f&&f.snakes().stream().anyMatch(x->x.id()==guestClient.id()&&x.boostHeld()&&x.boosting()&&x.boostUntilTick()==0)),"real GUI Space press reaches server and displayed held boost");
            capture(visitor,output.resolve("guest-manual-boost.png"));
            ui(()->{for(var listener:view(visitor).getFocusListeners())listener.focusLost(new FocusEvent(view(visitor),FocusEvent.FOCUS_LOST));return null;});
            await(()->guestClient.frame().snakes().stream().anyMatch(x->x.id()==guestClient.id()&&!x.boostHeld()),"focus loss sends release over real TCP");

            synchronized(liveWorld) {
                int id=guestClient.id();
                @SuppressWarnings("unchecked") java.util.Map<Integer,ArenaWorld.Player> players=(java.util.Map<Integer,ArenaWorld.Player>)get(liveWorld,"players");
                players.get(id).eliminate(); liveWorld.respawn(id);
                FrameState.Snake me=liveWorld.snapshot().snakes().stream().filter(x->x.id()==id).findFirst().orElseThrow();
                @SuppressWarnings("unchecked") java.util.List<FrameState.Pellet> meals=(java.util.List<FrameState.Pellet>)get(liveWorld,"food");
                meals.clear();FrameState.Point head=me.body().get(0);
                meals.add(new FrameState.Pellet(head.x(),head.y(),0,FrameState.Kind.BOOST));
                meals.add(new FrameState.Pellet(head.x(),head.y(),0,FrameState.Kind.GHOST_POWER));
            }
            await(()->guestClient.frame().snakes().stream().anyMatch(x->x.id()==guestClient.id()&&x.boosting()&&x.isGhostAt(guestClient.frame().tick())),"actual food pickup auto-activates both effects through TCP");
            check(guestClient.frame().snakes().stream().filter(x->x.id()==guestClient.id()).findFirst().orElseThrow().skills().stream().noneMatch(k->k==FrameState.Kind.BOOST||k==FrameState.Kind.GHOST_POWER),"auto food effects never enter skill inventory");
            long effectTick=guestClient.frame().tick();
            await(()->guestClient.frame().tick()>=effectTick+6,"controlled food snapshot reaches animated camera before capture");
            capture(visitor,output.resolve("guest-food-effects.png"));
            ui(()->{ObserverTests.key(view(visitor),KeyEvent.VK_SPACE,false);return null;});
            await(()->ui(()->get(visitor,"previous") instanceof FrameState f&&f.snakes().stream().anyMatch(x->x.id()==guestClient.id()&&x.boostHeld()&&x.boosting()&&x.boostUntilTick()>=f.tick())),"held Space coexists with displayed active food through TCP");
            capture(visitor,output.resolve("guest-food-and-space.png"));
            ui(()->{ObserverTests.key(view(visitor),KeyEvent.VK_SPACE,true);return null;});
            await(()->guestClient.frame().snakes().stream().anyMatch(x->x.id()==guestClient.id()&&!x.boostHeld()&&x.boosting()&&x.boostUntilTick()>=guestClient.frame().tick()),"Space release preserves active food boost through TCP");

            int hostId=ui(()->client(host).id());
            synchronized(liveWorld) {
                WorldFixture.place(liveWorld,hostId,-400,0,Math.PI/2,12);
                WorldFixture.place(liveWorld,guestClient.id(),1038,0,0,4);
            }
            await(()->ui(()->get(visitor,"previous") instanceof FrameState f&&f.snakes().stream().anyMatch(s->s.id()==guestClient.id()&&!s.alive())),"live server wall collision reaches result GUI");
            check(ui(()->((JLabel)get(panel(visitor),"resultText")).getText().contains("撞到邊界")&&((JLabel)get(panel(visitor),"resultText")).getText().contains("最長")),"live death cause and lifetime record are visible");
            capture(visitor,output.resolve("guest-life-result.png"));
            int beforeRespawn=guestClient.frame().snakes().stream().filter(s->s.id()==guestClient.id()).findFirst().orElseThrow().life().respawns();
            ui(()->{button(panel(visitor),"觀戰").doClick();return null;});
            check(ui(()->(boolean)get(panel(visitor),"spectating")&&get(view(visitor),"watchedId").equals(hostId)),"live dead client watches existing host without a new connection");
            capture(visitor,output.resolve("guest-spectating.png"));
            ui(()->{button(panel(visitor),"再玩").doClick();return null;});
            await(()->ui(()->!(boolean)get(panel(visitor),"spectating")&&client(visitor).frame().snakes().stream().anyMatch(s->s.id()==guestClient.id()&&s.alive()&&s.life().respawns()==beforeRespawn+1)),"live respawn exits watching and increments authoritative count");
            check(ui(()->((ArenaModel)get(panel(visitor),"model")).listenerCount())==4,"real connected room has four subscriptions");
            ui(()->{button(panel(visitor),"離開房間").doClick();return null;});
            await(()->ui(()->get(host,"previous") instanceof FrameState f&&f.snakes().size()==1),"GUI leave reaches host before reconnect");
            check(ui(()->client(visitor)==null&&((ArenaModel)get(panel(visitor),"model")).listenerCount()==0),"GUI leave clears room and observers without closing window");
            ui(()->{form(visitor,"GUI-Guest",port,false);return null;});
            await(()->ui(()->client(visitor)!=null&&get(visitor,"previous") instanceof FrameState f&&f.snakes().size()==2),"GUI reconnect displays shared room");
            check(ui(()->client(visitor).id()!=guestClient.id()&&((ArenaModel)get(panel(visitor),"model")).listenerCount()==4),"GUI reconnect has new identity and exactly four fresh subscriptions");
            capture(visitor,output.resolve("guest-reconnected.png"));
            ui(()->{window(visitor).dispatchEvent(new WindowEvent(window(visitor),WindowEvent.WINDOW_CLOSING));return null;});
            await(()->ui(()->get(host,"previous") instanceof FrameState f && f.snakes().size()==1),"guest close reaches host's displayed snapshot before closing host");
            check(ui(()->!window(visitor).isDisplayable()&&((ArenaModel)get(panel(visitor),"model")).listenerCount()==0),"guest close disposes and unsubscribes");
            ui(()->{window(host).dispatchEvent(new WindowEvent(window(host),WindowEvent.WINDOW_CLOSING));return null;});
            check(ui(()->!window(host).isDisplayable()&&((ArenaModel)get(panel(host),"model")).listenerCount()==0),"host window closes and unsubscribes");
            try(ServerSocket rebound=new ServerSocket()){rebound.setReuseAddress(true);rebound.bind(new InetSocketAddress(port));check(rebound.isBound(),"GUI close releases server listener");}
            System.out.println("PASS P4 live Swing: two standard form actions, automatic food buffs, held Space and focus-loss release, actual close events and observer cleanup; screenshots="+output.toAbsolutePath());
        } finally {cleanup(guest);cleanup(host);}
        practice(output);
    }
    static void practice(Path output) throws Exception {
        SnakeArena trainer=ui(SnakeArena::new);
        try {
            ui(()->{button(window(trainer).getContentPane(),"練習場").doClick();return null;});
            PracticePanel practice=ui(()->(PracticePanel)get(trainer,"practice"));
            check(ui(()->client(trainer)==null&&((ArenaModel)get(practice,"model")).listenerCount()==3&&!((Timer)get(practice,"timer")).isRunning()),"practice preview is isolated, paused and has its own observers");
            capture(trainer,output.resolve("practice-preview.png"));
            ui(()->{button(practice,"開始練習").doClick();ObserverTests.key((ArenaView)get(practice,"view"),KeyEvent.VK_RIGHT,false);ObserverTests.key((ArenaView)get(practice,"view"),KeyEvent.VK_RIGHT,true);return null;});
            try {
                await(()->ui(()->((PracticeSession)get(practice,"session")).complete()),"live practice automatically completes boost checkpoint");
            }catch(Throwable ex){
                capture(trainer,output.resolve("practice-failure.png"));
                Files.writeString(output.resolve("practice-failure-state.txt"),ui(()->((PracticeSession)get(practice,"session")).frame().toString()+"\nrunning="+((PracticeSession)get(practice,"session")).running()));
                throw ex;
            }
            check(ui(()->!((Timer)get(practice,"timer")).isRunning()&&((JButton)get(practice,"next")).isEnabled()),"completed lesson stops timer and enables next");
            capture(trainer,output.resolve("practice-complete.png"));
            ui(()->{((JComboBox<?>)get(practice,"lessons")).setSelectedItem(PracticeLesson.THIEF);button(practice,"開始練習").doClick();ObserverTests.key((ArenaView)get(practice,"view"),KeyEvent.VK_Q,false);ObserverTests.key((ArenaView)get(practice,"view"),KeyEvent.VK_Q,true);return null;});
            await(()->ui(()->((PracticeSession)get(practice,"session")).complete()),"live Q input completes thief lesson through real world logic");
            ui(()->{button(practice,"返回大廳").doClick();return null;});
            check(ui(()->!((Timer)get(practice,"timer")).isRunning()&&((ArenaModel)get(practice,"model")).listenerCount()==0&&get(practice,"session")==null),"leaving practice clears timer, world and subscriptions");
            ui(()->{button(window(trainer).getContentPane(),"音效：關").doClick();return null;});
            check(ui(()->!((GameAudio)get(trainer,"audio")).muted()),"sound toggle enables optional backend even if device is unavailable");
            ui(()->{((JButton)get(trainer,"soundToggle")).doClick();window(trainer).dispatchEvent(new WindowEvent(window(trainer),WindowEvent.WINDOW_CLOSING));return null;});
            check(ui(()->!window(trainer).isDisplayable()),"practice client closes with sound resources cleaned");
        } finally {cleanup(trainer);}
    }
}
