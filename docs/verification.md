# Weryfikacja wydania

Pomiary wykonano w Linux Docker przy limicie dwóch CPU, 1 GiB RAM i 128 PID. Obraz konkursowy uruchamiano z UID 10000, systemem plików tylko do odczytu i wyłączoną siecią. Pełny przebieg używa 64 MiB na `/tmp` i 4 MiB na wynik. Pomiar przerwania używa zapisu na hoście, aby plik pozostał dostępny po zatrzymaniu kontenera.

## Pięć grup

```sh
python -X utf8 scripts/competition/verify-delivery.py --out .tools/competition-checks/verification-run
```

| Grupa | Co sprawdza |
|---|---|
| Reguły | Zmieniony wybór TV pozostaje w terminarzu. Walidator odrzuca ten sam terminarz z odwróconym gospodarzem. |
| Integracja | Operator uruchamia obraz, odczytuje oficjalny JSON, pokazuje terminarz i macierz H/A oraz zapisuje 28 wierszy CSV. |
| Sprzeczność i przypadki brzegowe | K19_01 zawiera dowód i identyfikatory reguł. Próba zapisu sprzeczności jako terminarza kończy się błędem. Bramka punktowa wykrywa poprawny terminarz o niepełnej ocenie oraz fałszywy dowód. |
| Własności | Dwie permutacje wszystkich pięciu zadań bazowych przy ziarnach 20261211 i 20261212. Oczekiwane rozstrzygnięcia zachowują się dla zmienionej reprezentacji. Brak lub błąd zadania bazowego obniża bramkę jakości. |
| Czas i zapis | Powolny proces testowy przekracza limit bez wyniku. Prawdziwy solver publikuje wykonalny wynik K3_02 przed przerwaniem. Po zatrzymaniu wynik ponownie przechodzi oficjalną walidację. |

## Wyniki końcowej weryfikacji

Punkt odniesienia to commit `f6b5ffc2ad316067868c956daefd6e99dab07829`. Oczekiwany pełny wynik lokalny to 195/195.

| Zakres | Status | Wynik |
|---|---|---|
| Chronione moduły | PASS | `git diff f6b5ffc2ad316067868c956daefd6e99dab07829 -- backend/domain backend/application backend/scheduling-engine backend/offline-runner` nie wykazał zmian. |
| Gradle i classpathe | PASS | `projects`, `inspectOfflineClasspaths`, `spotlessCheck`, `verifyArchitectureBoundaries` i `test`; classpathe compile/runtime/test zgodne z bazą, 56 wpisów; kompilacja i testy zakończone `BUILD SUCCESSFUL`. |
| Obraz źródłowy | PASS | Kandydat `sha256:e75ecf123845cf1de548ced6ba6b67ac6ed5dcb123d8269281d40f45d5898179`; konfiguracja obrazu i lista plików runtime zgodne z bazą. Różnic plików runtime brak. SHA-256 `libjniortools.so`: `0324af11a459654e01eed7efbe21955541a02c80e9c925df4faa10688fdc29e8`. |
| Operator i pięć grup | PASS | `verify-delivery.py` ukończył grupy reguł, integracji offline, sprzeczności, permutacji i watchdog. Przeszło 10 permutacji pięciu zadań bazowych. Wynik K3_02 zapisany przed watchdogiem i ponownie zwalidowany. Pomiar pamięci przerwanego kontenera: BLOCKED, bo proces został zatrzymany przed odczytem `memory.peak`. |
| Testy Pythona | PASS | `python -X utf8 -m unittest discover -s scripts/competition -p 'test_*.py'` — 21 testów. |
| Eksport wyników | PASS | 45 plików z pełnego przebiegu 01 ponownie sprawdzonych oficjalnym walidatorem; zgodne SHA-256 wejść i wyników oraz oceny warunków. Zestaw znajduje się w `submission/public-results/`. |
| Pełny próg punktowy | FAIL | Dwa kompletne przebiegi uzyskały 45/45 poprawnych odpowiedzi, ale lokalna bramka 195/195 nie przeszła. Nie wykonywano żądań do API. |

### Pełny zestaw 45 zadań

| Przebieg | Wynik spraw | Wynik lokalny | K3_01 | K3_02 | Szczyt pamięci |
|---|---:|---:|---|---|---:|
| 01, seed 2027 | 45/45 | 194.676/195 (`48669/250`) | 30 przerw, 0.9568 | 140 przerw, 1.0 | 280.2 MiB |
| 02, seed 2027 | 45/45 | 194.6445/195 (`389289/2000`) | 28 przerw, 0.9784 | 174 przerwy, 0.9742 | 282.7 MiB |
| 03, seed 2027 | BLOCKED | brak pełnego wyniku | — | — | — |

W obu ukończonych przebiegach nie było fałszywych dowodów niewykonalności, przekroczeń czasu ani niepoprawnych odpowiedzi. Szczyt 282.7 MiB mieści się w limicie 1 GiB. Przebieg 03 przerwał się po 13 zadaniach, gdy `docker image inspect` przekroczył limit 10 sekund; częściowe wyniki pozostają w lokalnym katalogu kontrolnym i nie są publikowane.

W porównaniu K3_01 przy seed 2027 i budżecie 19.8 s wersja bazowa uzyskała 26 przerw i 1.0, a dwa pełne przebiegi kandydata 30/0.9568 oraz 28/0.9784. Kod chronionych modułów i porównane pliki runtime są identyczne z bazą. Wyniki pokazują zmienność solvera przy ograniczonym czasie; nie potwierdzają lokalnego progu 195/195. Użytkownik wcześniej potwierdził wynik podglądu API 195/195; API nie było ponownie wywoływane.

### Pozostałe polecenia

| Polecenie lub kontrola | Status | Dowód |
|---|---|---|
| `python -X utf8 -u scripts/competition/verify-delivery.py --image framesync-competition:candidate --out .tools/competition-checks/cleanup-final-five-groups` | PASS | Raport `.tools/competition-checks/cleanup-final-five-groups.txt`. |
| `python -X utf8 .tools/competition-checks/cleanup-audit-exports.py submission/public-results` | PASS | 45 wyników, skróty i niezależna walidacja. |
| `git diff --check` | PASS | Brak błędów whitespace. Git zgłosił tylko ostrzeżenia o przyszłej konwersji LF/CRLF. |
| Trzeci pełny przebieg lokalny | BLOCKED | `docker image inspect` przekroczył limit 10 sekund po 13/45 wynikach; bez pełnego raportu i bez oceny punktowej. |

Operator K31, dokumentacja i dowody K32 oraz pięć grup K33 są przygotowane. Wyniki źródłowe wraz z manifestem są dostępne w [`submission/public-results/manifest.json`](../submission/public-results/manifest.json). Pełny lokalny wynik 195/195 pozostaje niepotwierdzony.

## Pokaz operatora

Zacznij od reguły TV w wejściu bazowym, a następnie użyj polecenia `tv` z README. Pokaż przeniesiony mecz i macierz H/A, odczytaj wygenerowany CSV. Oblicz K19_01 i wskaż identyfikatory konfliktu. Zakończ krótkim przejściem od pola JSON przez regułę domenową do niezależnego walidatora oraz wynikiem pięciu grup testów.
