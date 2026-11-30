# P4 Observer／GUI

2026-11-30 Asia/Taipei，Codex AI；feature/p4-observer，開始 69327c9。無遠端寫入、無子代理。17 份正式來源以 JDK 25.0.2／--release 17 編譯。

## 實作

ArenaModel 是 EDT-owned Subject，ArenaSnapshotListener 是共同介面。ArenaView、MatchPanel.Scoreboard、MatchPanel 三個實際訂閱者分別更新棋盤、排行與技能／個人結果。SnakeArena 的 EDT timer 只取網路最新快照並送入 Subject，不再直接呼叫棋盤與排行；timer 本身不是 Observer。每次 open 訂閱、reset／lost 移除，window close 關閉 Model；null 快照會同步清除棋盤與排行，避免斷線殘留舊排行。

ArenaView 停用文字輸入法處理，保留 LobbyPanel 名稱／主機欄的輸入法功能；修正 P0 遊戲區 Q／空白被組字攔截的問題，未改技能或加速規則。

## 自動測試與真實 Swing

test.cmd 通過 331 checks（P1 172 + P2 121 + P3 13 + Observer／綁定 25），tests-output.txt。額外 `test.cmd -Gui -GuiEvidence <新目錄>` 通過 341（再加 live Swing 10），**無介入的正式結果為 gui-rerun-output.txt 與 gui-rerun/**。

- 同一 JVM 兩個真正 SnakeArena 視窗、兩條實際 TCP Client；以標準表單元件填欄位／doClick 開房加入，未跳過大廳連線流程。
- 透過真實 ActionMap 綁定保持 SPACE，收到 authoritative boosting=true，持續超過 26 Tick，實際畫面顯示「加速中」；呼叫 FocusListener 失焦回呼後收到 boosting=false。這是元件／TCP 整合，不是實體鍵盤長按或真的切走視窗。
- 棋盤與排行的共同 Listener、相同快照參照、EDT 限制、重複幀、解除訂閱、自我移除、三次開啟／重設、lost／close、Q/W/E slot、鍵盤 repeat／放開／失焦、死亡忽略按鍵均測。
- 真正 WINDOW_CLOSING 事件會 dispose、移除玩家／訂閱並釋放 Server listener。PNG 是真實 Swing printAll，另由 AI 檢視加速畫面。

保留失敗：tests-first-output.txt 因測試資料同 Tick 指定存活／死亡，觸發原重複幀防護，已改下一 Tick；不是產品故障。首輪 live Swing 關 host 時僅等網路 frame、未等 EDT previous，出現既有關房確認框，AI 用 Computer Use 按「關閉房間」協助結束；gui-output.txt／gui/ 不能當無介入結果。修正測試等待真正已顯示的 1 人快照後，gui-rerun 可自行完成，未為通過測試刪掉警告。

## Computer Use 真實按鍵補驗

另啟動獨立 PID 12712，用原 P0 ObserveP0Lobby 只讀診斷器呼叫正式 main；Computer Use 實際點大廳、填 P4-Keys、建立 5277 房間，**沒有先切英文／按 Shift**。Q 在 ArenaView 收到 401／402，BOMB 由技能欄移除並顯示倒數；manual-q-0.jpg 與 manual-key-output.txt。SPACE 首次按時已死亡、焦點在 Button，不算有效路徑；再點再玩後，62.355／62.357 秒 ArenaView 收到 SPACE 401／402。工具仍只是短按，不冒稱實體長按／失焦。

Alt+F4 正常關閉；原始日誌有 WINDOW_CLOSING／CLOSED、OBSERVER_STOP、PROCESS_SHUTDOWN，cleanup.txt 確認無 Java／5277 listener。沒有強制清理這個 GUI。

P4 限定範圍通過，實體不同輸入法／鍵盤／兩機仍須外部驗收。後續 P5 做正式逾時、異常包、動作滿佇列與慢端，不把本次當全部整合已通過。
