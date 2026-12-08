package arena;

enum PracticeLesson {
    BOOST("加速入門","先往右吃閃電，再穿過目標圈。食物加速不扣長度；也能按住空白鍵加速，但會變短。",new FrameState.Point(0,0)),
    GHOST("穿透練習","往右吃幽靈，就能穿過前面的蛇，再往目標圈前進。",new FrameState.Point(140,0)),
    BOMB("炸彈練習","開始後往前走約 2 秒，按 Q 放炸彈。等 10 秒炸到對方就成功了。",new FrameState.Point(-250,50)),
    THIEF("偷取練習","對方就在附近，開始後按 Q，看看自己是不是多了 2 節。",new FrameState.Point(100,80));
    final String title,instruction;
    final FrameState.Point goal;
    PracticeLesson(String title,String instruction,FrameState.Point goal){this.title=title;this.instruction=instruction;this.goal=goal;}
    @Override public String toString(){return title;}
}
