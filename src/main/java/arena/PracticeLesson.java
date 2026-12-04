package arena;

enum PracticeLesson {
    BOOST("加速入門","按開始後向右吃閃電，再通過目標圈；不用空白鍵。",new FrameState.Point(0,0)),
    GHOST("穿透練習","向右吃幽靈食物，穿過目標蛇身，再通過目標圈。",new FrameState.Point(140,0)),
    BOMB("炸彈練習","開始後朝目標靠近（約兩秒），按 Q 放炸彈；十秒後炸中目標即完成。",new FrameState.Point(-250,50)),
    THIEF("偷取練習","目標已在範圍內；按 Q 偷取兩節，觀察自己的長度增加。",new FrameState.Point(100,80));
    final String title,instruction;
    final FrameState.Point goal;
    PracticeLesson(String title,String instruction,FrameState.Point goal){this.title=title;this.instruction=instruction;this.goal=goal;}
    @Override public String toString(){return title;}
}
