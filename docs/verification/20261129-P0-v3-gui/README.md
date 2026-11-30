# 第三版 P0 GUI 補充證據

測試者：Codex AI；開始日期 2026-11-29，實測跨至 2026-11-30，Asia/Taipei。環境蒐集 11/29 23:57:42；GUI 程序約 23:58～11/30 00:03，清理檢查 00:04:08（精確建立時間見 evidence-summary.json）。目錄沿用開始日期，不覆寫 upstream-review 或 11/20 證據。

結論：**第三版 P0 補充已通過啟動／基本 GUI 操作範圍**。P1～P7 未開始；V01～V15 並非全通過。沒有改三份正式來源、第二版、舊原型、正式 build/run/test，沒有遠端寫入；D1～D4 仍待確認。

## Git 與來源核對

起始乾淨 `dev`，提交 `ddc116f878096e366bb0b7b8a7dcd3a19a0cc7ee`；遠端 main 與本機 main 仍為 `35ef28db67bccc3b88ab0f242fafdbdc1b9c6113`，merge-base(dev, origin/main) 也是該提交，遠端沒有新增內容，不需再次 pull／merge。原型分支、固定標籤及歷史 P0 分支保留。沒有查 Issue／PR／Release，不能推定其數量。

第一次沙箱 fetch 發生 `getaddrinfo() thread failed to start`；經環境審核執行 fetch 與 ls-remote 成功。CIM／跨沙箱程序讀取先受限，最後經環境審核確認清理；不是遊戲錯誤，也沒有自製 UI Automation 或調整防火牆。

唯一受測來源：根目錄第三版資料夾三份 Java。測前與測後 SHA-256 相同，`git diff --exit-code origin/main -- <第三版資料夾>` 為 0。只編到 `build/p0-v3-gui`，不混入第二版或舊 Snake。JDK 25.0.2、`--release 17`，不代表原生 JDK 17 runtime 已測。

## 實際啟動與診斷方式

兩個獨立 JVM 都由 `ObserveP0Lobby` 呼叫未修改的 `ArenaClient.main`，真正操作原有大廳、開房與加入表單。診斷器只用 AWT 事件監聽與 EDT 100 ms 讀取現有 ArenaView 收到的 FrameState，記錄鍵鼠、焦點、玩家及程序關閉；不反射寫入，不代送控制，不改亂數、Tick、出生、技能或網路，不使用假快照。100 ms 採樣不是每一 Tick，不能以未採到 boosting=true 證明加速故障。診斷 Timer 在所有視窗 dispose 後自行停止，不代替正式資源清理。

| 日誌／PID | 實際角色 | 視窗 ID（僅本次） |
|---|---|---|
| client-a-output.txt／28500 | P0-Guest，首次 id=2，重連 id=3 | 789326 |
| client-b-output.txt／25776 | P0-Host，id=1，內含正式 ArenaServer | 527228 |

視窗列舉順序與程序啟動順序不同；檔名 a/b 以 PID 為準，截圖名稱則按角色標示。原始輸出保留；stderr 兩份皆空。啟動時使用 `Start-Process -WindowStyle Hidden` 隱藏 console，再由 Computer Use 顯示 Swing 視窗。

## GUI 操作與結果

| 檢查 | 預期 | 實際／證據 |
|---|---|---|
| 編譯 | 第三版三檔獨立成功 | 通過，compile-output.txt；診斷器 observer-compile.txt |
| 標準大廳 | 可操作建立／加入及欄位 | 通過；01、03、04 截圖，沒有跳過表單 |
| 技能說明 | 右上說明可開關，現有規則可讀 | 通過；02 截圖含成長、縮短、炸彈、穿透、偷取、Q/W/E、滿格替換、空白加速；參數與來源一致。普通食物未列於這個說明框，不自行補 UI |
| 兩 Client TCP | 房主與訪客收到同房快照 | 通過；05、09，兩端日誌 players=2；各有 41 個雙人同時存活採樣，見 evidence-audit.json。不是兩台實體電腦；之後未控制的房主先自然死亡，不代表持續雙人存活 |
| 方向鍵 | Right 改變收到的角度 | 通過基本路徑；訪客 129.280 秒 code=39 按放，角度由 -2.0606 漸轉至 0；鍵盤與滑鼠未驗所有方向／碰撞 |
| 滑鼠 | 點遊戲區可瞄準轉向 | 通過基本路徑；149.566 秒 MOUSE target=ArenaView，之後角度由 -2.0606 漸轉至約 -0.01158。未另證明純 mouseMoved 路徑 |
| Q 技能 | 已持有技能可由鍵盤啟用 | 通過 Q 基本路徑；203.749／203.758 秒 Q 按放，skills=[BOMB]→[]；08 截圖顯示炸彈圈與 10 秒倒數。未驗爆炸傷害、W/E、滿格替換或技能交互 |
| 空白按放 | 遊戲區收到按下／放開 | 通過輸入事件；207.966／207.967 秒 code=32。短按不足以驗證加速旗標、倍率、扣長、持續按住或失焦釋放；V05 留待後續 |
| 死亡／再玩 | 顯示個人 GAME OVER，再玩恢復本人 | 通過基本 GUI；06、07、13 及日誌。不是共同新局／完整公平性驗收 |
| 訪客退出／重連 | 返回大廳移除玩家，再加入成功 | 通過；10→11 房主人數 2→1；12 重連新 id=3，房主 id=1 未變 |
| 房主退出取消 | 提示其他玩家將斷線，取消仍留房 | 通過；14、15，快照繼續。對話框不暫停遊戲，取消後可能已自然死亡，未改此現有行為 |
| 房主確認退出 | 關 Server，訪客收到中斷提示 | 通過；16「連線已中斷」與「已離線」，17 可返回大廳，18 房主回大廳 |
| 視窗／程序清理 | 兩視窗正常關閉、程序與 listener 釋放 | 通過；兩端 WINDOW_CLOSING/CLOSED、OBSERVER_STOP、PROCESS_SHUTDOWN；cleanup.txt 無 Java、無 LISTENING／ESTABLISHED，5277 重新綁定成功，僅 TIME_WAIT。未 Stop-Process |

## 發現的操作問題與未測範圍

**中文輸入法會干擾技能／加速鍵。** 初次 Q／空白只收到 KEY_RELEASED（402），沒有 KEY_PRESSED（401），畫面出現輸入法提示。先在按鈕焦點 Shift、Ctrl+Space 未排除；在存活的 ArenaView 焦點按 Shift 切換直接輸入後，Q 按下／放開與技能啟用才成功，空白也收到兩事件。這是本機觀察及有效操作方式，不是已證明所有輸入法的根因，也沒有修改程式或系統設定。需要組員在自己的輸入法下補測；操作時先切英文。舊失敗事件保留，未改寫為第一次即成功。

本次只補 P0。持續按住空白、失焦釋放、W/E、完整食物／技能效果、State／Observer、正式逾時、異常協定、實體雙機、10 分鐘與乾淨新機仍未驗收。使用者未確認的 D1～D4 沒有被決定或實作。

## 重現入口

從專案根目錄，用實際 JDK 路徑執行；每次另建新輸出目錄，避免覆寫本次證據：

```powershell
$snakeJdk = 'C:\Program Files\Java\jdk-25.0.2\bin'
$snakeSource = Get-ChildItem -Directory | Where-Object Name -like '貪吃蛇第三版*'
$snakeJava = @(Get-ChildItem -LiteralPath $snakeSource.FullName -Filter '*.java' | Select-Object -ExpandProperty FullName)
New-Item -ItemType Directory -Path build/p0-v3-gui -Force | Out-Null
& "$snakeJdk\javac.exe" -encoding UTF-8 --release 17 -d build/p0-v3-gui $snakeJava
if ($LASTEXITCODE -ne 0) { throw '第三版編譯失敗' }
# 一般操作：分別在兩個終端執行同一行，原大廳不經診斷器：
& "$snakeJdk\java.exe" -cp build/p0-v3-gui arena.ArenaClient
```

需要同樣事件觀察時，另編診斷器後，兩端各執行一次下列 Java 命令，將 stdout/stderr 保存到全新路徑：

```powershell
& "$snakeJdk\javac.exe" -encoding UTF-8 --release 17 -cp build/p0-v3-gui -d build/p0-v3-gui docs/verification/20261129-P0-v3-gui/ObserveP0Lobby.java
& "$snakeJdk\java.exe" '-Dfile.encoding=UTF-8' '-Dstdout.encoding=UTF-8' '-Dstderr.encoding=UTF-8' -cp build/p0-v3-gui arena.ObserveP0Lobby
```

操作順序：房主填 P0-Host／5277 建立；訪客選加入，填 P0-Guest／127.0.0.1／5277；遊戲區切英文，測方向鍵、滑鼠與已取得的 Q，短按空白；死亡可再玩；訪客返回大廳、確認房主人數下降、再加入；房主離開先取消再確認；訪客看斷線提示後回大廳；最後正常關閉兩視窗。這是 P0 同機診斷入口，不是 P1 統一正式 build/run/test。

## 交接

本次文件／證據在 dev 工作目錄，未提交、未推送；最後狀態見 worktree-final.txt。AI 實測不是組員人工簽核，不計入個人貢獻或工時。後續開始 P1 或修正輸入問題需另有使用者指令；本次停在 P0。
