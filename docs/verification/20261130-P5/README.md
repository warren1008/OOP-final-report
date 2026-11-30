# P5 整合回歸與期限修正

2026-11-30 Asia/Taipei，Codex AI；feature/p5-integration，開始 f65edf0。保留已確認玩法與 VERSION 2，無遠端寫入。正式來源 18 檔，JDK 25.0.2／--release 17。

## 問題與修正

P1 已指出原 setSoTimeout 只限制單次 read 的閒置時間；持續慢送可延長整體握手／命令。新增 SocketReadDeadline，置於 BufferedInputStream 下，每次底層 read 按整個訊息剩餘時間設定 timeout：Server／Client 完整握手 5 秒、Server 每條命令（含等待 opcode）12 秒、Client 每幀 8 秒。connect 仍獨立 5 秒。有效封包編碼、技能、回合／重生規則不變。

readFrame 另拒絕負 Tick、非正／重複玩家 id、非法 colorIndex、length/bodyCount 不一致、負 effect／explode Tick、缺少 owner 的炸彈；Client 不讓倒退 Tick 取代最新狀態。名額、集合長度、有限 double、技能種類等原檢查保留。沒有宣稱涵蓋任意惡意輸入的全部可能或新增加密／認證。

## 驗證

正式命令 `test.cmd -Gui -GuiEvidence docs/verification/20261130-P5/gui-final`，tests-final-output.txt；**379 checks = 原核心 331 + P5 38 + live Swing 10**，無介入自動結束。初輪補測前 374 checks 另保存 tests-output.txt／gui/，沒有覆寫。

| 測試 | 實際 |
|---|---|
| Server 完整握手 | 每 400 ms 補一個 name byte 仍約 **5001 ms** 斷線，正式 5 秒，允許窗 4500～6500 |
| Server 完整命令 | 分段慢送 STEER double 仍約 **12003 ms** EOF，正式 12 秒，允許窗 11200～14500 |
| Client 完整握手 | 假房間慢送 status/id，約 **5002 ms** 拒絕，正式 5 秒 |
| Client 完整快照 | 每 600 ms 補 byte，約 **8012 ms** 顯示逾時，正式 8 秒，允許窗 7200～10000 |
| 有界動作佇列 | 在模擬鎖內阻止 Tick 消費，連送兩批 128，溢位關閉 Peer、名額釋放；不丟部分動作假裝成功 |
| RST／非法上行 | RST 移除後另一 Client 持續連線；非法 action、NaN STEER、錯 modified UTF 拒絕 |
| 慢端 | 低 receive buffer 的 Peer 不讀快照，5000 節狀態下另一 Client 仍推進至少 40 Tick；pending latest 為單一完整 byte[]，不是無界歷史佇列 |
| 非法下行／順序 | 多種非法 FrameState 拒絕；假 Server 先 Tick 2 後 1，Client 關閉，latest 仍 Tick 2 |
| 前階段／GUI | 固定 wire bytes、真實 TCP、所有世界場景、State、Observer、兩真實 Swing 與保持／失焦回呼全部回歸通過 |

正式門檻沒有縮短。假房間用於製造慢送／非法來源，清楚區分於正式 Server 的真實 TCP；GUI 動作仍是元件層，實體鍵盤／雙機另驗。慢端是有限負載場景，不是任意頻寬或所有長度的效能保證。

接 P6 可獨立的五 Client 同機 10 分鐘持續運作；使用者已確認無第二台電腦，實體 LAN／拔線不得假造通過，P7 交付文件可獨立準備但不能宣告最終封版。
