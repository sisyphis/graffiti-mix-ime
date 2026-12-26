# GraffitiMix IME（塗鴉蝦音手寫輸入法）

結合 **Palm OS Graffiti 1**、**嘸蝦米（`.cin` 匯入）**、**混合式注音手寫（自然多筆＋類 Graffiti 單筆連寫）** 與 **分類符號表鍵盤** 的手機輸入法。專案包含 **Android 原生輸入法（Kotlin `InputMethodService`）** 與 **網頁版互動測試原型**，兩端共用同一套筆畫模板與字詞庫。

## 核心功能

1. **Palm OS Graffiti 1 英文、數字與符號手寫**
   - 全寬單區手寫板，透過模式鍵切換英文（`A-Z`）與數字（`0-9`）。
   - 支援經典 Graffiti 1 控制手勢：`→` 空白、`←` 退格、`↙` 換行、`↑` Shift / Caps Lock、輕點 `.` 單次符號切換。
2. **嘸蝦米（Boshiamy）中文輸入**
   - 以 Graffiti 1 手寫輸入英文字根（`a-z`），即時查詢並選字。
   - 支援標準 OpenVanilla / XCIN / gcin `.cin` 表格匯入（Android 端建立 SQLite B-Tree 索引，並支援經典 `v` 選第二字）。
3. **混合式注音手寫（類 Graffiti）**
   - 完整支援 37 個注音符號（`ㄅ`～`ㄦ`）與聲調（`ˉ ˊ ˇ ˋ ˙`）。
   - 同時支援**自然多筆畫書寫**（可調停頓時間，預設 `380ms`）與**類 Graffiti 一筆連寫**。
   - 結合國語注音合法音節上下文加權與 Top-3 筆畫快換晶片。
4. **分類符號表鍵盤**
   - 內建常用標點、半形、括號、數學單位、圖示箭頭、Emoji 與「最近使用」分頁。
   - 支援單次輸入自動返回或鎖定連輸模式。

## 專案結構

```text
graffiti-ime/
├── shared-data/      # 共用筆畫模板、注音字詞庫建置腳本、範例 .cin、符號表
├── web-prototype/    # 網頁版互動測試原型（HTML5 Canvas + ES6 辨識引擎 + Node 測試）
└── android-ime/      # Android 原生輸入法（Kotlin InputMethodService + JUnit 測試）
```

## 測試與建置

### 網頁版互動原型
```bash
# 執行辨識引擎自動化測試
node --test web-prototype/tests/recognizer.test.mjs

# 啟動本機預覽伺服器
python3 -m http.server 8765 --directory web-prototype
```

### Android 原生輸入法
```bash
cd android-ime

# 執行 JVM 單元測試
gradle testDebugUnitTest

# 編譯 Debug APK（輸出於 app/build/outputs/apk/debug/app-debug.apk）
gradle assembleDebug
```

## 著作權與開源致謝

- **嘸蝦米字根表聲明**：官方完整嘸蝦米字根表受行易有限公司著作權保護，本專案**不包含**任何未授權之官方字根表。專案僅內建極簡測試範例表 `shared-data/boshiamy_demo.cin`，使用者可透過 App 設定頁或網頁版自行匯入合法持有之 `liu.cin` / `boshiamy.cin`。
- **注音字詞庫致謝**：`shared-data/bopomofo_dict.json` 由開源專案 [OpenVanilla McBopomofo](https://github.com/openvanilla/McBopomofo)（MIT License）之字詞頻率資料建置而成。

## 授權條款

本專案採用 [MIT License](LICENSE) 開源授權。
