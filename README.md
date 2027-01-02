# GraffitiMix IME（塗鴉蝦音手寫輸入法）

**繁體中文 | [English](README.en.md)** | **[更新紀錄](CHANGELOG.md)**

> 目前正式版：**`v1.1.1`**（[GitHub Releases](https://github.com/sisyphis/graffiti-mix-ime/releases)）
> 本專案由開發者與 **Google Antigravity (AGY)** 透過 Vibe Coding 協作開發。

結合 **Palm OS Graffiti 1 手寫**、**嘸蝦米（`.cin` 匯入）**、**大千 41 鍵注音鍵盤**、**漢語拼音** 與 **分類符號表鍵盤** 的 Android 原生輸入法（Kotlin `InputMethodService`）。

## 核心功能

1. **Palm OS Graffiti 1 英文、數字與符號手寫**
   - 全寬單區手寫板，透過模式鍵切換英文（`A-Z`）與數字（`0-9`）。
   - 支援經典 Graffiti 1 控制手勢：`→` 空白、`←` 退格、`↙` 換行、`↑` Shift / Caps Lock、輕點 `.` 單次符號切換。
   - 針對平板與觸控筆最佳化（筆畫平滑化、指標鎖定與易混淆字母辨識修正）。
2. **嘸蝦米（Boshiamy）中文輸入**
   - 以 Graffiti 1 手寫輸入英文字根（`a-z`），即時查詢並選字。
   - 支援標準 OpenVanilla / XCIN / gcin `.cin` 表格匯入（SQLite B-Tree 索引，支援經典 `v` 選第二字）。
   - 支援**連打與嚴格詞庫模式**、覆蓋率分級排序、詞庫聯想補碼、兩列候選字列。
   - 支援**自訂詞／慣用詞學習與匯出**，並同步支援聯想補碼。
3. **大千 41 鍵注音鍵盤（Bopomofo）**
   - 內建標準大千 41 鍵注音鍵盤（`BopomofoKeyboardView`），搭配詞庫選字與自動學習功能。
4. **漢語拼音（Pinyin）**
   - 透過 Graffiti 1 手寫英文字母自動切分音節，共用 `bopomofo_dict.json` 詞庫進行查詢與選字。
5. **分類符號表鍵盤**
   - 內建常用標點、半形、括號、數學單位、圖示箭頭、Emoji 與「最近使用」分頁。
   - 支援單次輸入自動返回或鎖定連輸模式。

## 專案結構

```text
graffiti-mix-ime/
├── shared-data/      # 共用筆畫模板、注音與拼音共用字詞庫建置腳本、範例 .cin、符號表
└── android-ime/      # Android 原生輸入法（Kotlin InputMethodService + JUnit 測試）
```

## 測試與建置

### Android 原生輸入法
```bash
cd android-ime

# 執行 JVM 單元測試
gradle testDebugUnitTest

# 編譯 Debug APK（輸出於 app/build/outputs/apk/debug/app-debug.apk）
gradle assembleDebug
```

## 著作權與開源致謝

- **嘸蝦米字根表聲明**：官方完整嘸蝦米字根表受行易有限公司著作權保護，本專案**不包含**任何未授權之官方字根表。專案僅內建極簡測試範例表 `shared-data/boshiamy_demo.cin`，使用者可透過 App 設定頁自行匯入合法持有之 `liu.cin` / `boshiamy.cin`。
- **注音與拼音共用字詞庫致謝**：`shared-data/bopomofo_dict.json`（同時供注音與拼音模式使用）由開源專案 [OpenVanilla McBopomofo](https://github.com/openvanilla/McBopomofo)（MIT License）之字詞頻率資料建置而成。

## 授權條款

本專案採用 [MIT License](LICENSE) 開源授權。
