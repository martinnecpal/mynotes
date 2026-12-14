# CLAUDE.md – Pero Poznámky

Android aplikácia na ručne písané poznámky so stylusom (S Pen).
Cieľové zariadenie: **Samsung Galaxy Tab S11 Ultra** (Android 16, 14,6", S Pen bez Bluetooth).
Používateľ komunikuje po slovensky; UI texty, komentáre v kóde a commit správy píš po slovensky.

## Stav a funkcie (verzia 0.2)

- Zoznam poznámok vľavo (skrývateľný ☰), dole náhľad celej poznámky (minimapa) s obdĺžnikom
  viditeľnej časti; ťuknutie/ťahanie v náhľade presunie plátno.
- Pero (hrúbka podľa tlaku), zvýrazňovač, guma (celé ťahy; aj tlačidlom na S Pen alebo gumovým koncom).
- Pero kreslí, prst posúva (1) a zväčšuje (2); počas písania perom sa dotyky dlane ignorujú.
  Voliteľne „kresliť aj prstom“.
- Späť/znova (jedno potiahnutie gumou = jeden krok), papier čistý/linajky/štvorčeky.
- „Zobraziť celý obsah“ (fit) a „100 %“, s animáciou.
- Automatické ukladanie, export do PDF (skutočná veľkosť, delenie na strany A4) a PNG.

## Štruktúra

```
app/src/main/java/sk/peropoznamky/
  model/            čistý Kotlin bez Androidu (testovateľný na JVM)
    StrokeData.kt     ťah: body s krokom 6 (x, y, čas ms, tlak, náklon, orientácia), bounds, hit-test gumy
    Note.kt           Note, NoteMeta, snapshot()
    NoteEditor.kt     všetky zmeny poznámky + späť/znova (Add / Remove s indexmi)
    NoteSerializer.kt binárny formát .ppn (MAGIC "PPN1", VERSION 1)
    NoteRepository.kt súbory filesDir/notes/<uuid>.ppn, atomický zápis cez .tmp + rename
  InkBridge.kt      StrokeData <-> androidx.ink Stroke (medzipamäť v StrokeData.renderCache)
  NoteCanvasView.kt plátno: spodná vrstva (papier + hotové ťahy) + InProgressStrokesView; dotyky, zoom, guma
  MiniMapView.kt    náhľad poznámky (bitmapová medzipamäť, obnovuje sa pri zmene revision)
  PaperPainter.kt   kreslenie papiera a ťahov (obrazovka, náhľad aj export)
  Exporter.kt       PDF a PNG
  NotesViewModel.kt stav, otváranie/vytváranie/mazanie, odložené ukladanie (800 ms, snapshot na hlavnom vlákne)
  ui/App.kt         Compose UI (zoznam, lišty, dialógy); plátno a náhľad cez AndroidView
  ui/Icons.kt       vlastná ikona gumy
app/src/test/...    JVM unit testy modelu
```

Zásady:
- Model nesmie importovať `android.*` ani `androidx.ink` – kvôli testom na JVM.
- Všetky zmeny poznámky idú cez `NoteEditor`; UI prekresľuje podľa `NotesViewModel.revision`.
- Súradnice ťahov sú „svetové“ (px pri 100 %); `NoteCanvasView.viewMatrix` = svet → obrazovka.
- Formát `.ppn` je u používateľa v tablete: pri zmene zvýš `VERSION` a zachovaj čítanie starších verzií.

## Verzie a knižnice

- AGP 8.13.2, Gradle 8.14.3 (wrapper), Kotlin 2.2.21, compileSdk/targetSdk 36, minSdk 29, JVM target 17
- Jetpack Ink 1.0.0, Compose BOM 2025.12.00, activity-compose 1.11.0, lifecycle 2.9.4, core-ktx 1.17.0
- Novšie verzie androidx (core 1.19, activity 1.13 …) môžu vyžadovať compileSdk 37 – pred zvýšením over.

Úskalia Ink 1.0:
- `StrokeInputBatch.getToolType()`, `getStrokeUnitLengthCm()` volaj ako metódy (property syntax nefunguje).
- `setNoiseSeed` je experimentálne (opt-in); naše štetce šum nepoužívajú, ukladá sa 0.
- `CanvasStrokeRenderer.draw(canvas, stroke, matrix)` transformáciu na plátno **neaplikuje** – najprv `canvas.concat(matrix)`.
- Natívne knižnice Ink sa nedajú načítať v JVM testoch (ani Robolectric) – testuj model, nie Ink.

## Zostavenie v cloudovom prostredí Claude Code

Android SDK nie je predinštalované; kontajner je dočasný, po novej relácii treba znova:

```bash
# vyžaduje povolený host dl.google.com v sieťových nastaveniach prostredia
mkdir -p /opt/android-sdk/cmdline-tools && cd /tmp
curl -sSo clt.zip https://dl.google.com/android/repository/commandlinetools-linux-17093898_latest.zip
unzip -qo clt.zip -d /opt/android-sdk/cmdline-tools && mv /opt/android-sdk/cmdline-tools/cmdline-tools /opt/android-sdk/cmdline-tools/latest
/opt/android-sdk/cmdline-tools/latest/bin/android --sdk=/opt/android-sdk sdk install platforms/android-36 build-tools/36.0.0 platform-tools
echo "sdk.dir=/opt/android-sdk" > local.properties
export ANDROID_HOME=/opt/android-sdk
./gradlew --no-daemon --max-workers=2 testDebugUnitTest assembleRelease
```

- `--max-workers=2`: proxy pri veľa paralelných sťahovaniach z Maven Central vracia 429; pri chybe 429 počkaj a zopakuj.
- Emulátor nejde (chýba KVM). Aplikáciu reálne testuje používateľ na tablete – po zmenách mu povedz,
  čo konkrétne má vyskúšať, a nepíš, že je overená na zariadení, keď nie je.
- Lokálne bez `keystore.properties` sa release podpíše debug kľúčom – **takéto APK používateľovi nedávaj**
  (nedá sa nainštalovať cez existujúcu aplikáciu).

## Vydanie novej verzie

1. Zvýš `versionCode` a `versionName` v `app/build.gradle.kts`.
2. Spusti testy a zostavenie lokálne, commit, `git push origin main`.
3. GitHub Actions (`.github/workflows/build.yml`) spustí testy, zostaví release APK podpísané kľúčom zo
   Secrets `KEYSTORE_BASE64` + `KEYSTORE_PASSWORD`, overí otlačok certifikátu a zverejní ho v Releases.
4. Používateľ inštaluje z: https://github.com/martinnecpal/mynotes/releases/latest/download/PeroPoznamky.apk

Stav behu sa dá zistiť cez REST (Actions API je cez proxy zablokované):
`gh api repos/martinnecpal/mynotes/commits/<sha>/check-runs --jq '.check_runs[] | {status, conclusion}'`

**Podpisový kľúč sa nesmie zmeniť.** Otlačok SHA-256 certifikátu:
`c0767ff2af148955a69653f804ea57f2298184e9440a0b7e2fedd113d80502fe`.
Iný kľúč = aktualizácia sa nenainštaluje a odinštalovanie zmaže poznámky. Kľúč nikdy necommituj
(repozitár je verejný); je len v GitHub Secrets a v súkromnej zálohe používateľa.

## Možné ďalšie kroky (navrhnuté, nerobené)

- Náhľad (miniatúra) pri každej poznámke v zozname.
- Prevod rukopisu na text (ML Kit Digital Ink, offline, podporuje slovenčinu).
- Viac strán v poznámke, vyhľadávanie, záloha/synchronizácia.
