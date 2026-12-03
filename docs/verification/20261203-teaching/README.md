# 2026-12-03 教學觀測／玩家辨識驗證

基準 cef7ed257648f20811dd1f675e35c7c3f1347f41，分支 feature/teaching-observation-20261203；fetch 核對 origin/dev 與基準一致。使用者授權執行先前建議的教學觀測面板＋小幅辨識優化，仍維持 12/6 凍結、12/11 展示。操作者 Codex AI，無子代理。此輪不是實體雙機、人工簽核或正式封版。

## 實作與界限

- TeachingPanel 是同一 ArenaModel 的真實可選 Observer；預設不訂閱，展開 3→4、收起 4→3，反覆切換不累加。離線／離開／關閉清理資料與 Timer，重連不延用舊玩家／生命觀測。
- 玩家存活／死亡由快照 alive 對照既有 Server State，不宣稱 Client 直接存取 Server PlayerState。最近觀測只比較本面板收到的快照，隱藏／合併期間可能略過中間事件，不是完整戰況紀錄。
- 「距通知」是 System.nanoTime 的本機 Observer 通知間隔；不是網路收包時間、Ping、心跳 RTT 或每秒更新率。
- PlayerMarker 在棋盤名稱、排行榜、雷達顯示相同連線 #id，重名／名次改變不影響編號，同連線重生不變，重連換 id。技能原有圖示／文字保留，不把原有功能算成本次新增；人工色覺辨識未驗。
- Server／Client／World／快照／State／二進位協定與基準相同，見 protected-source-check.txt。沒有死亡原因、練習場、回合制或新技能。

## 自動回歸與視覺檢查

Windows，Oracle JDK 25.0.2，javac --release 17，20 份正式 Java。命令：

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\build.ps1 -Test -Gui -GuiEvidence .\docs\verification\20261203-teaching\gui-reviewed
```

| 輪次 | 輸出 | 結果及用途 |
|---|---|---|
| 首輪 | tests-first-output.txt、gui/ | 407 checks，初步觀測／切換與一般／小視窗截圖 |
| 加強生命週期與重名／五人檢查 | tests-final-output.txt、gui-final/ | 408 checks；五人最小視窗雷達編號擁擠，視覺檢查未接受該版排版，雖自動斷言通過仍繼續修正 |
| 排版修正後 | tests-size-fix-output.txt、gui-reviewed/ | 408 checks（核心 390＋GUI 18），緊湊排行榜、保留雷達空間，標籤依空間避讓並以引線對照位置；檢查前後截圖 |

新增核心 21 項涵蓋真實訂閱解除、單調時鐘、alive→dead→respawn 顯示、反覆切換、斷線／重連與計時器停止。GUI 實際檢查展開後四訂閱且 Timer 啟動、收起後三訂閱且 Timer 停止。五人截圖是兩個 Swing 視窗＋三個無 GUI 的正式 ArenaClient／真實 TCP，包含兩個同名玩家和 20 字中文名字；不是五 GUI，也不是兩台電腦。

既有正式 5／8／12 秒期限、完整規則／技能、實際 GUI 長按綁定／合成失焦、離開再加入、新 id、關閉與連接埠重綁一併回歸。控制時序為元件／測試操作，不冒充實體長按或切窗。

## 原生視窗補驗

從同一首輪正式 classes 啟動兩個獨立 javaw JVM（只差後續雷達排版修正；觀測生命週期與編號機制相同），未用輔助器代填。程序角色見 native-host-process.json／native-guest-process.json。

| 操作 | 實際觀察／證據 |
|---|---|
| 標準大廳建立／加入 | 原生點選、中文暱稱教學房主／教學訪客、127.0.0.1:5277；顯示 2 / 5 |
| 展開／收起 | 頁首按鈕切換地圖上方面板，顯示四訂閱；收起恢復版面，反覆展開仍四訂閱；native-guest-hidden.png |
| 死亡／本人重生 | #2 EliminatedState → AliveState，最近觀測變為出局→重生，編號維持 #2；native-guest-eliminated.png／native-guest-respawn.png |
| 房主關閉 | Alt+F4 出現其他玩家會斷線提醒，再確認關房；native-host-close-warning.png |
| 訪客離線 | 已斷線、訂閱 0、舊玩家／更新／長度清空；native-guest-disconnected.png |
| 正常關閉／清理 | 兩程序正常結束，PID 36728／23504 不存在、TCP 5277 無 listener，stderr 皆 0 bytes；cleanup.txt |

原生方向鍵兩次短按時，視窗已自然死亡，因此不記為存活轉向成功；不掩飾為鍵鼠全通過，也不因此判定控制故障。核心與 GUI 既有控制回歸仍通過。本輪不重做先前所有技能實體按鍵，不用原生截圖替代規則測試。

## 保存與待辦

source-sha256.json 保存測試當下 20 份正式來源的原始位元組雜湊；Git checkout 會依 Windows 設定轉換 Java 換行，PlayerMarker／TeachingPanel 原測試檔為 LF，轉成 CRLF 不影響內容。另以 source-text-sha256.json 保存只將 CRLF 正規化為 LF 的來源雜湊，供工作目錄／Git archive 對照，不把換行差異當成程式差異。environment.json 保存環境與起始版本；final-cleanup.txt 保存最終自動測試後程序／listener。最後觀察到的 Java PID 35780 是 VS Code Java language server，核對後保留；本輪測試 JVM 為 0，沒有誤關編輯器。證據檔雜湊見 evidence-sha256.json（不含自身）；.gitattributes 對本證據目錄停用文字轉換，讓原始日誌／截圖與證據雜湊在 checkout／archive 後保持一致。各輪分開保存，沒有用修正後圖片覆寫原先問題。

實體雙機、真實拔線、原生 JDK 17 runtime、實體長按／切窗、人工色覺辨識與個人理解／簽核仍待外部。老師是否接受相對期中提案的自由重生、個人 State、二進位協定仍需人工確認。遠端推送另依使用者授權，本輪未自動推送。
