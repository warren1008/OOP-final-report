package arena;

import static arena.TestSupport.*;
import java.io.*;
import java.util.*;

final class ProtocolTests {
    static DataInputStream input(byte[] data) { return new DataInputStream(new ByteArrayInputStream(data)); }
    static byte[] bytes(TestSupportWriter writer) throws IOException {
        var buffer=new ByteArrayOutputStream();
        writer.write(new DataOutputStream(buffer)); return buffer.toByteArray();
    }
    interface TestSupportWriter { void write(DataOutputStream out) throws IOException; }
    static void run() throws Exception {
        // Golden fixture is independent of ArenaWire.encode: tick=42, radius=1050, empty lists.
        byte[] golden=HexFormat.of().parseHex("000000000000002a4090680000000000000000000000000000000000");
        FrameState empty=new FrameState(42,1050,List.of(),List.of(),List.of());
        check(Arrays.equals(ArenaWire.encode(empty),golden),"fixed big-endian empty-frame fixture");
        check(ArenaWire.readFrame(input(golden)).equals(empty),"read fixed peer fixture");
        // Fixed independent VERSION 5 snake layout, including effect deadlines and life metadata.
        byte[] boostGolden=HexFormat.of().parseHex(String.join("",
                "0000000000000001","4090680000000000","00000001","00000001","000141","00000000","01",
                "0000000000000000","00000001","00000001","0000000000000000","0000000000000000",
                "00","0000000000000000","00000000000000fa","01","00","0000000000000000","00000001","00000000","00","00000000","00000000"));
        FrameState boosted=new FrameState(1,1050,List.of(new FrameState.Snake(1,"A",0,true,0,1,List.of(new FrameState.Point(0,0)),List.of(),0,250,true)),List.of());
        check(Arrays.equals(ArenaWire.encode(boosted),boostGolden),"fixed V5 boost deadline byte layout");
        check(ArenaWire.readFrame(input(boostGolden)).equals(boosted),"fixed V5 boost frame decodes independently");
        var body=new ArrayList<>(List.of(new FrameState.Point(1.25,-2.5)));
        var skills=new ArrayList<>(List.of(FrameState.Kind.BOMB,FrameState.Kind.THIEF));
        var snake=new FrameState.Snake(7,"甲😀",2,true,.7,1,body,skills,300,340,true);
        var frame=new FrameState(90,1050,List.of(snake),List.of(new FrameState.Pellet(3,4,1,FrameState.Kind.DIET_FOOD)),List.of(new FrameState.Bomb(7,5,6,340)));
        body.clear(); skills.clear();
        check(snake.body().size()==1 && snake.skills().size()==2,"snapshot copies nested collections");
        rejects(UnsupportedOperationException.class,()->snake.skills().clear(),"skills immutable");
        rejects(UnsupportedOperationException.class,()->frame.snakes().clear(),"snakes immutable");
        check(ArenaWire.readFrame(input(ArenaWire.encode(frame))).equals(frame),"all snapshot fields including modified UTF and skills survive roundtrip");
        byte[] joined=new byte[ArenaWire.encode(frame).length*2];
        System.arraycopy(ArenaWire.encode(frame),0,joined,0,joined.length/2);
        System.arraycopy(ArenaWire.encode(frame),0,joined,joined.length/2,joined.length/2);
        var sequence=input(joined);
        check(ArenaWire.readFrame(sequence).equals(frame) && ArenaWire.readFrame(sequence).equals(frame) && sequence.available()==0,"two concatenated snapshots retain boundaries");
        rejects(EOFException.class,()->ArenaWire.readFrame(input(Arrays.copyOf(golden,golden.length-1))),"partial frame EOF");
        for (double invalid : new double[]{Double.NaN,Double.POSITIVE_INFINITY,-1,0}) {
            byte[] bad=bytes(out->{out.writeLong(0);out.writeDouble(invalid);out.writeInt(0);out.writeInt(0);out.writeInt(0);});
            rejects(IOException.class,()->ArenaWire.readFrame(input(bad)),"invalid radius "+invalid);
        }
        for (int count : new int[]{-1,6}) {
            byte[] bad=bytes(out->{out.writeLong(0);out.writeDouble(1050);out.writeInt(count);});
            rejects(IOException.class,()->ArenaWire.readFrame(input(bad)),"invalid player count "+count);
        }
        byte[] actions=bytes(out->ArenaWire.writeActions(out,new byte[]{0,1,2,3,4,5}));
        check(Arrays.equals(actions,new byte[]{2,6,0,1,2,3,4,5}),"fixed action batch wire codes");
        check(Arrays.equals(ArenaWire.readActions(input(Arrays.copyOfRange(actions,1,actions.length))),new byte[]{0,1,2,3,4,5}),"batch order");
        for (byte[] invalid : new byte[][]{{0},{(byte)129},{1,6},{1,(byte)255},{2,0}}) {
            rejects(IOException.class,()->ArenaWire.readActions(input(invalid)),"invalid or truncated action batch");
        }
        ArenaWire.Actions queue=new ArenaWire.Actions();
        for(int i=0;i<128;i++) check(queue.add(new int[]{0,3,4,5}[i%4]),"queue accepts within bound");
        check(!queue.add(0) && !queue.addBatch(new byte[]{0}),"queue overflow bounded");
        check(queue.take().length==128 && queue.take().length==0,"queue take drains atomically");
        check(queue.addBatch(new byte[]{5,4,3}) && Arrays.equals(queue.take(),new byte[]{5,4,3}),"queue reusable and ordered");
        check(ArenaWire.validName("😀".repeat(20)) && !ArenaWire.validName("😀".repeat(21)),"name limit is Unicode code points");
        check(!ArenaWire.validName(" ") && !ArenaWire.validName("A\n"),"blank and control names rejected");
        System.out.println("PASS P1 protocol: golden bytes, immutable snapshots, UTF, boundaries, malformed fields and action bounds");
    }
}
