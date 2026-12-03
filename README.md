# 多人連線貪吃蛇 Arena

第一次試玩請先看 [玩家操作指南：開始使用.txt](開始使用.txt)。依序帶你開啟大廳、同機雙視窗、加入朋友房間、操作技能與退出。

正式來源為 `src/main/java/arena/`。以組員第三版為基礎整理；根目錄第二／三版資料夾與 `A1143349_previous/` 是歷史對照，不再平行修改，不會納入正式編譯。所有玩家應使用同一次更新的版本。

2026-12-03 新增選用的「教學觀測」：連線後點右上角展開／收起，顯示伺服器快照中的存活／死亡、更新 Tick、實際訂閱數與最近觀測到的生命狀態變化。時間是距本面板上次收到畫面通知的間隔，不是 Ping。地圖、排行與雷達共用 `#玩家編號`；同連線重生不變，重新加入換新編號。這些顯示優化沿用既有玩法與 VERSION 2。

2026-11-30 使用者確認：**5 人，第 6 人拒絕；自由重生、可中途加入；連續角度與滑鼠／方向鍵；長度排行榜。** 不新增全員準備、共同回合、獨立分數或共同勝者。特殊食物與技能先沿用第三版，依測試修錯。

## 編譯、啟動與測試

需要 JDK 17 以上，沒有外部函式庫。腳本會找既有 JDK；找不到可設定 `SNAKE_JAVA_HOME` 為安裝根目錄（不是 bin）。本機實測使用 JDK 25.0.2 搭配 `--release 17`，原生 JDK 17 runtime 待外部驗證。

```powershell
.\build.cmd       # 只編譯正式 Arena
.\run-client.cmd  # 開啟大廳；兩個玩家就執行兩次
.\test.cmd        # 只測 Arena，與舊原型分開
.\test.cmd -Gui   # 再加兩個真實 Swing 視窗／TCP 的自動測試，會自行關閉
```

同機操作：第一個大廳輸入名字，選「建立房間」，預設埠 5277；第二個選「加入房間」，填自己的名字、房主位址 `127.0.0.1`、5277。大廳已內建正式 Server，無需先另開 Server。

需要專用 Server 時才執行 `.\run-server.cmd -Port 5278`，兩個 Client 都從大廳「加入房間」填該埠。不同電腦填 Server 所在電腦的區網 IP；實體雙機驗收仍須實測，不以 loopback 代替。

目前核心 390 checks，加上 live Swing／重連／觀測共 408 checks；完整測試含正式 5／8／12 秒的期限檢查，約需 40 秒，GUI 另花數秒。測試用合成慢送端／元件動作與真實人手操作分開記。五 Client 同機持續運作工具：`powershell -File scripts/soak.ps1 -Seconds 600`，結果仍不代表實體雙機。

滑鼠瞄準、方向鍵轉向，按住空白消耗長度加速，Q/W/E 使用對應技能；右上角可開啟「食物與技能」。死亡可再玩，只重生本人；離開後重新加入是新連線／id。房主離開會關閉房間並中斷其他玩家，畫面會先提醒。

P4 已修正 P0 的遊戲區輸入法攔截：棋盤不接收組字，文字欄仍可輸入中文。真實 Q／空白已補驗；自動綁定持續加速／失焦回呼已過，實體鍵盤長按／切窗與雙機仍待外部驗收。完整技能測試不能只依說明框或 P0 啟動判定通過。

每次編譯使用 `build/arena/runs/<時間與識別碼>/classes` 與獨立 test-classes，避免殘留類別或重新編譯影響正在玩的 Client。啟動腳本自行選取剛編譯的那份，不依賴固定舊 build/classpath。建置快取不納入 Git。

## 來源與責任

| 正式檔案 | 責任 |
|---|---|
| ArenaServer、ArenaClient | TCP 接入、收送、排程與資源關閉 |
| ArenaWorld | 世界移動、碰撞、食物、技能與重生 |
| FrameState、ArenaWire | 不可變快照、VERSION 2 二進位編碼／解碼 |
| SocketReadDeadline | 整份握手／命令／快照讀取期限 |
| PlayerState、AliveState、EliminatedState | Server 端個人存活／死亡的具體 State 委派 |
| ArenaModel、ArenaSnapshotListener | EDT 共同快照 Subject／Listener |
| TeachingPanel、PlayerMarker | 選用的真實快照 Observer／通知間隔，以及三個畫面的共同玩家編號 |
| SnakeArena | 大廳與房間協調、背景連線與 EDT 更新 |
| LobbyPanel、MatchPanel | 大廳、對戰版面與個人結果 |
| ArenaView、ArenaPoster、FoodGuide、Theme | 地圖／控制、封面、技能說明與共用樣式 |

P1 是從組員三個檔案抽出原有 12 類別，保留 package arena 與現有美術／規則。P2 已補可控技能場景，P3 由 PlayerState／AliveState／EliminatedState 具體委派，P4 由 ArenaModel／ArenaSnapshotListener 通知棋盤、排行與結果。正式整合與外部驗收仍以紀錄為準。詳 [開發計畫](專案程式開發.md)、[開發進度](docs/開發進度.md)、[通訊協定](docs/通訊協定.md)、[驗收紀錄](docs/驗收紀錄.md) 與 [AI 使用紀錄](docs/AI使用紀錄.md)。

## 歷史原型

11/05 原型固定分支 `prototype/multiplayer-20261105`、標籤 `prototype-20261105`，舊版成果與測試保留。現在 checkout 若要對照：

```powershell
.\build.cmd -Prototype
.\test.cmd -Prototype
.\run-server.cmd -Prototype -Port 12345
.\run-client.cmd -Prototype -Name PlayerA -HostAddress 127.0.0.1 -Port 12345
.\capture.cmd     # 明確是舊原型提示擷取，會更新歷史固定截圖路徑
```

原型獨立輸出到 `build/prototype/runs/`；13 情境／55 斷言只適用原型。第三版 VERSION 2、第二版 VERSION 1、舊 Snake 不可混連或混編。同名 Arena 類別不可遞迴一起編譯。舊操作說明另存 [歷史使用說明](docs/planning-history/開始使用_原型_20261105.txt)。

## 證據與 Git

[P0 GUI](docs/verification/20261129-P0-v3-gui/README.md) 保存真實大廳／兩 Client、20 張截圖與清理證據；[P1](docs/verification/20261130-P1/README.md) 保存拆檔比對、入口與協定測試。不要覆寫歷史證據，重新驗證使用新的日期／時間目錄。

遠端 [warren1008/OOP-final-report](https://github.com/warren1008/OOP-final-report)；開始工作先 fetch、看 status／差異，保留組員新增內容。本機階段成果可提交並整合 dev；push、PR 或遠端合併仍須另詢問。本次不自動推送。

P1～P5 已通過限定範圍，五 TCP 同機 600007 ms 與乾淨副本 383 checks 已通過；實體雙機及人工簽核仍待外部，尚未正式封版。五項必繳、雙機待驗單與展示／QA 見 [交付與外部驗收](docs/交付與外部驗收.md)。已核對並提交後，可用 `powershell -File scripts/package.ps1` 從該提交建立展示候選 ZIP 與 SHA-256；封版仍須外部驗收及組員簽核。
