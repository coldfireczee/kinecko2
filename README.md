# 🎬 StreamFinder

Jednoduchá Android aplikace pro vyhledávání a přehrávání filmů a seriálů bez zbytečných reklam.

## ✨ Funkce

- 🔍 **Vyhledávání** filmů a seriálů
- 🎬 **Dvě kategorie** - filmy a seriály
- ▶️ **Vestavěný přehrávač** (ExoPlayer/Media3) - HLS + MP4
- 🎨 **Moderní tmavý design** s Material Design
- 📱 **Čisté rozhraní** - žádné reklamy v aplikaci
- 🔄 **Pull-to-refresh** pro obnovení výsledků

## 📱 Screenshot

```
┌─────────────────────────┐
│    StreamFinder          │
│                          │
│  [Hledat film...]  [🔍] │
│                          │
│  [Filmy]  [Seriály]     │
│                          │
│  ┌────────────────────┐ │
│  │ ▶ Název filmu      │ │
│  │   2024  HD         │ │
│  └────────────────────┘ │
│  ┌────────────────────┐ │
│  │ ▶ Další film       │ │
│  │   2023             │ │
│  └────────────────────┘ │
└─────────────────────────┘
```

## 🛠 Technologie

| Knihovna | Účel |
|----------|------|
| Kotlin | Programovací jazyk |
| ExoPlayer (Media3) | Video přehrávač |
| Jsoup | HTML parser / scraping |
| OkHttp | HTTP klient |
| Coroutines | Asynchronní operace |
| Coil | Načítání obrázků |
| Material Design | UI komponenty |

## 📋 Požadavky

- Android 7.0+ (API 24)
- Internetové připojení
- Android Studio Hedgehog (2023.1.1) nebo novější

## 🚀 Instalace a build

### 1. Naklonování repozitáře

```bash
git clone https://github.com/TVAS-USERNAME/StreamFinder.git
cd StreamFinder
```

### 2. Otevření v Android Studio

1. Otevřete Android Studio
2. File → Open → vyberte složku projektu
3. Počkejte na synchronizaci Gradle

### 3. Build

```bash
# Pokud nemáte gradle wrapper, vygenerujte ho:
gradle wrapper

# Debug build
./gradlew assembleDebug

# Release build
./gradlew assembleRelease
```

> **Poznámka:** GitHub Actions používá `gradle/actions/setup-gradle` a nepotřebuje wrapper.
> Pro lokální build je potřeba vygenerovat `gradle-wrapper.jar` příkazem `gradle wrapper`.

APK soubor najdete v:
```
app/build/outputs/apk/debug/app-debug.apk
```

### 4. Instalace na zařízení

```bash
adb install app/build/outputs/apk/debug/app-debug.apk
```

## 📁 Struktura projektu

```
StreamFinder/
├── app/
│   ├── build.gradle                    # Závislosti a konfigurace
│   ├── proguard-rules.pro              # ProGuard pravidla
│   └── src/main/
│       ├── AndroidManifest.xml         # Manifest aplikace
│       ├── java/com/streamfinder/app/
│       │   ├── MainActivity.kt         # Hlavní obrazovka (vyhledávání)
│       │   ├── PlayerActivity.kt       # Video přehrávač
│       │   ├── adapter/
│       │   │   └── VideoAdapter.kt     # RecyclerView adapter
│       │   ├── model/
│       │   │   └── VideoItem.kt        # Datový model
│       │   └── scraper/
│       │       └── BombujScraper.kt    # Scraping logika
│       └── res/
│           ├── layout/                 # XML layouty
│           ├── drawable/               # Drawable resources
│           ├── values/                 # Strings, colors, themes
│           ├── values-night/           # Night mode
│           ├── mipmap-*/               # Launcher ikony
│           └── xml/                    # Network security config
├── .github/workflows/                  # CI/CD
├── gradle/wrapper/                     # Gradle wrapper
├── build.gradle                        # Root build
├── settings.gradle                     # Projekt settings
├── gradle.properties                   # Gradle properties
├── gradlew / gradlew.bat              # Gradle wrapper scripts
├── README.md
└── LICENSE
```

## 📤 Push na GitHub

```bash
# Inicializace git repozitáře
git init
git add .
git commit -m "Initial commit: StreamFinder Android app"

# Přidání remote repozitáře
git remote add origin https://github.com/VASE-USERNAME/StreamFinder.git
git branch -M main
git push -u origin main
```

## ⚙️ Konfigurace

Pokud potřebujete změnit cílovou stránku, upravte `BASE_URL` v souboru:
```
app/src/main/java/com/streamfinder/app/scraper/BombujScraper.kt
```

Selektory pro parsování HTML je také možné upravit v metodách `parseSearchResults()` a `resolveEmbeddedVideo()`.

## 🔄 CI/CD

Projekt obsahuje GitHub Actions workflow, který automaticky:
- Sestaví APK při každém push do `main`
- Nahraje APK jako artifact

## ⚠️ Disclaimer

Tato aplikace je určena pouze pro osobní a vzdělávací použití. Uživatel je zodpovědný za dodržování lokálních zákonů a předpisů týkajících se sledování online obsahu. Vývojář nenese odpovědnost za způsob použití této aplikace.

## 📄 License

MIT License - viz [LICENSE](LICENSE)
