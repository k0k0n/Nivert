# Prywatność

[English version](PRIVACY.md)

Nivert nie ma konta, reklam ani narzędzi śledzących. Autor nie prowadzi serwera i nie dostaje z aplikacji żadnych danych.

## Z czym łączy się aplikacja
| Adres | Po co | Co jest wysyłane |
|---|---|---|
| `api.open-meteo.com` | pogoda | współrzędne wybranego miasta albo przybliżona lokalizacja |
| `geocoding-api.open-meteo.com` | szukanie miasta | wpisana nazwa |
| `api.nbp.pl` | kursy walut w telefonach z regionem Polska | samo pytanie o tabelę kursów |
| `open.er-api.com` | kursy walut w telefonach z innym regionem, na podstawie tabeli dla PLN | samo pytanie o tabelę kursów, bez Twojej waluty i kwot |
| `github.com`, `api.github.com` | aktualizacje, co ok. 6 godzin także w tle, a po nieudanej próbie wcześniej | samo pytanie o najnowsze wydanie i pobranie pliku |

Nazwę okolicy z przybliżonej lokalizacji podaje usługa systemowa telefonu. Może ona wysłać współrzędne do swojego dostawcy, np. Google.
Każdy z tych serwisów widzi też adres IP, jak przy zwykłym otwarciu strony.
„Szukaj w Google” i mapy otwierają się w przeglądarce lub innej aplikacji dopiero po dotknięciu i przekazują jej wpisany tekst.

## Zgody
Możesz odmówić każdej z nich. Przestanie działać tylko to, co jej potrzebuje.

| Zgoda | Do czego |
|---|---|
| Dostęp do powiadomień | liczniki na ikonach, widżet powiadomień, wyspa, odtwarzacz muzyki |
| Kontakty | wyszukiwanie osób i widżet szybkich kontaktów ze zdjęciami |
| Kalendarz | widżety z wydarzeniami |
| Przybliżona lokalizacja | pogoda i nazwa okolicy, w której jesteś |
| Aktywność fizyczna | licznik kroków |
| Dostęp do użycia aplikacji | czas przed ekranem i ostatnio używane aplikacje |
| Bluetooth | bateria i nazwa podłączonych słuchawek lub zegarka |
| Powiadomienia | koniec minutnika, przypomnienia o zadaniach i informacja o nowej wersji Nivert |
| Instalowanie aplikacji | aktualizacje Nivert |

Launcher widzi też listę zainstalowanych aplikacji, bo inaczej nie mógłby ich pokazać i uruchomić.
Treść powiadomień, kontakty, kalendarz, kroki, dane o użyciu i lista aplikacji są przetwarzane na telefonie i nigdzie nie są wysyłane.

## Gdzie leżą dane
- Układ i ustawienia są w pamięci aplikacji. Jeśli masz włączoną kopię zapasową Androida, system może zapisać je na Twoim koncie.
- Plik kopii Nivert powstaje tam, gdzie wskażesz. Bez hasła **nie jest zaszyfrowany**.
- Zapis ostatniej awarii zostaje na telefonie. Zobaczysz go w ustawieniach, a wyślesz tylko wtedy, gdy zrobisz to samodzielnie.
- Odinstalowanie Nivert usuwa dane z pamięci aplikacji.
