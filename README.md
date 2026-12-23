# Pero Poznámky

Jednoduché ručne písané poznámky pre Android tablet so stylusom (S Pen).
Ladené na Samsung Galaxy Tab S11 Ultra (Android 16).

## Inštalácia do tabletu

1. Na tablete otvor v Chrome:
   **https://github.com/martinnecpal/mynotes/releases/latest/download/PeroPoznamky.apk**
2. Po stiahnutí ťukni na oznámenie (alebo Moje súbory › Stiahnuté súbory).
3. Povoľ inštaláciu z tohto zdroja a pri hláške Play Protect zvoľ „Aj tak nainštalovať“.

Od verzie 0.5 aplikácia novšiu verziu ponúkne sama: ťukni na **Aktualizovať** a potvrď inštaláciu, poznámky zostanú.
Pri prvej aktualizácii treba raz povoliť inštaláciu z tejto aplikácie. Skontrolovať sa dá aj ručne v menu ⋮.
Ak sa ozve Play Protect, rozbaľ podrobnosti a zvoľ „Aj tak nainštalovať“.
Staršia verzia sa aktualizuje rovnako ako pri prvej inštalácii.

Čo aplikácia ukladá, kam sa pripája a ako údaje zmazať: [Súkromie](SUKROMIE.md).

## Ovládanie

| Čo | Ako |
|---|---|
| Písať | S Pen (hrúbka podľa tlaku) |
| Gumovať | nástroj Guma, alebo podržať tlačidlo na pere |
| Posúvať / zväčšiť | jeden prst / dva prsty |
| Nájsť, čo je napísané | ikona „celý obsah“ hore, alebo náhľad dole v ľavom paneli (ťukni / ťahaj) |
| Pôvodná veľkosť | tlačidlo „100 %“ |
| Kresliť prstom | ikona ruky na lište |
| Projekty | ťukni na názov nad zoznamom poznámok: otvoriť, vytvoriť alebo zmazať projekt (poznámky idú do koša) |
| Presunúť poznámku | menu ⋮ › Presunúť do projektu |
| Písať do PDF | menu ⋮ › Importovať PDF, vyber strany (najviac 32 MB); vznikne nová poznámka |
| Obnoviť zmazanú poznámku | menu ⋮ › Kôš; poznámky v ňom ostanú 30 dní |
| Export | menu ⋮ › PDF alebo PNG |
| Zálohovať všetko | menu ⋮ › Exportovať všetky poznámky; vznikne súbor ZIP aj s projektmi |
| Načítať zálohu | menu ⋮ › Importovať zo zálohy; existujúce poznámky sa neprepíšu |

Poznámky sa ukladajú automaticky do tabletu (súbory `.ppn` v úložisku aplikácie).

## Záloha a synchronizácia cez Dropbox

1. V zozname poznámok ťukni na **Pripojiť Dropbox** a potom na **Otvoriť Dropbox**.
2. Prihlás sa, povoľ prístup a skopíruj zobrazený kód.
3. Vráť sa do aplikácie, vlož kód a ťukni na **Pripojiť**.

To isté urob na každom zariadení s rovnakým účtom, ďalej sa poznámky synchronizujú samy. Aplikácia
vidí v Dropboxe iba svoj priečinok.

- Ak upravíš tú istú poznámku na dvoch zariadeniach naraz, ostanú obe verzie (jedna ako „kópia z iného zariadenia“).
- Pod stavom synchronizácie vidno miesto v celom Dropboxe: zelená je obsadené, modrá voľné.
- Poškodená poznámka ostane v zozname ako **Nečitateľná poznámka**. Ťukni na ňu a zvoľ **Obnoviť z Dropboxu**.
- Každý projekt je v Dropboxe samostatný priečinok, poznámky bez projektu sú mimo nich.
- Zmazanie poznámky alebo projektu sa prenesie na všetky zariadenia.
- So šetričom batérie sa posledná zmena môže odoslať až pri ďalšom otvorení aplikácie.

## Vývoj

Testovacia verzia **Pero Poznámky DEBUG** sa inštaluje vedľa ostrej (iné ID balíka, vlastné poznámky).
S tabletom pripojeným cez adb: `scripts/tablet.sh run` (zostaviť a spustiť), `shot` (screenshot),
`log`, `crash`, `pr <číslo>` (testovacie APK z PR).

- Kotlin, Jetpack Compose, [Jetpack Ink](https://developer.android.com/jetpack/androidx/releases/ink) 1.0
- `./gradlew assembleRelease` – APK, `./gradlew testDebugUnitTest` – testy
- Synchronizácia: `dropbox.appKey=…` v `local.properties`, v Actions Secret `DROPBOX_APP_KEY`; bez kľúča je vypnutá
- Podpis: súbor `keystore.properties` (nie je v gite), inak debug kľúč
- GitHub Actions (`.github/workflows/build.yml`) pri každom pushi do `main` spustí testy,
  zostaví APK podpísané kľúčom zo Secrets `KEYSTORE_BASE64` a `KEYSTORE_PASSWORD`
  a zverejní ho v Releases
