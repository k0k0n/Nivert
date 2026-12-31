# Nivert

[English version](README.md)

Launcher na Androida z widżetami i trzema motywami: **Płynne szkło**, **Paleta** i **Klasyczny**.
Wersja testowa. Interfejs jest po polsku i po angielsku.

<p align="center">
  <img src="docs/zrzuty/pulpit.jpg" width="24%" alt="Pulpit w motywie Płynne szkło: pogoda, stan telefonu, przełączniki i ikony">
  <img src="docs/zrzuty/dzisiaj.jpg" width="24%" alt="Widok Dzisiaj: tryb pulpitu, pogoda, zdjęcia, checklista i czas przed ekranem">
  <img src="docs/zrzuty/motyw.jpg" width="24%" alt="Wybór motywu: Płynne szkło, Paleta, Klasyczny">
  <img src="docs/zrzuty/ustawienia.jpg" width="24%" alt="Ustawienia Nivert">
</p>

## Co potrafi
- **Widżety:** zegar w czterech stylach, pogoda, kalendarz, łuk dnia, checklista, nawyki, kroki, bateria telefonu i słuchawek, waluty, szybkie kontakty, powiadomienia, minutnik, muzyka, zdjęcia, kalkulator i czas przed ekranem. Wiele z nich otwiera się w kartę ze szczegółami, np. z przelicznikiem walut albo krokami z 7 dni. Można je układać w stosy, a obok stawiać widżety innych aplikacji
- **Kreator widżetów:** własna karta z klocków, np. godziny, pogody, kroków i baterii
- **Trzy motywy**, jasne i ciemne. W Płynnym szkle karty załamują tapetę, a na nich widać deszcz, śnieg i mgłę
- **Tapeta 3D:** postać ze zdjęcia stoi przed zegarem i rusza się przy przechylaniu telefonu. Jedno zdjęcie na pulpit i ekran blokady
- **Animacje** zmiany stron i odblokowania: Harmonijka, Kaskada i Domino
- **Biblioteka aplikacji** z kategoriami, foldery, dock, blokada i ukrywanie aplikacji oraz tryby pulpitu na różne pory dnia
- **Wyszukiwarka** aplikacji i kontaktów z kalkulatorem oraz przelicznikiem walut i jednostek
- **Ikony:** style Kolor, Ciemny, Barwiony i Szkło, a do tego paczki ikon i strony dodane z przeglądarki
- **Wyspa** na górze ekranu: muzyka, minutnik, postęp pobierania i nowe powiadomienia
- **Czas przed ekranem** z własnym dziennym limitem i porównaniem z wczoraj
- **Kopia zapasowa** do pliku, opcjonalnie szyfrowana hasłem

## Instalacja
Android 10 lub nowszy. Pełny efekt szkła wymaga Androida 13.

1. Pobierz `Nivert.apk` z [ostatniego wydania](https://github.com/k0k0n/nivert/releases/latest).
2. Otwórz plik i pozwól przeglądarce albo menedżerowi plików instalować aplikacje.
3. Naciśnij przycisk ekranu głównego i wybierz **Nivert**.

Kolejne wersje Nivert znajduje sam, w **Ustawienia Nivert → Aktualizacje i co nowego**.

### Android blokuje dostęp do powiadomień
Aplikacje spoza sklepu mają na nowszych Androidach tę zgodę na początku zablokowaną.

1. Spróbuj włączyć dostęp do powiadomień dla Nivert. System pokaże, że ustawienie jest ograniczone.
2. Otwórz **Ustawienia telefonu → Aplikacje → Nivert**.
3. Dotknij menu z trzema kropkami i wybierz **Zezwól na ustawienia z ograniczeniami**.
4. Włącz dostęp jeszcze raz.

Na telefonach Samsung instalację może zatrzymać **Automatyczna blokada** (Ustawienia → Bezpieczeństwo i prywatność).

## Prywatność
Bez konta, reklam i śledzenia. Wszystkie zgody są opcjonalne. Szczegóły: [PRIVACY.pl.md](PRIVACY.pl.md).

## Zgłaszanie błędów
Załóż [zgłoszenie](https://github.com/k0k0n/nivert/issues/new/choose) i podaj model telefonu, wersję Androida i wersję Nivert.
Zgłoszenia są publiczne, więc zasłoń na zrzutach prywatne rzeczy.

## Dla programistów
Kotlin 2.0 i Jetpack Compose, jedna aktywność, `minSdk 29`, `targetSdk 36`, Java 17.

```bash
./gradlew testReleaseUnitTest   # testy, w tym cały launcher bez emulatora
./gradlew lintRelease           # Android Lint
./gradlew assembleDebug         # APK do testów
```

- `app/src/main/java/app/nivert/launcher/`: cały kod
  - `StartScreen.kt`: kolejność warstw ekranu głównego. Stan jest w `StartStage.kt`, a jego opis mówi, co leży w plikach `Start*.kt`
  - `LauncherViewModel.kt`: układ pulpitu, lista aplikacji i zapis
  - `LauncherStateCodec.kt`: format zapisu i kopii zapasowych
- `app/src/main/res/raw/changelog.md`: lista zmian bieżącej wersji, także opis wydania

Każdy push na `main` uruchamia testy i lint, a potem buduje podpisany APK i publikuje wydanie `v<versionName>-b<versionCode>`.
Wydanie powstaje tylko wtedy, gdy w `app/build.gradle.kts` jest nowy `versionCode` i `versionName`.

## Licencja
[GPL-3.0](LICENSE). Możesz używać, zmieniać i udostępniać Nivert, ale zmienione wersje też muszą mieć otwarty kod na tej licencji.

Dane pogodowe: [Open-Meteo](https://open-meteo.com/) (CC BY 4.0). Kursy walut: [NBP](https://api.nbp.pl/), a poza Polską [Rates By Exchange Rate API](https://www.exchangerate-api.com). Oddzielanie postaci od tła na zdjęciach: [U²-Net](https://github.com/xuebinqin/U-2-Net) (Apache 2.0, [licencja](licenses/U2-Net.txt)).
