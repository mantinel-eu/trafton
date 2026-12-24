# Grafický manuál: Moderný Monoline Staroružový

Tento dokument definuje vizuálny štýl, farebnú paletu a pravidlá používania prvkov pre vývoj a dizajn aplikácie (vrátane detskej verzie pre vek 5 – 10 rokov).

---

## 1. Vizuálna identita a filozofia

* **Charakter štýlu:** Minimalistický, čistý, moderný a prívetivý.
* **Líniová grafika (Monoline):** Všetky ikony a ilustrácie sú tvorené líniami s jednotnou hrúbkou a plne zaoblenými koncami (`stroke-linecap: round`, `stroke-linejoin: round`).
* **Detská adaptácia (5 – 10 rokov):** Zachováva rovnakú farebnosť a čistotu línií, no zmäkčuje geometriu a dopĺňa hravé prvky (usmievavé tváričky, hudobné noty) bez zbytočného vizuálneho šumu.

---

## 2. Farebná paleta

### Základné farby značky (Core Brand)

| Názov | HEX | RGB | Použitie v aplikácii |
| :--- | :--- | :--- | :--- |
| **Staroružová (Primary)** | `#C57B85` | `rgb(197, 123, 133)` | Hlavné akčné tlačidlá (CTA), aktívne prvky, hlavná línia loga a ikon, krivka hlasu. |
| **Tmavomodrá (Secondary)** | `#2F3C5E` | `rgb(47, 60, 94)` | Hlavné nadpisy, primárny text, akcenty (oči postavičiek, cieľová zóna tónu, tmavé noty). |
| **Neutrálna sivá (Muted)** | `#838383` | `rgb(131, 131, 131)` | Sekundárny text, popisky, neaktívne ikony, pomocné linky a vodiace čiary. |
| **Čistá biela (Background)** | `#FFFFFF` | `rgb(255, 255, 255)` | Hlavné pozadie obrazoviek, kariet a ikon pre Google Play. |

### Rozšírená UI paleta (Odvodené tóny pre rozhranie)

Pre zachovanie čistoty a dobrej čitateľnosti v používateľskom rozhraní používajte jemné odtiene odvodené od základnej palety:

| Účel | Názov | HEX | Použitie |
| :--- | :--- | :--- | :--- |
| **Primary Hover / Active** | Tmavšia staroružová | `#AE646E` | Stav tlačidla po stlačení alebo nabehnutí kurzorom. |
| **Primary Soft / Surface** | Jemný ružový nádych | `#F9F0F1` | Pozadie zvýraznených kariet, aktívnych položiek v menu, jemné odznaky. |
| **Secondary Soft** | Jemná modrosivá | `#F2F4F8` | Pozadie sekundárnych sekcií, vstupných polí (inputov) a neaktívnych kariet. |
| **Border / Divider** | Svetlosivá | `#E5E7EB` | Jemné orámovanie kariet, oddeľovače zoznamov. |

### Sémantické farby (Spätná väzba v aplikácii)

Pri vizuálnej spätnej väzbe (napr. trafenie správneho tónu v hlasovej hre) používajte tlmené, harmonické odtiene, ktoré nepôsobia agresívne vedľa staroružovej:

* **Úspech / Správny tón (Success):** `#5B9A8B` (Tlmená šalviová zelená)
* **Upozornenie / Blízko tónu (Warning):** `#E0A458` (Teplá medová)
* **Chyba / Mimo tónu (Error):** `#C85A5A` (Tlmená koralová červená)

---

## 3. Tokeny pre vývojárov (CSS / Design Tokens)

Tieto premenné môžete priamo použiť vo webových aplikáciách, alebo ich preniesť do `colors.xml` (Android) / `ThemeData` (Flutter).

```css
:root {
  /* Brand Colors */
  --color-primary: #C57B85;
  --color-primary-dark: #AE646E;
  --color-primary-soft: #F9F0F1;

  --color-secondary: #2F3C5E;
  --color-secondary-soft: #F2F4F8;

  /* Neutrals */
  --color-bg-main: #FFFFFF;
  --color-surface: #FFFFFF;
  --color-text-primary: #2F3C5E;
  --color-text-secondary: #838383;
  --color-border: #E5E7EB;

  /* Semantic */
  --color-success: #5B9A8B;
  --color-warning: #E0A458;
  --color-error: #C85A5A;

  /* Shapes & Borders */
  --radius-sm: 12px;
  --radius-md: 20px;
  --radius-lg: 28px;
  --radius-full: 9999px;

  /* Monoline Icon Stroke */
  --icon-stroke-width: 2.5px;
}
```

---

## 4. Typografia

K zaoblenému monoline štýlu najlepšie ladia geometrické bezpätkové písma s jemne zaoblenými koncami (najmä pre detské publikum):

* **Nadpisy (Headings):** `Nunito` alebo `Quicksand` (Bold / ExtraBold, farba `#2F3C5E`).
* **Bežný text (Body):** `Nunito` alebo `Plus Jakarta Sans` (Regular / Medium, farba `#2F3C5E` pre hlavný text, `#838383` pre popisky).
* **Čitateľnosť:** Minimálna veľkosť písma v detskej aplikácii by mala byť `16px` – `18px` s dostatočným riadkovaním (`line-height: 1.5`).

---

## 5. Pravidlá pre ikony, logo a tlačidlá

### Ikony a ilustrácie

1. **Jednotná hrúbka čiary:** Všetky prvky v jednej ikone musia mať rovnakú hrúbku ťahu.
2. **Zaoblenie:** Všetky rohy a konce čiar musia byť zaoblené (`round`).
3. **Bezpečná zóna (Padding):** Okolo loga a kľúčových ikon (napr. pre Google Play 512 × 512 px) vždy nechávajte čistý biely okraj minimálne 15 – 20 % z celkovej šírky.
4. **Dvojfarebný akcent:** Hlavný tvar kreslite v staroružovej (`#C57B85`) a jeden kľúčový detail (napr. cieľový segment, oči, jedna nota) zvýraznite tmavomodrou (`#2F3C5E`).

### UI komponenty

* **Primárne tlačidlo:** Výplň `#C57B85`, biely text `#FFFFFF`, plne zaoblené rohy (`--radius-full`).
* **Sekundárne tlačidlo:** Výplň `#FFFFFF`, orámovanie `2px solid #C57B85`, text `#2F3C5E`.
* **Karty:** Biele pozadie `#FFFFFF` s jemným orámovaním `#E5E7EB` alebo veľmi jemným tieňom (`0 4px 16px rgba(47, 60, 94, 0.06)`).