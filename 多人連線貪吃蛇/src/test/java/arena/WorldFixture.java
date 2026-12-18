package arena;

import java.lang.reflect.*;
import java.util.*;

/** Tests only: configures private entities, never replaces movement/collision/skill algorithms. */
final class WorldFixture {
    final ArenaWorld world=new ArenaWorld(new Random(20261130));
    static Object get(Object target,String name) {
        try { Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(target); }
        catch(ReflectiveOperationException e) {throw new AssertionError(e);}
    }
    static void set(Object target,String name,Object value) {
        try {Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);field.set(target,value);}
        catch(ReflectiveOperationException e) {throw new AssertionError(e);}
    }
    static void place(ArenaWorld world,int id,double x,double y,double angle,int length) throws Exception {
        Object player=((Map<?,?>)get(world,"players")).get(id);
        Constructor<?> ctor=Class.forName("arena.ArenaWorld$Spawn").getDeclaredConstructor(FrameState.Point.class,double.class);ctor.setAccessible(true);
        Method reset=player.getClass().getDeclaredMethod("reset",ctor.getDeclaringClass());reset.setAccessible(true);
        reset.invoke(player,ctor.newInstance(new FrameState.Point(x,y),angle));
        Method resize=player.getClass().getDeclaredMethod("setLength",int.class);resize.setAccessible(true);resize.invoke(player,length);
    }
    @SuppressWarnings("unchecked") Object player(int id) {return ((Map<Integer,?>)get(world,"players")).get(id);}
    int player(String name,double x,double y,double angle,int length) throws Exception {
        int id=world.add(name); Object player=player(id);
        Class<?> spawnClass=Class.forName("arena.ArenaWorld$Spawn");
        Constructor<?> ctor=spawnClass.getDeclaredConstructor(FrameState.Point.class,double.class);ctor.setAccessible(true);
        Method reset=player.getClass().getDeclaredMethod("reset",spawnClass);reset.setAccessible(true);
        reset.invoke(player,ctor.newInstance(new FrameState.Point(x,y),angle));
        Method resize=player.getClass().getDeclaredMethod("setLength",int.class);resize.setAccessible(true);resize.invoke(player,length);
        clearFood(); return id;
    }
    @SuppressWarnings("unchecked") void skill(int id,FrameState.Kind...kinds) {
        List<FrameState.Kind> inventory=(List<FrameState.Kind>)get(player(id),"skills");inventory.clear();inventory.addAll(List.of(kinds));
    }
    @SuppressWarnings("unchecked") List<FrameState.Pellet> food() {return (List<FrameState.Pellet>)get(world,"food");}
    void clearFood() {food().clear();}
    void effect(int id,FrameState.Kind kind) {
        String field=kind==FrameState.Kind.GHOST_POWER ? "ghostUntilTick" : "boostUntilTick";
        set(player(id),field,world.snapshot().tick()+250);
        if(kind==FrameState.Kind.BOOST)set(player(id),"boosting",true);
    }

    void meal(int id,FrameState.Kind kind) {
        FrameState.Snake s=snake(id);FrameState.Point p=s.body().get(0);
        food().add(new FrameState.Pellet(p.x()+4.5*Math.cos(s.angle()),p.y()+4.5*Math.sin(s.angle()),0,kind));
    }
    @SuppressWarnings("unchecked") void bomb(int owner,double x,double y,long tick) {
        ((List<FrameState.Bomb>)get(world,"bombs")).add(new FrameState.Bomb(owner,x,y,tick));
    }
    @SuppressWarnings("unchecked") void body(int id,FrameState.Point...points) throws Exception {
        Object p=player(id); ArrayDeque<Object> trail=(ArrayDeque<Object>)get(p,"trail");trail.clear();
        Constructor<?> ctor=Class.forName("arena.ArenaWorld$TrailSample").getDeclaredConstructor(FrameState.Point.class,double.class);ctor.setAccessible(true);
        for(int i=0;i<points.length;i++)trail.add(ctor.newInstance(points[i],-9.0*i));
        set(p,"length",points.length);
        Method sample=p.getClass().getDeclaredMethod("sampleBody");sample.setAccessible(true);sample.invoke(p);
    }
    FrameState.Snake snake(int id) {return world.snapshot().snakes().stream().filter(s->s.id()==id).findFirst().orElseThrow();}
    void step() {world.step();}
    void bareStep() {clearFood();world.step();}
}
