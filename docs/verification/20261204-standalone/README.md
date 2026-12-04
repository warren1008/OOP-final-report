# 2026-12-04 獨立交付驗證

基準 759226a，分支 delivery/warren1008-standalone-20261204。工作目錄與原專案分開，正式來源只保留 src/main/java/arena、對應測試只保留 src/test/java/arena。原第二／三版、早期 Snake、舊原型測試與截圖不在本交付樹，Git 歷史與來源註記保留。沒有子代理。

## 授權與規則

使用者明確確認：加速與穿透吃到立即生效；加速 1.7 倍、十秒、不扣長度，重吃刷新不疊加，移除空白鍵加速；穿透十秒並刷新。炸彈／偷取留在 QWE；其他原有玩法與美術沿用。這與先前「沿用第三版」的暫定決策不同，以本次確認為準。協定升為 VERSION 3，保留五人、自由重生與中途加入。

## 回歸命令

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File ./build.ps1 -Test -Gui -GuiEvidence ./docs/verification/20261204-standalone/gui-final
powershell.exe -NoProfile -ExecutionPolicy Bypass -File ./scripts/soak.ps1 -Seconds 600 -Evidence ./docs/verification/20261204-standalone/soak
```

| 輪次 | 結果 |
|---|---|
| tests-first.txt | 舊測試仍以技能鍵啟用穿透，和新規則不符；改為真正食物拾取，不改產品迎合舊測試 |
| tests-second.txt／gui | 417 checks 通過；食物雙效果場景截圖太早，相機還未追上受控重生位置，因此補等待畫面更新後再擷取 |
| tests-bytefixture-first.txt | 新增獨立固定 byte fixture 時手抄零位數有誤；按協定欄位拆開修正 fixture，保留原失敗輸出 |
| tests-final.txt／gui-final | **423 checks 通過**；含 V3 固定 bytes／非法資料與清楚的雙效果圖 |

測試以固定世界／反射配置場景、正式規則、真實 TCP、GUI 元件動作分層記錄。原生視窗另驗大廳與食物說明。雙 Swing 共用測試 JVM；五人版面是兩 GUI 加三個無 GUI 正式 Client，不宣稱兩實機或五 GUI。GUI 拾取場景將訪客用正式死亡／重生程序重置，僅放置食物，不直接設定效果；新效果由 eatFood 與 TCP 實際傳到畫面。

## 視覺檢查

native-lobby.png 是原生大廳；native-guide-before.png／native-guide-shortened.png 記錄長句截斷檢查；native-guide-reviewed.png 是換行後完整說明。原生程序見 native-*-process.json。gui-final/guest-food-effects.png 顯示空技能欄、加速倒數與蛇頭穿透倒數同時存在，不用按 QWE／空白。

說明排版在全回歸後單獨修正；原生重新編譯檢查。soak-core-build-comparison.json 比對世界、網路、狀態、控制等十個正式 class，與持續測試 build 相同；只有技能說明文字／排版調整。乾淨副本會以最終來源再跑完整回歸。

## 仍待完成

十分鐘本機結果為 PASS_LOCAL_TCP_ONLY：600030 ms、五 Client、14725 次 pulse、四次重生請求；詳 soak/summary.txt 與 samples.csv。cleanup-before-archive.json 確認本輪 JVM 為零，其他編輯器 Java 保留。從 7bca7d3 匯出無 .git／舊 build 的乾淨副本，20 份來源一致，重新編譯完整 423 checks 通過。clean-source.json、clean-tests.txt、clean-gui/ 與 cleanup-final.json 保存結果；最終提交只新增文件／證據，程式與受測副本一致。實體雙機／拔線、JDK 17 runtime、人工理解及課程簽核待外部。遠端只推新交付分支，不更新 main／dev。

## 完整性

source-text-sha256.json 對正式 Java 只將 CRLF 正規化為 LF 後取雜湊，避免 Git 換行設定造成誤判。evidence-sha256.json 保存本目錄各檔原始位元組（不含自身），.gitattributes 保留原始日誌／截圖，原始輸出空白不清洗。所有失敗／修正前畫面保留，未用成功結果覆寫。GitHub 只新增本交付分支；推送後 ref 與交付 ZIP 核對另保存於 build/delivery（不納入原始碼）。
