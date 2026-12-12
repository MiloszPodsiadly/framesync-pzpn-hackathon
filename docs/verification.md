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

## Stabilnosc K3_01 — 2026-12-12

Pomiary wykonano na branchu `competition-solver-stability`, na bazie `1f03547295f52bb1fc46d779d94172b0564ac723`.
Candidate image `framesync-competition:stability-probe` ma ID
`sha256:faf5a7045f6afa1667fcbbd3b2a830b06c3f598fbb274549a68cdf4219af4ca6`.
Zachowany baseline `framesync-competition:stability-before` ma ID
`sha256:2024bca3dfbba9f5aa371f17814eb6918e1569b5e08cb575394197f2f9db406f`.
Obraz kandydata zbudowano poleceniem `docker build --no-cache -t framesync-competition:stability-probe .`.

SHA-256 źródeł produkcyjnych użytych do budowy obrazu:

| Plik | SHA-256 |
|---|---|
| `CpSatRoundScheduleSolver.java` | `11bbcaac92201175ce86f5a1584816ad87558019f0d0cc41d86445f3d782fad2` |
| `SplitSearchBudget.java` | `aa7a03e1bb66d3b88454e4daf91c3d13b18ca7854d918d987638b2d49f45fb63` |

`compare-runtime.py` potwierdził identyczną konfigurację, identyczną bibliotekę natywną JNI
(`0324af11a459654e01eed7efbe21955541a02c80e9c925df4faa10688fdc29e8`) i jedną oczekiwaną różnicę:
`lib/scheduling-engine.jar`. Raport: `.tools/competition-checks/stability-probe-runtime.json`.
Obraz uruchamiano z 2 CPU, 1 GiB RAM, 128 PID, UID 10000, read-only root filesystem, bez sieci,
64 MiB `/tmp` i 4 MiB `/result`. Publiczne testy K3 używały 2 workerów, seed 2027, efektywnego
budżetu JVM 19 800 ms i rezerwy odpowiedzi 750 ms.

Zmiana dotyczy wyłącznie stage-two, 16-team, parzystego SINGLE, breaks-only, bez wyjaśniania
konfliktów i bez repair. Pozostałe formaty zachowują dotychczasową ścieżkę. Ograniczony probe
orientacji stałych fixture'ów nie poprawił incumbenta w żadnym z 10 przebiegów; jego status
`INFEASIBLE` dotyczył wyłącznie tego ograniczonego podmodelu. Niezależny pełny restart zachował
walidowany incumbent i miał więcej czasu niż po trzech baseline'owych capach.

| Zakres | Status | Wynik |
|---|---|---|
| Baseline K3_01 | PASS jako pomiar | 5 przebiegów: 26, 30, 28, 26, 26; mediana 26; 3/5 z wynikiem 1.0; maksimum 30. |
| Candidate K3_01 | **FAIL acceptance** | 10 kolejnych przebiegów: 22, 28, 26, 22, 26, 24, 24, 26, 26, 24; mediana 25; maksimum 28; 9/10 z wynikiem 1.0. Run 2 z 28 przerwami obala wymaganie 10/10 przy maksymalnie 26. Nie resetowano licznika. |
| Krótszy budżet K3_01 | PASS | Przy 15 500 ms JVM: 22, 24, 26; 3/3 z wynikiem 1.0. |
| Relabel/shuffle K3_01 | PASS | Oryginał 28; trzy przetasowane kopie 26, 24, 26. Wszystkie odpowiedzi poprawnie zwalidowane, bez timeoutu. |
| Dodatkowe seedy K3_01 | PASS jako diagnostyka | Seed 1: 20; seed 42: 30; seed 9001: 30. Wyniki pokazują pozostałą wrażliwość na seed i nie zmieniają acceptance dla seed 2027. |
| K3_02 kontrola, baseline | PASS jako pomiar | 152, 140, 134; wszystkie wyniki punktowe 1.0. |
| K3_02 kontrola, candidate | PASS jako pomiar | 164, 154, 150; wszystkie wyniki punktowe 1.0. W dwóch pełnych przebiegach candidate K3_02 uzyskał 170 i 170 (0.9871), poniżej celu 166. Ścieżki mirrored nie zmieniano; ryzyko pozostaje otwarte. |
| Dwa pełne zestawy publiczne | **FAIL 195/195** | Każdy: 45/45 odpowiedzi poprawnych, 0 fałszywych infeasible, 0 timeoutów; 194.9033/195 (`779613/4000`). K3_01: 26 i 22; K3_02: 170 w obu. Szczyt pamięci: 380.3 MiB i 371.6 MiB. |
| Syntetyczne przypadki | PASS | Dwa ograniczone 16-team przypadki oraz 20- i 24-team SINGLE sprawdzone niezależnym walidatorem; bez asercji publicznego celu 26. Testy w `SmallLeagueStabilitySyntheticTest`. 20/24 nie wchodzą do nowej polityki. |
| Gradle, Spotless, architektura | PASS | W kontenerze Linux/JDK 25: `spotlessCheck verifyArchitectureBoundaries test` zakończone `BUILD SUCCESSFUL` (29 zadań). |
| Testy Pythona | PASS | `python -X utf8 -m unittest discover -s scripts/competition -p 'test_*.py'`: 21 testów. |
| Operator i delivery | PASS, jeden podpomiar BLOCKED | `verify-delivery.py --image framesync-competition:stability-probe --out .tools/competition-checks/stability-probe-delivery-20261212` zakończone kodem 0; pięć grup zaliczone. Odczyt `memory.peak` dla celowo przerwanego watchdog kontenera pozostał BLOCKED; normalny wynik K3_02 zapisano i ponownie zwalidowano. |
| Windows host compile | FAIL środowiskowy | Wymuszone `:backend:scheduling-engine:test --rerun-tasks` na Windows JDK 25 zakończyło się `Fatal Error: Cannot close compiler resources` w `:backend:domain:compileJava`. Pełne testy przeszły ponownie w Linux/JDK 25. |

Hipoteza o zagłodzeniu restartu ma wsparcie w trace'ach, ale nie jest dowodem jedynej przyczyny. W 5 baseline przebiegach capy zwróciły `UNKNOWN`, nie zmieniły incumbenta i zajęły łącznie około 10 sekund; końcowy restart poprawił 2 wyniki. Candidate poprawił rozkład K3_01 w tej próbce (9/10 wobec 3/5, maksimum 28 wobec 30), lecz nie spełnia bramki 10/10 ani celu 195/195. Dolne ograniczenie dla parzystego single round-robin pozostaje ogólnym `n-2 = 14`, a nie publicznym celem 26.

Raporty wszystkich pojedynczych przebiegów, dodatkowych seedów, dwóch pełnych suite'ów i porównania runtime pozostają w `.tools/competition-checks/`. `submission/public-results/` nie zmieniano, żądań do live API nie wykonywano. Candidate pozostaje do przeglądu użytkownika; wyniki nie gwarantują jakości na innych wejściach.

## Pokaz operatora

Zacznij od reguły TV w wejściu bazowym, a następnie użyj polecenia `tv` z README. Pokaż przeniesiony mecz i macierz H/A, odczytaj wygenerowany CSV. Oblicz K19_01 i wskaż identyfikatory konfliktu. Zakończ krótkim przejściem od pola JSON przez regułę domenową do niezależnego walidatora oraz wynikiem pięciu grup testów.
