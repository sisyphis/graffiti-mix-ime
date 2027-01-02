# GraffitiMix IME

**[繁體中文](README.md) | English** | **[Changelog](CHANGELOG.md)**

> Latest stable release: **`v1.1.1`** ([GitHub Releases](https://github.com/sisyphis/graffiti-mix-ime/releases))  
> Built collaboratively by the developer and **Google Antigravity (AGY)** via vibe coding.

A native Android Input Method (`InputMethodService` in Kotlin) combining **Palm OS Graffiti 1 handwriting**, **Boshiamy (`.cin` import)**, **Daqian 41-key Bopomofo keyboard**, **Hanyu Pinyin**, and a **categorized symbol keyboard**.

## Core Features

1. **Palm OS Graffiti 1 Handwriting (Letters, Digits & Gestures)**
   - Full-width single-area writing pad with mode switching between letters (`A-Z`) and digits (`0-9`).
   - Classic Graffiti 1 gestures: `→` Space, `←` Backspace, `↙` Enter, `↑` Shift / Caps Lock, and tap `.` for single-shot punctuation/symbol toggle.
   - Optimized for tablets and styluses with stroke smoothing, pointer lock, and disambiguation fixes for commonly confused letters (`B`/`D`, `O`/`P`, `V`/`Q`, `H`/`I`, `C`/`G`, `Y`/`V`).
2. **Boshiamy (嘸蝦米) Chinese Input**
   - Write English radicals (`a-z`) using Graffiti 1 for real-time lookup and candidate selection.
   - Imports standard OpenVanilla / XCIN / gcin `.cin` tables into an indexed SQLite database (with classic `v` key for selecting the 2nd candidate).
   - Supports **continuous typing & strict lexicon-only mode**, tiered coverage sorting, phrase-guided completion, and a two-row candidate strip.
   - Supports **user phrase learning, manual add-word, and export**, integrated directly into phrase-guided completion.
3. **Daqian 41-Key Bopomofo Keyboard**
   - Built-in standard Daqian 41-key Bopomofo keyboard (`BopomofoKeyboardView`) with dictionary lookup and auto-learning.
4. **Hanyu Pinyin**
   - Write English letters with Graffiti 1 with automatic syllable segmentation, sharing the `bopomofo_dict.json` lexicon.
5. **Categorized Symbol Keyboard**
   - Built-in tabs for common punctuation, half-width symbols, brackets, math/units, icons/arrows, emoji, and recently used symbols.
   - Supports both single-shot auto-return and locked continuous symbol input.

## Project Structure

```text
graffiti-mix-ime/
├── shared-data/      # Shared stroke templates, Bopomofo/Pinyin dictionary scripts, sample .cin, symbol tables
└── android-ime/      # Native Android IME (Kotlin InputMethodService + JUnit tests)
```

## Testing & Building

### Android Native IME
```bash
cd android-ime

# Run JVM unit tests
gradle testDebugUnitTest

# Build Debug APK (output at app/build/outputs/apk/debug/app-debug.apk)
gradle assembleDebug
```

## Copyright & Open-Source Acknowledgments

- **Boshiamy Radical Table Notice**: The official full Boshiamy radical table is copyrighted by 行易有限公司 (Boshiamy Ltd.). This repository does **not** include any unauthorized official table. Only a minimal demo table (`shared-data/boshiamy_demo.cin`) is bundled; users may import their own legally obtained `liu.cin` / `boshiamy.cin` via the app settings.
- **Bopomofo & Pinyin Lexicon**: `shared-data/bopomofo_dict.json` (shared by both Bopomofo and Pinyin modes) is built from frequency data of the open-source [OpenVanilla McBopomofo](https://github.com/openvanilla/McBopomofo) project (MIT License).

## License

This project is licensed under the [MIT License](LICENSE).
