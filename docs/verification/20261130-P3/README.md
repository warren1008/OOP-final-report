# P3 自由重生 State

2026-11-30 Asia/Taipei，Codex AI；feature/p3-state，開始 c56213e。按使用者已確認的自由重生流程，先在 docs/架構與模式.md 記狀態圖／責任，再實作。沒有全員準備、共同回合、倒數、獨立分數或共同勝者，沒有更動 wire version。

Context 是 ArenaWorld.Player，持有 PlayerState。AliveState 真正處理 advance、steer、boost、useSkill；EliminatedState 進入時停止加速／穿透，忽略移動與技能，RESPAWN 則呼叫原出生程序。碰撞後由 Context 切換具體狀態。snapshot 的 alive 由狀態提供，不再靠原 boolean 決定主要行為。既有規則與已放炸彈跨重生保留不變。

test.cmd 通過 **306 checks = P1 172 + P2 121 + P3 13**，tests-output.txt。新增 StateTests 驗證真實具體物件轉移、死亡後各種輸入不生效、存活忽略再玩、三次自然死亡／本人重生（原 id／全局 Tick 保留），並注入 RecordingState 證明 Context 的各項動作確實委派給目前 State。P2 所有技能／碰撞場景及 P1 TCP 仍通過。

沒有把三次個人循環當成三個共同局，沒有重跑真實 GUI 或雙機；P4 再驗 Observer／輸入／關閉。分支本機提交／整合 dev，不推送；最終 hash 由 Git log／交接提供。
