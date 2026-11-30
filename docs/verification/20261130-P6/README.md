# P6：本機持續運作與外部雙機界線

開始日 2026-11-30，Asia/Taipei，Codex AI；feature/p6-local-endurance，正式程式基準 b06b607。使用者明確答覆目前無第二台電腦，先完成可獨立工作並列待外部驗收。

## 本機工具與方法

`powershell -File scripts/soak.ps1 -Seconds 600 -Evidence <新目錄>` 編譯同一份正式程式及 SoakTest，建立一個正式 ArenaServer、五個正式 ArenaClient、五條 loopback TCP。每約 40 ms 送連續角度與加速開關，持有技能時週期使用；死亡時要求本人重生，檢查每個 Client 無 error、持續五個玩家、Tick 不倒退、自己的 id 仍在快照中。每 30 秒記 CSV：時刻、elapsed、Tick、connected、alive、respawn_commands 與 JVM used heap。

移動軌跡／技能／食物與死亡仍由正式世界決定；沒有假快照、凍結 Tick、替換規則或縮短期限。程式基準在整段持續運作中不變。respawn_commands 是送出請求次數，可能包含重複請求，不冒充精確成功重生次數；三次個人生命週期的精確斷言另見 P3。

## 結果

**本機已通過**，11/30 23:54:30～12/1 00:04:30，實測 elapsed_ms=600007，五 Client、14755 次操作 pulse、20 次重生請求（分別 1／8／0／6／5）。20 筆 CSV 定時採樣全部 connected=5 且 Tick 遞增，期間無 Client error／名額錯誤／Tick 倒退。used heap 最大觀察 152465968 bytes，僅為有限採樣，不宣稱無限期無洩漏或效能保證。

summary.txt 為 PASS_LOCAL_TCP_ONLY，Java／腳本 exit 0；cleanup.txt 確認 PID 28472 不在、無 Java、無該 PID 擁有的 TCP。沒有強制終止。正式來源整段與 b06b607 相同；只有測試工具及獨立 P7 文件／GUI 重連測試準備的未提交修改，未影響受測正式程式。

## 仍待外部驗收

本機五 TCP Client 不等於五個持續操作的 GUI，也不是兩台實機。實體兩機同版啟動／區網、雙機至少 10 分鐘、兩機實體鍵鼠與切窗、真實拔線／Wi-Fi、原生 JDK 17 runtime 都未驗證。使用者目前無第二台，P6 整體保持「待外部驗收」。不得用本機結果將 P6／P7 宣告全面完成。
