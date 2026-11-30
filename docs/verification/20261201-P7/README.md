# P7 可獨立交付檢查

2026-12-01 Asia/Taipei，Codex AI；feature/p7-delivery，開始 9142862。工作目錄有前階段期間獨立準備的 README／架構／計畫、AI 報告／貢獻表／交付單、打包工具及 GUI 重連測試，全部逐項核對後保存；正式遊戲來源仍與 P5 b06b607 相同。

五項必繳已建立來源對照：原始碼／啟動、實際架構與兩模式圖、二進位協定、AI 使用報告、個人貢獻表。另有 Demo／QA、外部雙機驗收單；個人工時／心得／簽核均待本人，使用者無第二台，不能宣告 P6／P7 整體通過或正式凍結。

新增真實 Swing 的離開→重新加入：用實際按鈕返回大廳、等房主人數下降、重新填標準表單加入，驗新 id 與恰好三個新 Observer 訂閱；加入與重連都等待實際顯示快照。這是 P7 交付前補足整個 GUI 重連路徑，不是改正式遊戲行為。

scripts/package.ps1 僅接受乾淨工作目錄，以 git archive 匯出確切提交的展示候選 ZIP 及 SHA-256，無 .git／編譯快取，不上傳／發布。候選封包標記 DEMO_CANDIDATE_NOT_FROZEN，外部雙機仍待驗。

## 乾淨副本結果

已提交候選 **8e923cafac1cf521e9f7822e92dd227f0cc0aaaa**，git archive 匯出並解壓到 build/clean-8e923ca。初始無 .git 或舊 build；在副本執行 test.cmd -Gui，於 12/1 00:07:52～00:08:31 通過 **383 checks**（核心 369＋live Swing 14），含新加入的完整 GUI 離開／重連。clean-tests-output.txt、clean-gui/（含 guest-reconnected.png）與 final-checks.json；AI 已檢視實際重連畫面。

初輪前置核對在確認無 .git／build 後，以原始 bytes 比對 Git blob 與 archive Java 檔而 AssertionError；原因是 git archive 依本機設定輸出 CRLF。保留 clean-precheck-note.txt，逐份確認 18 檔只有 CRLF/LF 不同；normalized 內容與候選相同，沒有修改正式來源，也不影響已執行的乾淨副本測試。clean-source.json 同時保存 blob／archive／normalized 雜湊。

所有正式 class 目標 major=61（Java 17 class 格式），但 runtime 仍是本機 JDK 25.0.2，不冒充原生 JDK 17 實測。封存 P0 的 39 份證據在 archive 內雜湊完全一致，scoped .gitattributes 保留原始位元組。cleanup.txt 記測試 exit 0、無 Java 程序。

完成後只更新紀錄，遊戲與測試／入口程式相對 8e923ca 不再修改；本機提交／整合 dev 後以 scripts/package.ps1 產生展示候選與 SHA-256。封版、實體雙機與人工簽核仍待外部。
