# P1 結構／入口／協定

操作者 Codex AI；2026-11-30 Asia/Taipei。開始提交 c7d926e，分支 feature/p1-structure，開始乾淨。fetch 確認 origin/main 仍 35ef28d。使用者已確認 D1～D4：5 人、自由重生／中途加入、連續角度鍵鼠、長度榜，並授權依序進行。沒有遠端寫入。

正式來源從上傳第三版三檔抽出 12 類別到 src/main/java/arena，仍為 package arena。source-extraction.json 記對應與抽出時雜湊，extraction-audit.txt 核對所有類別內容；除 ArenaServer.main 新增可選 port 之外沒有改動類別內容。三份上傳原檔、第二版及 A1143349_previous 均未修改；舊原型與起始 c7d926e 比較，不拿含本機改動的舊原型硬比 origin/main。

build.cmd／run-client.cmd／run-server.cmd／test.cmd 預設 Arena；-Prototype 明確進入歷史原型，capture.cmd 明確為歷史擷取。編譯使用既有 JDK bin、UTF-8／--release 17，每次輸出獨立 generation，避免殘留類別與重新編譯刪除開啟中 Client 類別。正式來源／測試／歷史來源／歷史測試 classpath 分離。原生 JDK 17 runtime 尚待外部驗收。

| 檢查 | 預期／實際 |
|---|---|
| 正式 build.cmd | 通過，12 production files；三個歷史來源目錄不納入 |
| test.cmd | 通過 172 checks；tests-generation-output.txt，包含 golden bytes、快照不可變／Unicode、分幀／截斷、無效欄位、動作界限與真實 TCP |
| 真實 TCP | version 1／錯 magic／無效名稱拒絕、5+1 名額、BOOST_ON/OFF、EOF、碎包 hello／STEER、連包命令、未知 opcode、Server 關閉釋埠 |
| 原型 build | 通過 4 production files；prototype-build.txt，沒有重跑舊 55 斷言或挪作 Arena 成績 |
| Server 啟動入口 | scripts/run.ps1 -Mode Server -Port 55277 成功，listener 與主程式輸出一致；launcher-*。只強制清理該專用測試程序，不冒稱 GUI 正常退出測試 |
| 類別抽出 | 12 類別內容比對通過；原 GUI 類別無邏輯改寫，本階段未重新宣稱 GUI 實測，P0 截圖只適用原先受測版 |

第一次 test.cmd 在沙箱無法連 loopback，tests-first-attempt.txt 保留 Permission denied；經環境審核後通過，不當成程式缺陷。tests-output.txt 是第一次可用 TCP 成功輸出；後來加入隔離 generation 後重跑的正式結果為 tests-generation-output.txt。

已發現限制：原協定 timeout 是每次 read 的閒置期限，半包持續補資料可能延長整體握手；P5 必須另外驗證及必要修正。有限分包測試不等於整體期限通過。P1 不是完整技能、State／Observer、正式逾時、慢端、雙機或 10 分鐘驗收。P2 起再補可控場景，P3 按已確認自由重生設計具體 State，P4 補共同快照 Observer。

重現：根目錄 `.\build.cmd`、`.\test.cmd`、`.\build.cmd -Prototype`。啟動 `.\run-client.cmd` 或 `.\run-server.cmd -Port 5278`。詳根目錄 README 及 docs/通訊協定.md。階段完成後本機提交並整合 dev，確切 hash 由 Git log／交接提供。
