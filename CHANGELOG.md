# Changelog / 版本更新紀錄

All notable changes to **GraffitiMix IME** are documented in this file.
本文件記錄 **GraffitiMix IME（塗鴉蝦音手寫輸入法）** 的主要版本演進與更新內容。

---

## [v1.1.1] - 2026-12-30

### Highlights / 主要更新
- **Boshiamy phrase-guided completion / 嘸蝦米詞組引導補全**
  - Include user-learned and manually added phrases in phrase-guided completion.
  - 將使用者自訂詞與手動加詞納入詞組引導補全。
- **Strict lexicon-only continuous mode / 嚴格純詞庫連打模式**
  - Added strict lexicon-only continuous Boshiamy mode (`v1.1.1-beta.5`).
  - 新增嚴格純詞庫嘸蝦米連打模式。
- **Candidate ranking & layout / 候選字排序與版面精修**
  - Tiered Boshiamy coverage sorting, overlap fixes, repeated particle penalty, and compact IME layout (`v1.1.1-beta.3`, `v1.1.1-beta.4`).
  - 嘸蝦米覆蓋率分級排序、重疊修正、重複虛詞懲罰與緊湊 IME 版面。
  - Two-row candidate strip, candidate kind indicators, and `ldChain` learning (`v1.1.1-beta.1`).
  - 兩列候選字列、候選字類型標示與 `ldChain` 學習。
  - Fixed-height composing row, removed `HorizontalScrollView` clipping, and added descender padding (`v1.1.1-beta.2`, `v1.1.1-beta.4`).
  - 固定組字列高度、移除 `HorizontalScrollView` 裁切、補上組字列下緣 padding。
- **Handwriting recognition / 手寫辨識微調**
  - Short-left-leg `H`, `V`/`U` tail separation, and `Y`/`V` recognition fixes (`v1.1.1-beta.1`, `v1.1.1-beta.4`).
  - 調整短左腳 `H`、`V`/`U` 尾端分離與 `Y`/`V` 辨識修正。

### Post-release cleanup / 釋出後整理
- Removed unused `web-prototype` directory and updated README for `v1.1.1`.
- 移除未使用的 `web-prototype`，並更新 `v1.1.1` 說明文件。
- Added Google Antigravity (AGY) vibe coding collaboration note in README.
- 於 README 補上 Google Antigravity (AGY) 協作開發說明。

---

## [v1.1.0-beta.2] - 2026-12-28
- Improved tablet stylus recognition: stroke smoothing, pointer lock, and `H`/`I`, `C`/`G`, `SPACE` guards.
- 平板觸控筆辨識優化：筆畫平滑化、指標鎖定，以及 `H`/`I`、`C`/`G` 與 `SPACE` 防誤觸機制。

## [v1.1.0-beta.1] - 2026-12-27
- Replaced Bopomofo handwriting with the **Daqian 41-key Bopomofo keyboard** (`BopomofoKeyboardView`).
- 將注音手寫改為 **大千 41 鍵注音鍵盤**（`BopomofoKeyboardView`）。
- Tightened Boshiamy 1-code phrase filter.
- 收緊嘸蝦米 1 碼詞過濾條件。
- Updated header with version display and hid legacy Bopomofo handwriting settings & guide tabs.
- 更新標題版本顯示，並隱藏舊的注音手寫設定與說明分頁。

---

## [v1.0.3] - 2026-12-27
- Added Bopomofo auto-learning and manual add-word mode.
- 新增注音自動學習與手動加詞模式。
- Aligned vector bottom bar and suppressed Boshiamy numeral noise.
- 對齊向量圖示底欄，並抑制嘸蝦米數字雜訊。

## [v1.0.2] - 2026-12-26
- Added backspace selection, `V`/`Q` recognition fixes, icon bottom bar, Boshiamy noise filter, user phrase export, and stable APK signing.
- 新增退格選取、`V`/`Q` 辨識修正、圖示化底欄、嘸蝦米雜訊過濾、自訂詞匯出與穩定 APK 簽章。
- Added GitHub Actions workflow to build and release Android APK.
- 新增 GitHub Actions 自動建置與釋出 Android APK 工作流程。

## [v1.0.1] - 2026-12-26
- Improved `B`/`D` & `O`/`P` recognition.
- 強化 `B`/`D` 與 `O`/`P` 辨識。
- Added Pinyin mode, continuous Boshiamy, full-width punctuation, mode ordering, and window insets fixes.
- 新增漢語拼音模式、嘸蝦米連打、全形標點、模式順序與視窗邊距（insets）修正。

## [v1.0.0] - 2026-12-26
- Initial release of GraffitiMix IME (Android native IME + Web prototype).
- GraffitiMix IME 初始版本釋出（Android 原生輸入法 + Web 原型）。
