# AutoObsidian (Fabric 1.21.4, tylko klient)

Mod automatyzujący kopanie obsydianu z ram portali Nethera na anarchia.gg.

> ⚠️ **Przeczytaj regulamin serwera.** To automatyzacja po stronie klienta – na wielu serwerach jest zabroniona
> i grozi banem. Używasz na własną odpowiedzialność.

## Status weryfikacji (uczciwie)
- Kod **nie został skompilowany ani przetestowany w grze** – środowisko, w którym powstał, nie miało dostępu do
  `maven.fabricmc.net`. Sprawdzono tylko poprawność składni Javy.
- Możliwe są drobne błędy kompilacji wynikające z nazw w mapowaniach Yarn 1.21.4. Miejsca podwyższonego ryzyka:
  `Util.getSelectedSlot/setSelectedSlot` (pole `selectedSlot`), `ConnectScreen.connect`, `ClientConnection.disconnect(Text)`,
  `TextFieldWidget.setRenderTextProvider`. Wszystko jest w jednym miejscu, łatwe do poprawienia.
- Budowanie: workflow `.github/workflows/build.yml` (GitHub Actions) buduje jar i pokazuje błędy kompilacji.

## Budowanie lokalnie
```
./gradlew build
```
Jar: `build/libs/autoobsidian-1.0.0.jar` → do `.minecraft/mods` razem z Fabric API 0.118.0+1.21.4.

## Użycie
1. Stań na home w Overworld, blisko portalu. Kilof (diament/netherite) w środkowym slocie paska (slot 5).
2. **K** – panel. W zakładce Panel: „Zapamiętaj slot home” (wyśle /home, kliknij łóżko – teleport się nie wykona), START.
3. Wyłącz „pauzuj przy utracie fokusu” (F3+P), żeby bot działał po przełączeniu okna.

## Pętla
home → (jedzenie, naprawa kilofa, wystawianie) → portal → Nether → wyjście z portalu 2,4 bl. w bok → rama (14 bl.)
→ kopanie → zbieranie → /home → GUI domków (zapamiętany slot) → teleport → od nowa.

## Kopanie
Celuje w środek widocznej ściany bloku z mikro-ruchami; kopie **tylko** gdy raycast z aktualnego obrotu głowy trafia w cel,
inaczej przerywa i celuje od nowa. Kolejność: górne/boczne, potem dolny rząd; najmniejszy obrót głowy; pomija bloki
obok lawy, blok pod nogami i takie, po których zostałaby dziura.

## Rynek
Maks. **3** wystawione przedmioty (limit serwera). Bot liczy własne wystawienia (`activeListings`), przy 3/3 nie wystawia.
Licznik zmniejsza się heurystycznie po wiadomości zawierającej „obsydian” + „sprzedan/kupi”; w razie rozjazdu użyj
przycisku „Zeruj licznik rynku”. Komunikat serwera po nieudanym `/wystaw` trafia do pola „Ostatni błąd”.

## Uwagi
- Ucieczka przed ghastem/piglinem opiera się na heurystyce (spadek zdrowia + ghast/kula/piglin w pobliżu), bo klient nie
  zna źródła obrażeń wprost.
- Auto-wejście: hasło trzymane w `config/autoobsidian.json` jako zwykły tekst.
- Numery slotów w GUI domków są 0-based (domyślnie łóżko = 20); slot kompasu to 1–9 na pasku.
- Konfiguracja i statystyki: `config/autoobsidian.json`.
