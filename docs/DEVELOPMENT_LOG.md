# GraffitiMix IME 開發演進總覽（時序彙整）

> 專案：[`sisyphis/graffiti-mix-ime`](https://github.com/sisyphis/graffiti-mix-ime)  
> 時區基準：全篇統一換算為**台灣時間（UTC+8）**

---

# 一、專案創立與 `v1.0.0` 初版上架

### `2026-12-25 23:22 – 23:56`｜需求定案、三模組建置與原型驗證
- **四大核心需求**：Palm OS Graffiti 1 英文/數字/符號手寫、嘸蝦米（`.cin` 匯入）、混合式注音手寫（自然多筆＋類 Graffiti 單筆連寫）、分類符號表鍵盤。
- **建置共用資料（`shared-data/`）**：
  - `graffiti_templates.json`（26 字母、10 數字、17 符號、5 指令）
  - `bopomofo_templates.json`（37 注音 + 4 聲調雙軌模板）
  - `bopomofo_dict.json`（取自 MIT 開源專案 OpenVanilla McBopomofo：1,366 音節、13,789 單字、12,003 詞組）
  - `symbols.json`、`boshiamy_demo.cin`
- **雙端實作與驗證**：
  - 完成網頁版互動原型 `web-prototype/`（`node --test` 6/6 通過，辨識延遲 `0.6–1.7 ms`）。
  - 完成 Android 原生輸入法 `android-ime/`（`testDebugUnitTest` 7/7 通過，產出 `app-debug.apk` 5.7 MB）。

### `2026-12-26 12:14 – 12:27`｜GitHub 開源上架與 `v1.0.0` Release
- 補齊 `.gitignore`、`LICENSE`（MIT）、`README.md`，初始 commit `4f18aac`。
- 建立公開 repo `sisyphis/graffiti-mix-ime` 與 `v1.0.0` Pre-release。

---

# 二、`v1.0.1`：拼音輸入、嘸蝦米連打與 CI/CD 自動發布

### `2026-12-26 15:03 – 18:48`｜實作 `v1.0.1`（commit `72104e6`）
- **辨識強化**：重整 `B`/`D`/`O`/`P` 模板並於 `GraffitiRecognizer.kt` 加入幾何特徵加權。
- **新增漢語拼音**：`PinyinComposer.kt`（無聲調自動斷詞，`ü` 用 `v`，共用 `bopomofo_dict.json`）。
- **嘸蝦米連打初版**：新增 `PhraseLexicon.kt`，搭配 Viterbi Beam Search 自動斷詞與 `BoshiamyDatabase` v2（`user_phrases` 慣用詞學習）。
- **介面與操作修正**：中文全形標點、空白/刪除鍵長按連發、上方單字模式列（`[英][數][蝦][注][拼]`）、`WindowInsetsCompat` 安全邊距、設定頁輸入法排序/開關。
- **驗證**：Android 11/11 通過；網頁版 6/6 通過。

### `2026-12-26 19:18 – 20:07`｜導入 GitHub Actions 自動發布（commit `054a0ae`）
- 新增 `.github/workflows/android-release.yml`：推送 `v*` tag 即自動測試、編譯並掛載 APK 至 GitHub Release。
- 確認雲端 VM 資源充裕（磁碟 `98 GB`），且對話與專案綁定 Google 帳號。

---

# 三、`v1.0.2`：固定簽章升級與實測修正

### `2026-12-26 22:48 – 22:56`｜發布 `v1.0.2`（commit `e8f74b0`）
- **固定簽章金鑰**：存入 GitHub Actions Secrets 並設定自動遞增 `versionCode`，此後皆可直接覆蓋安裝免移除舊版。
- **辨識與連打修正**：加入 `V`/`Q` 幾何特徵；調整切分懲罰解決 `fwveei` 誤拆（優先「匯出」）。
- **介面與功能**：修正反白文字 Backspace 刪除；底部功能鍵改純圖示並左右留白 `56dp` 避開系統按鈕；中文 `-` 改輸出 `、`；新增慣用詞庫匯出/匯入（UTF-8 `.txt`）。

---

# 四、`v1.0.3`：手動加詞（DB v3）與底部按鍵對齊

### `2026-12-26 23:50 – 2026-12-27 08:32`｜發布 `v1.0.3`（commit `c06a0b1`）
- **注音自動加詞**：`BopomofoComposer` 接入共用 `PhraseLexicon` 與資料庫持久化。
- **獨立 `+詞` 手動加詞模式（方案 C）**：`BoshiamyDatabase` 升級至 **DB v3**（新增 `manual` 欄位），支援反白一鍵加入、游標前快選與手寫組新詞，並可透過注音/拼音反查整詞輸出（最長 8 字）。
- **底部按鍵視覺對齊**：新增 `ActionKeyView.kt` 以 Canvas 向量圖示繪製，統一鍵高 `42dp` 並關閉 `isBaselineAligned`。
- **防拆字雜訊**：`BoshiamyEngine` 抑制未手動加入的 2 字以上 `一～十` 純數字組合（如 `see`、`rjj`、`fll`）。

---

# 五、`v1.1.0-beta`：大千 41 鍵注音鍵盤與觸控筆優化

### `2026-12-27 13:22 – 15:02`｜分支 `feat/bopomofo-keyboard` 與 `v1.1.0-beta.1`
- 開立獨立分支 `feat/bopomofo-keyboard`，新增 **`BopomofoKeyboardView.kt`**（標準大千 41 鍵，取代注音手寫區），並加強 `reh` → `蕭` 防拆字（`a3e1075`）。
- 修復 `bopomofoKeyboardView` 漏初始化閃退（`208d5cb`）。
- 設定頁頁首改為兩行顯示版本號、移除注音手寫設定、隱藏 `StrokeGuideActivity` 注音分頁，發布 **`v1.1.0-beta.1`**（`d3c2ef4`）。

### `2026-12-28 13:59 – 15:01`｜觸控筆辨識優化 → `v1.1.0-beta.2`（`fab3be5`）
- 新增 `[0.25, 0.5, 0.25]` 移動平均平滑濾波（`StrokeUtils.smoothStroke`）。
- `WritingPadView` 鎖定 `activePointerId` 防誤觸，`ACTION_CANCEL` 丟棄中斷筆畫。
- 加入寬扁橫線防呆（防止 `SPACE`/`BACKSPACE` 誤判為 `M`）與 `H vs I`、`C vs G` 幾何區分。

---

# 六、`v1.1.1-beta`：借鏡 LIME、嚴格詞庫模式與聯想補碼

### `2026-12-28 21:31 – 22:26`｜`v1.1.1-beta.1` & `beta.2`
- **分析 `lime-ime/limeime` 後導入 3 項改進**（`v1.1.1-beta.1`，`819d96b`）：
  1. 上下分層組字／候選列。
  2. `BoshiamyCandidateKind`（`EXACT` / `FULL_PHRASE` / `PARTIAL` / `PREFIX`）視覺區分。
  3. `ldChain` 分段連打整詞學習。
- **手寫辨識**：補強短左腳 `h`；分離 `V` 與 `U`（`V` 僅保留右頂水平延伸版）。
- **版面修復**（`v1.1.1-beta.2`，`3b364c1`）：移除 `HorizontalScrollView`，改用常駐固定高度 `24dp` 的全寬 `TextView` 防止 `too` 被遮蔽與鍵盤跳動。

### `2026-12-29 01:01 – 01:31`｜四級排序與版面精簡 → `v1.1.1-beta.3`（`0c6ac82`）
- `BeamHyp` 改用 `coveredMask: Long` 修正重疊詞重複計數，實作四級覆蓋率排序（修正 `lonolrubpspxe` →「高度降低」）。
- 精簡輸入區高度（共省約 `54dp`）：功能鍵 `42→28dp`、辨識備選 `32→24dp`、`composingRow` `24→18dp`、手寫區 `235→207dp`。

### `2026-12-29 22:11 – 22:39`｜聯想補碼與 `Y/V` 修正 → `v1.1.1-beta.4`（`e2ac735`）
- `composingRow` 微調至 `20dp`（加 `2dp` 底部內距）避免 `g/p/q/y` 下延裁切。
- 新增 `hasSecondDrop` 修正 `y` 誤判為 `v`。
- 新增連續重複虛詞懲罰（`-2.5`，不懲罰句首單碼虛詞）。
- 實作詞庫**聯想補碼**（`ddofdu` → `照明e`）。

### `2026-12-30 11:50 – 15:32`｜嚴格詞庫模式 → `v1.1.1-beta.5` & `beta.6`
- **`v1.1.1-beta.5`**（`ccc8099`）：切換為**嚴格詞庫模式**，多字候選僅保留 100% 詞庫覆蓋組合；無符合詞語時最長合法單字排最前（如 `ooqqeej` →「戰」）。
- **`v1.1.1-beta.6`**（`ca41f6e`）：`PhraseLexicon` 新增 `userFollowingChars`，讓**使用者慣用詞與手動詞**同步支援聯想補碼並優先排序。

---

# 七、`v1.1.1` 正式發布、併回主線與專案清理

### `2026-12-30 22:34 – 22:56`｜正式發布 `v1.1.1` 並併回 `main`
- 在 `v1.1.1-beta.6`（`ca41f6e`）打上正式版 tag `v1.1.1` 並推送，由 GitHub Actions 打包正式版 APK。
- 確認 `origin/main` 與 `v1.1.1` 可 cleanly fast-forward，將 10 個 commit 正式併回 `main`。

### `2027-01-02 13:02 – 13:12`｜移除 `web-prototype` 與更新 `README.md`
- 確認 `android-ime` 與 CI 不依賴 `web-prototype/`，予以移除（commit `9a750b9`，保留 git 歷史）。
- 更新 `README.md` 反映 `v1.1.1`、大千 41 鍵注音鍵盤、漢語拼音共用 `bopomofo_dict.json` 致謝、嘸蝦米連打/嚴格詞庫/觸控筆優化。
- 加入 **Google Antigravity (AGY)** Vibe Coding 協作開發註記（commit `7019313`）。

---

## 版本演進一覽表

| 版本 / Tag | 台灣時間 (UTC+8) | Commit | 類型 | 核心里程碑 |
| :--- | :--- | :--- | :--- | :--- |
| `v1.0.0` | 2026-12-26 12:27 | `4f18aac` | Pre-release | 初版上架（Graffiti 1 + 嘸蝦米 + 注音手寫 + 符號表） |
| `v1.0.1` | 2026-12-26 19:28 | `72104e6` | 正式版 | 漢語拼音、嘸蝦米連打初版、`B/D/O/P` 修正、CI/CD 導入 |
| `v1.0.2` | 2026-12-26 22:56 | `e8f74b0` | 正式版 | 固定簽章金鑰、圖示底部列、慣用詞匯出、`fwveei` 修正 |
| `v1.0.3` | 2026-12-27 08:32 | `c06a0b1` | 正式版 | 注音自動加詞、`+詞` 手動加詞（DB v3）、向量圖示對齊 |
| `v1.1.0-beta.1` | 2026-12-27 15:02 | `d3c2ef4` | Pre-release | 大千 41 鍵注音鍵盤取代注音手寫 |
| `v1.1.0-beta.2` | 2026-12-28 15:01 | `fab3be5` | Pre-release | 平板觸控筆平滑濾波、`pointerId` 鎖定、`SPACE`/`H`/`C` 優化 |
| `v1.1.1-beta.1` | 2026-12-28 22:05 | `819d96b` | Pre-release | 借鏡 LIME（分層候選、類型著色、`ldChain`）、短左腳 `h`、`V/U` 分離 |
| `v1.1.1-beta.2` | 2026-12-28 22:26 | `3b364c1` | Pre-release | `composingRow` 固定高度防遮蔽與跳動 |
| `v1.1.1-beta.3` | 2026-12-29 01:31 | `0c6ac82` | Pre-release | `coveredMask` 四級排序、輸入區精簡（省約 `54dp`） |
| `v1.1.1-beta.4` | 2026-12-29 22:39 | `e2ac735` | Pre-release | `composingRow 20dp`、`Y/V` 修正、重複虛詞懲罰、聯想補碼 |
| `v1.1.1-beta.5` | 2026-12-30 13:03 | `ccc8099` | Pre-release | 嚴格詞庫模式 |
| `v1.1.1-beta.6` | 2026-12-30 15:32 | `ca41f6e` | Pre-release | 使用者慣用詞與手動詞同步支援聯想補碼 |
| **`v1.1.1`** | 2026-12-30 22:34 | `ca41f6e` | **正式版** | 由 `beta.6` 升格為 Latest 並併回 `main` |
| — | 2027-01-02 13:12 | `7019313` | `main` 維護 | 移除 `web-prototype/`、更新 `README.md` 並註記 AGY 協作 |
