# CLAUDE.md – Inkuna

Do verzie 0.11.1 sa aplikácia volala Pero Poznámky. ID balíka `sk.peropoznamky`, názov `PeroPoznamky.apk` a repozitár `mynotes`
ostávajú, inak by sa nainštalované aplikácie neaktualizovali.

Android aplikácia na ručne písané poznámky so stylusom (S Pen).
Cieľové zariadenie: **Samsung Galaxy Tab S11 Ultra** (Android 16, 14,6", S Pen bez Bluetooth).
Používa sa aj na telefóne s perom (pozri úskalia Ink).
Používateľ komunikuje po slovensky; komentáre v kóde, commit správy a PR píš po slovensky.
Predvolený jazyk aplikácie je angličtina, slovenčina je druhý jazyk. Dokumenty pre testerov (README, šablóny issue,
texty vydaní) sú po anglicky.

## Stav a funkcie (verzia 0.12)

- Zoznam poznámok vľavo (skrývateľný ☰), dole náhľad celej poznámky (minimapa) s obdĺžnikom
  viditeľnej časti; ťuknutie/ťahanie v náhľade presunie plátno.
- Pero (hrúbka podľa tlaku), zvýrazňovač, guma (celé ťahy; aj tlačidlom na S Pen alebo gumovým koncom).
- Pero kreslí, prst posúva (1) a zväčšuje (2); počas písania perom sa dotyky dlane ignorujú.
  Voliteľne „kresliť aj prstom“.
- Späť/znova (jedno potiahnutie gumou = jeden krok), papier čistý/linajky/štvorčeky.
- „Zobraziť celý obsah“ (fit) a „100 %“, s animáciou.
- Veľkosť strany (A5, A4, A3, Letter, vlastná v mm, na výšku/šírku) alebo „Bez strán“ (nekonečné plátno,
  tak sa otvárajú poznámky zo starších verzií). Strany sú pod sebou; ponuka „Strana x / n“ pridá, vloží, zmaže stranu.
  Naposledy zvolená veľkosť je predvolená pre nové poznámky.
- Projekty: ponuka nad zoznamom poznámok (otvoriť, vytvoriť, zmazať, poznámky idú do koša); presun poznámky v ponuke ⋮.
- Import PDF (ponuka ⋮) s výberom strán: vznikne nová poznámka so stranami PDF na pozadí (podrobnosti nižšie).
- Automatické ukladanie, export do PDF (pri stranách 1 strana = 1 strana PDF v zvolenej veľkosti; bez strán skutočná
  veľkosť delená na A4) a PNG.
- Synchronizácia medzi zariadeniami cez Dropbox (podrobnosti nižšie).
- Nečitateľná poznámka ostáva v zozname (`NoteMeta.unreadable`); po ťuknutí sa ukáže dôvod a obnova z Dropboxu
  (`SyncEngine.restore`: miestny súbor nahradí, len ak sa vzdialený dá prečítať).
- Kôš (ponuka ⋮): zmazané poznámky 30 dní, aj zo zmazaného projektu a zmazané synchronizáciou. Je v každom zariadení zvlášť
  (`noBackupFilesDir/trash`), nesynchronizuje sa; obnovená poznámka sa nahrá ako nová. Presun do projektu sa do koša nepočíta.
- Export a import všetkých poznámok (ponuka ⋮): ZIP so súbormi `[projekt/]<id>.ppn`, po zápise sa skontroluje prečítaním.
  Import nič neprepisuje: rovnakú poznámku vynechá, inú verziu pridá ako kópiu. Kôš v zálohe nie je.
- „Zavrieť aplikáciu“ v ponuke ⋮: najprv uloží, potom zavrie a odstráni z nedávnych aplikácií.
- Pri otvorení ponúkne novšiu verziu z GitHubu a nainštaluje ju (podrobnosti nižšie).

## Štruktúra

```
app/src/main/java/sk/peropoznamky/
  Texts.kt          texty k chybám (Problem), dátum a čas podľa jazyka
  model/            čistý Kotlin bez Androidu (testovateľný na JVM)
    Problem.kt        dôvody chýb pre používateľa (ProblemException), bez textov
    StrokeData.kt     ťah: body s krokom 6 (x, y, čas ms, tlak, náklon, orientácia), bounds, hit-test gumy
    Note.kt           Note, NoteMeta, snapshot(), geometria strán (pageBox, pageAt, pageOf)
    Page.kt           PageFormat (mm, predvoľby, INFINITE)
    NoteEditor.kt     všetky zmeny poznámky + späť/znova (Add / Remove s indexmi)
    NoteSerializer.kt binárny formát .ppn (MAGIC "PPN1", VERSION 3; v1 = bez strán, v3 = s PDF)
    NotePdf.kt        importované PDF v poznámke
    PageRanges.kt     výber strán „1-3, 5“
    Backup.kt         export a import všetkých poznámok (ZIP)
    Trash.kt          kôš zmazaných poznámok
    Project.kt        názov projektu a kľúč poznámky („id“ alebo „projekt/id“)
    NoteRepository.kt súbory filesDir/notes/[projekt/]<uuid>.ppn, atomický zápis cez .tmp + rename
  InkBridge.kt      StrokeData <-> androidx.ink Stroke (medzipamäť v StrokeData.renderCache)
  NoteCanvasView.kt plátno: spodná vrstva (papier + hotové ťahy) + InProgressStrokesView; dotyky, zoom, guma
  MiniMapView.kt    náhľad poznámky (bitmapová medzipamäť, obnovuje sa pri zmene revision)
  PaperPainter.kt   kreslenie papiera a ťahov (obrazovka, náhľad aj export)
  Exporter.kt       PDF a PNG
  PdfDoc.kt         otvorené PDF (PdfRenderer pod zámkom)
  PdfBackground.kt  strany PDF na pozadí: PdfSource (kreslenie vo vedľajšom vlákne), plátno, náhľad, export
  PdfImport.kt      načítanie PDF vybratého na import
  NotesViewModel.kt stav, otváranie/vytváranie/mazanie, odložené ukladanie (800 ms, snapshot na hlavnom vlákne)
  sync/             synchronizácia s Dropboxom
    SyncEngine.kt     porovnanie miestne / vzdialené / posledná zhoda; konflikty (čistý Kotlin, testy na JVM)
    SyncState.kt      stav poslednej zhody (noBackupFilesDir)
    DropboxClient.kt  Dropbox HTTP API + OAuth PKCE, bez SDK (testy proti miestnemu serveru)
    ContentHash.kt    odtlačok obsahu súboru podľa Dropboxu (content_hash)
    SyncJobService.kt synchronizácia na pozadí (JobScheduler)
    SyncManager.kt    účet, spúšťanie (po uložení, longpoll v popredí, JobScheduler na pozadí), stav pre UI
  update/           aktualizácia aplikácie z GitHub Releases
    ReleaseClient.kt  posledné vydanie a stiahnutie APK (čistý Kotlin, testy proti miestnemu serveru)
    UpdateSchedule.kt kedy kontrolovať a ponúknuť (čistý Kotlin)
    UpdateManager.kt  stav pre UI, inštalácia cez PackageInstaller, UpdateReceiver
  ui/UpdateUi.kt    okná aktualizácie
  ui/SyncUi.kt      riadok stavu v zozname, dialógy pripojenia
  ui/App.kt         Compose UI (zoznam, lišty, dialógy); plátno a náhľad cez AndroidView
  ui/PageDialogs.kt dialóg veľkosti strany
  ui/ProjectUi.kt   ponuka projektov, nový projekt, presun poznámky
  ui/PdfImportDialog.kt výber strán pri importe
  ui/TrashDialog.kt kôš
  ui/BackupDialog.kt priebeh a výsledok zálohy
  ui/UnreadableDialog.kt nečitateľná poznámka a jej obnova
  ui/Icons.kt       vlastná ikona gumy
app/src/main/res/values/strings.xml, values-sk/strings.xml   texty po anglicky a po slovensky
app/src/test/...    JVM unit testy modelu
```

Zásady:
- Model nesmie importovať `android.*` ani `androidx.ink` – kvôli testom na JVM.
- Prepínač jazyka v aplikácii nie je: riadi sa systémom, od Androidu 13 sa dá zmeniť v nastaveniach systému pre aplikáciu
  (`res/xml/locales_config.xml`). Nový jazyk doplň aj tam.
- Texty pre používateľa patria do `strings.xml`, vždy do oboch jazykov, nie do kódu. Model a `PdfImport` hlásia chybu cez
  `ProblemException`, text doplní `userText`. Hlášky do logu ostávajú v kóde po slovensky.
- Prípony kópií (`COPY_SUFFIX`) sa neprekladajú: sú súčasťou názvu poznámky, ktorý má byť na všetkých zariadeniach rovnaký.
- Všetky zmeny poznámky idú cez `NoteEditor`; UI prekresľuje podľa `NotesViewModel.revision`.
- Súradnice ťahov sú „svetové“ (px pri 100 %); `NoteCanvasView.viewMatrix` = svet → obrazovka.
- Strany: `Note.pxPerMm` (densityDpi / 25,4 pri prvom zvolení strany) prevádza mm na svetové px; strana i je na
  y = i · (výška + 8 mm). Ťah patrí strane podľa stredu ohraničenia; zmazanie/vloženie strany posúva ťahy
  (nové objekty StrokeData) a je jeden krok späť.
- `NoteSerializer.read` smie pri poškodenom súbore skončiť iba ako `IOException`: pamäť vyhradzuj podľa skutočných dát, nie podľa
  čísla v súbore, a nové polia over (`CorruptFileTest`).
- Formát `.ppn` je u používateľa v tablete: pri zmene zvýš `VERSION` a zachovaj čítanie starších verzií.

## Import PDF

- Celé pôvodné PDF (aj nevybraté strany, najviac 32 MB) je uložené v `.ppn`; `Note.pdfPages` hovorí, ktorá strana PDF
  patrí ku ktorej strane poznámky. Pri každej zmene sa preto nahráva celý súbor.
- Verzia 3 formátu sa zapisuje iba pri poznámke s PDF; ostatné ostávajú vo verzii 2, aby ich otvorila aj aplikácia 0.5.
- Veľkosť strany poznámky s PDF sa nedá meniť (ťahy by sa rozišli s textom).
- Na plátne sa kreslí základ (1024 px na stranu) a po zastavení ostrý výrez v rozlíšení obrazovky.
  Pri exporte do PDF sú strany PDF obrázky (220 dpi, pri veľa stranách menej kvôli pamäti).

## Synchronizácia s Dropboxom

- Zapnutá, len keď je `BuildConfig.DROPBOX_APP_KEY` neprázdny: lokálne z `local.properties` (`dropbox.appKey=…`),
  v CI zo Secret `DROPBOX_APP_KEY` (bez neho zostavenie zlyhá).
- Každý používateľ pripája vlastný účet; v APK je spoločný iba kľúč aplikácie. Dropbox aplikácia sa volá Inkuna a je v stave
  *Development*: najviac 500 účtov, po 50 pripojených sú dva týždne na získanie *Production*. Po schválení sa názov nedá zmeniť.
- Priečinok aplikácie sa volá `Inkuna`; pri účtoch pripojených pred premenovaním má zrejme ostať pôvodný názov
  (podľa fóra Dropboxu, neoverené).
- Dropbox aplikácia typu *App folder*, oprávnenia `files.metadata.read`, `files.content.read`, `files.content.write`.
  Ostrá verzia ukladá do koreňa priečinka aplikácie, DEBUG do `/debug` (`BuildConfig.DROPBOX_FOLDER`).
- Projekt = priečinok v tablete aj v Dropboxe; v `.ppn` zapísaný nie je. Synchronizácia pracuje s kľúčom
  „projekt/id“, presun poznámky je teda zmazanie a nová poznámka. Priečinok sa maže, až keď je prázdny.
  Názov `debug` je vyhradený (testovacie poznámky DEBUG verzie v koreni).
- Aplikácie 0.7 a staršie podpriečinky nevidia, poznámky v projektoch im zmiznú.
- „Odpojiť“ zmaže prístup, e-mail, číslo účtu aj stav poslednej zhody; po novom pripojení sa porovná všetko odznova. Po vypršaní
  prístupu (`forget`) účet ostáva, aby synchronizácia pokračovala.
- Zmena má prednosť pred zmazaním; pri zmene na oboch stranách ostane miestna verzia a druhá sa uloží ako kópia.
- Nedotknutá poznámka (`Note.untouched`) sa nenahráva, kým v Dropboxe ostáva iná; prázdny Dropbox sa berie ako stratený
  priečinok a poznámky sa nahrajú znova.
- Šetrenie API: po uložení iba `pushEdits` (nahratie bez zoznamu, najviac raz za 60 s, pri odchode hneď); zoznam súborov
  len pri spustení, keď longpoll (5 min) ohlási zmenu, pri konflikte / novej / zmazanej poznámke a raz za hodinu.
- Miesto v Dropboxe (`SpaceUsage`, celý účet) sa zisťuje po synchronizácii najviac raz za 10 min a pri otvorení okna Dropbox.
- Zápisy súborov poznámok idú pod `NoteRepository.lock`; synchronizácia mení súbory iba cez `LocalGate`
  (otvorenú rozpísanú poznámku `NotesViewModel` odmietne vymeniť).

## Aktualizácia aplikácie

- Iba v ostrej verzii (`UpdateManager.available`). Kontrola pri otvorení najviac raz za 6 h, „Neskôr“ odloží tú istú
  verziu o 24 h; „Skontrolovať aktualizáciu“ v ponuke ⋮ kontroluje vždy.
- Verzia sa berie zo značky vydania `v<verzia>-build<n>`, `versionCode` = 100 + n. Tvar značky, názov
  `PeroPoznamky.apk` ani číslo 100 v `build.yml` nemeň, staršie aplikácie by aktualizáciu nenašli.
- Pred inštaláciou sa uložia poznámky; ak sa to nepodarí, inštalácia sa nespustí.

## Súkromie

- `PRIVACY.md` (po anglicky) a `SUKROMIE.md` (po slovensky) sú vyhlásenie pre používateľov. Uprav oba v tom istom PR,
  keď sa zmení, čo aplikácia ukladá, kam sa pripája, aké má oprávnenia alebo čo ostane po odpojení a zmazaní.

## Verzie a knižnice

- AGP 8.13.2, Gradle 8.14.3 (wrapper), Kotlin 2.2.21, compileSdk/targetSdk 36, minSdk 29, JVM target 17
- Jetpack Ink 1.0.0, Compose BOM 2025.12.00, activity-compose 1.11.0, lifecycle 2.9.4, core-ktx 1.17.0
- Novšie verzie androidx (core 1.19, activity 1.13 …) môžu vyžadovať compileSdk 37 – pred zvýšením over.

Úskalia Ink 1.0:
- `StrokeInputBatch.getToolType()`, `getStrokeUnitLengthCm()` volaj ako metódy (property syntax nefunguje).
- `setNoiseSeed` je experimentálne (opt-in); naše štetce šum nepoužívajú, ukladá sa 0.
- `CanvasStrokeRenderer.draw(canvas, stroke, matrix)` transformáciu na plátno **neaplikuje** – najprv `canvas.concat(matrix)`.
- Na telefónoch (najmenšia šírka < 600 dp) sa hotové ťahy kreslia cez `Path` namiesto `Mesh`
  (`PaperPainter.forcePathRendering`), lebo Mesh tam zrejme spôsoboval zvislé ostne (#15). Na tablete ostáva rýchlejší Mesh.
  Rozpísaný ťah kreslí Ink sám, tam sa to prepnúť nedá.
- Natívne knižnice Ink sa nedajú načítať v JVM testoch (ani Robolectric) – testuj model, nie Ink.

## Zostavenie v cloudovom prostredí Claude Code

Cloudové prostredie **mynotes** má setup skript, ktorý pri štarte relácie nainštaluje Android SDK do
`/opt/android-sdk` a zapíše `local.properties`; `ANDROID_HOME` je nastavené. Ak SDK chýba
(iné prostredie), ručne:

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

## Pracovný postup (GitHub)

- Každá požiadavka = **issue** (šablóny Chyba / Nápad v `.github/ISSUE_TEMPLATE`). Používateľ tam dáva
  popis a screenshoty z tabletu; pri práci si issue prečítaj (`gh api repos/martinnecpal/mynotes/issues/<n>`).
- Zmeny rob na **vetve** (`claude/<tema>`), nie priamo na `main`. Otvor **PR** cez REST
  (`gh api repos/martinnecpal/mynotes/pulls -f title=… -f head=… -f base=main -f body=…`, GraphQL je zablokované),
  vyplň šablónu PR a do tela daj `Closes #<n>`.
- Actions pre PR zostavia podpísané **testovacie APK** (predbežné vydanie `pr-<n>`) a do PR dajú komentár
  s odkazom. Používateľ ho vyskúša na tablete a pripomienky píše ako komentáre do PR.
  Komentáre čítaj: `gh api repos/martinnecpal/mynotes/issues/<n>/comments`.
- Po schválení používateľ (alebo ty na jeho pokyn) PR zlúči (squash) → build z `main` = vydanie `latest`;
  testovacie vydanie sa po zatvorení PR zmaže samo.
- `versionCode` dosadzuje CI (100 + číslo behu), ručne meň iba `versionName` (pri nových funkciách).

## Lokálny vývoj s tabletom (Ubuntu + Claude Code v termináli)

Používateľ má počítač s Ubuntu; tablet je pripojený cez adb (Bezdrôtové ladenie).
Toto je najrýchlejší cyklus – Claude vidí obrazovku tabletu aj logy.

- **Dve aplikácie v tablete:**
  - `sk.peropoznamky` – ostrá, používateľove skutočné poznámky, podpísaná release kľúčom (z CI).
  - `sk.peropoznamky.debug` – „Inkuna DEBUG“ (červenkastá ikona), lokálny debug kľúč, testovacie dáta.
- Pomocný skript `scripts/tablet.sh`:
  - `run` – zostaví, nainštaluje a spustí DEBUG verziu
  - `shot [súbor]` – screenshot tabletu (predvolene `build/tablet.png`), potom ho prečítaj nástrojom Read
  - `log` / `crash` – log bežiacej DEBUG aplikácie / posledné pády
  - `pr <číslo>` – nainštaluje podpísané testovacie APK z PR do ostrej aplikácie
- **Nikdy** neodinštaluj `sk.peropoznamky` a neinštaluj doň lokálne zostavené APK (iný podpis → nutnosť
  odinštalovať → strata poznámok). DEBUG verziu môžeš mazať a preinštalovať voľne
  (`adb uninstall sk.peropoznamky.debug`, `adb shell pm clear sk.peropoznamky.debug`).
- Postup pri zmene UI: `scripts/tablet.sh run` → `scripts/tablet.sh shot` → pozri obrázok → uprav.
  Písanie perom (tlak, oneskorenie) cez adb nasimulovať nejde – to musí vyskúšať používateľ.
- Lokálne treba JDK 17+ a Android SDK (`ANDROID_HOME`, `local.properties`); ak chýba, nainštaluj
  ho rovnako ako v cloude (príkazy vyššie), so súhlasom používateľa.

## Vydanie novej verzie

1. Pri nových funkciách zvýš `versionName` v `app/build.gradle.kts` (`versionCode` rieši CI).
   Zmeny iba v `*.md`, testoch, `scripts/` a šablónach issue nevydajú novú verziu (`paths-ignore`); ak treba vydať
   napriek tomu, spusti ručne `gh workflow run build.yml --ref main`.
2. Spusti testy a zostavenie lokálne, PR, po schválení merge do `main`.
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

- Prihlásenie do Dropboxu bez kopírovania kódu (návrat z prehliadača do aplikácie).
- „Report a problem“ v ponuke ⋮ (verzia, zariadenie, posledný pád).
- Náhľad (miniatúra) pri každej poznámke v zozname.
- Prevod rukopisu na text (ML Kit Digital Ink, offline, podporuje slovenčinu).
- Vyhľadávanie; presúvanie strán.
