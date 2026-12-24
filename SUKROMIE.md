# Súkromie v aplikácii Pero Poznámky

Platí pre aplikáciu od verzie 0.11.1. Posledná zmena: 24. 12. 2026. [English](PRIVACY.md)

**V skratke:** Poznámky sú v tvojom zariadení a do tvojho Dropboxu idú, iba ak ho pripojíš. Autor aplikácie
nemá vlastný server a k tvojim poznámkam sa nedostane. V aplikácii nie sú reklamy, meranie používania
ani automatické hlásenie chýb.

## Čo je uložené v zariadení

- **Poznámky a projekty.** Iné aplikácie k nim nemajú prístup.
- **Importované PDF.** V poznámke je vždy celé PDF, aj strany, ktoré si pri importe nevybral(a).
- **Kôš.** Zmazané poznámky sa po 30 dňoch zmažú natrvalo pri najbližšom otvorení aplikácie. Skôr ich zmažeš v menu ⋮ › Kôš.
- **Nastavenia.** Ak pripojíš Dropbox, aj prístupový kľúč k nemu, e-mail a číslo tvojho účtu.

Exportované súbory (PDF, PNG, ZIP) sa uložia tam, kam ich dáš. Nie sú chránené heslom, otvorí ich každý,
kto sa k nim dostane.

## Kam sa aplikácia pripája

| Kam | Kedy | Čo tam ide |
|---|---|---|
| **GitHub** | pri otvorení, najviac raz za 6 hodín, pri ručnej kontrole a pri sťahovaní aktualizácie | otázka na najnovšiu verziu, žiadne poznámky |
| **Dropbox** | iba ak ho pripojíš, aj na pozadí | poznámky, názvy projektov a importované PDF |

Obe služby pri tom ako pri každom spojení vidia tvoju IP adresu a zvyčajne aj model zariadenia a verziu Androidu.
S údajmi narábajú podľa vlastných pravidiel: [GitHub](https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement),
[Dropbox](https://www.dropbox.com/privacy). Kontrola novej verzie sa v aplikácii nedá vypnúť.

**O Dropboxe:**

- Aplikácia vidí iba svoj vlastný priečinok, nie ostatné súbory.
- Z účtu si zistí e-mail a obsadené miesto, aby ti ich ukázala.
- Prenos je šifrovaný. Samotné poznámky aplikácia nešifruje, prečíta ich teda každý, kto má prístup k tvojmu Dropboxu.

**Záloha systému Android:** ak ju máš v zariadení zapnutú, Android môže poznámky a nastavenia uložiť aj do tvojho
účtu Google. Kôš ani prístup k Dropboxu v nej nie sú. Vypína sa v nastaveniach zariadenia.

## Čo vidí autor aplikácie

- Koľkokrát bola aplikácia stiahnutá a súhrnné údaje od Dropboxu, napríklad počet pripojených účtov.
- To, čo mu sám (sama) pošleš.

**Hlásenia na GitHube sú verejné.** Pred odoslaním snímky obrazovky skontroluj, či na nej nie je nič súkromné.

## Ako údaje zmazať

1. **Odpoj Dropbox** na všetkých zariadeniach: ťukni na stav Dropboxu › **Odpojiť**. Zo zariadenia sa tým zmaže prístup,
   e-mail aj číslo účtu. Ak si vtedy bez internetu, zruš prístup aj na stránke
   [pripojených aplikácií](https://www.dropbox.com/account/connected_apps). Zrušenie iba na tejto stránke e-mail
   a číslo účtu zo zariadenia nezmaže.
2. **Zmaž priečinok aplikácie v Dropboxe** (v priečinku Aplikácie alebo Apps). Až po odpojení, inak doň aplikácia
   poznámky nahrá znova. Dropbox zmazané súbory ešte nejaký čas uchováva, natrvalo ich odstrániš v jeho časti
   so zmazanými súbormi.
3. **Odinštaluj aplikáciu.** Zmažú sa aj všetky poznámky v nej, preto si ich najprv exportuj, ak ich chceš zachovať.
   Exportované súbory a systémovú zálohu zmaž zvlášť.

## Pred testovaním

Aplikácia je v skorej verzii a môže obsahovať chyby. Nedávaj do nej nič, o čo nesmieš prísť, a občas si urob
zálohu: menu ⋮ › Exportovať všetky poznámky.

## Otázky a zmeny

Pýtaj sa v [hláseniach na GitHube](https://github.com/martinnecpal/mynotes/issues) (sú verejné) alebo súkromne u toho,
kto ti aplikáciu poslal. Keď sa zmení, čo aplikácia ukladá alebo posiela, zmení sa aj tento text; staršie znenia
ukazuje [história súboru](https://github.com/martinnecpal/mynotes/commits/main/SUKROMIE.md).
