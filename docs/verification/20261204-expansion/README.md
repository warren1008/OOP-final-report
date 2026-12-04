# 五項擴充驗收｜2026-12-04

基準 f1643f5；獨立分支 delivery/warren1008-standalone-20261204。維持五人、自由重生、中途加入、長度排行、滑鼠／方向鍵與立即生效食物。只更新本獨立交付分支。

## 回歸與範圍

JDK 25.0.2，javac --release 17，24 份正式 Java；tests-first.txt（452）、tests-full.txt（463）、tests-reviewed.txt（470）。包含實際 TCP／兩個 Swing 視窗、五名額與小視窗、V4 固定 bytes／非法生命欄位、同 Tick 多死因、統計重置、觀戰換人及本人重生、聲音去重、四題正式規則練習與清理。gui-reviewed/ 保存最後回歸截圖；先前圖片原樣保留。

GUI 測試由測試夾具放置合法玩家／食物，再交正式世界推進、TCP 與 Swing 顯示；不是自然隨機試玩。BOMB 練習以正常世界步進後按 Q、等待正式倒數完成，沒有直接標記通過。

## 原生操作

native-*.png 記錄實際大廳、音效開關、進入／返回練習、加速／穿透／偷取完成（含 Q），最後正常關閉。炸彈題這次原生操作未掌握施放時機，撞牆失敗（native-practice-bomb-timing-failed.png），如實保留；不宣稱四題全由人工完成。音效開關／產生 PCM 已驗證，喇叭實際聽感未由人員確認。

## 持續與交付

soak/ 保存新版五個正式 Client 的本機 TCP 十分鐘結果：600012 ms、14765 次 pulse、重生請求 [6,2,0,4,4]（共 16 次）；20 筆定時採樣。result=PASS_LOCAL_TCP_ONLY，正常退出。本次程序與 5277 listener 均歸零；只代表本機連線，不是五個 GUI、雙機或拔線測試，也不將請求次數當成人工完成生命循環。

從提交 4a88fe7 匯出 ZIP（D8EED6C9A348D55E2DAB4B0957F9CD13B608EC9426F8244F9F9C86A1E555D4E6），全新解壓至無 .git 的 clean-expansion-4a88fe7，重新編譯／完整 GUI 回歸 **470 checks 通過**；詳 clean-tests.txt、clean-gui/、clean-source.json。24 份正式來源與受測副本全數一致，最終只再補文件／證據。cleanup-final.json 記錄全部本輪程序與埠釋放。

source-text-sha256.json 為正式來源 CRLF 正規化至 LF 的 SHA256；evidence-sha256.json 為本目錄原始檔 bytes（不含自身），保存失敗與成功證據，不清洗輸出。最終遠端／ZIP 核對另存 ignored build/delivery，避免遞迴提交。實體雙機／拔線、原生 JDK 17、實體長按／切窗、喇叭聽感、本人理解與課程簽核仍待外部。
